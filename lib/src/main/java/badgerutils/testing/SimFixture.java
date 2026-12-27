package badgerutils.testing;

import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import com.ctre.phoenix6.sim.CANcoderSimState;
import com.ctre.phoenix6.sim.TalonFXSimState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.wpilib.command3.Command;
import org.wpilib.command3.Scheduler;
import org.wpilib.driverstation.RobotState;

/**
 * Supplies simulated Phoenix devices with power and checks motor outputs across robot loops. Motor
 * assertion failures report each motor in fixture order. Use {@link #nameMotor} to add
 * subsystem-specific names alongside CAN IDs.
 */
public class SimFixture implements AutoCloseable {

  /** Whether closing this fixture also closes its device handles. */
  public enum DeviceOwnership {
    /** Handles belong to the robot or another caller and must remain open. */
    BORROWED,
    /** Handles were created exclusively for this fixture and are closed with it. */
    OWNED
  }

  public static final double SUPPLY_VOLTAGE = 12.0;

  /** Comfortably above sensor noise, far below the current from a full-duty-cycle command. */
  public static final double MIN_COMMAND_AMPS = 1.0;

  private final Map<TalonFX, TalonFXSimState> motorSims;
  private final Map<TalonFX, String> motorNames = new HashMap<>();
  private final Map<CANcoder, CANcoderSimState> encoders;
  private final RobotSimHarness.HookRegistration hookRegistration;
  private final List<AutoCloseable> ownedDevices = new ArrayList<>();
  private boolean closed;

  /**
   * Creates a fixture borrowing the supplied handles. Closing it only removes its loop hook. Use
   * the ownership overload with {@link DeviceOwnership#OWNED} for fixture-created handles.
   */
  public SimFixture(RobotSimHarness<?> harness, TalonFX[] motors, CANcoder[] encoders) {
    this(harness, motors, encoders, DeviceOwnership.BORROWED);
  }

  /**
   * Creates a fixture with explicit ownership of all supplied handles. Ownership transfers after
   * successful construction. Close the fixture with try-with-resources or in test teardown.
   */
  public SimFixture(
      RobotSimHarness<?> harness,
      TalonFX[] motors,
      CANcoder[] encoders,
      DeviceOwnership ownership) {
    Objects.requireNonNull(harness, "harness");
    Objects.requireNonNull(ownership, "ownership");
    this.motorSims = new LinkedHashMap<>();
    for (TalonFX motor : motors) {
      this.motorSims.put(motor, motor.getSimState());
    }

    this.encoders = new HashMap<>();
    for (CANcoder encoder : encoders) {
      this.encoders.put(encoder, encoder.getSimState());
    }

    if (ownership == DeviceOwnership.OWNED) {
      ownedDevices.addAll(this.motorSims.keySet());
      ownedDevices.addAll(this.encoders.keySet());
    }
    hookRegistration = harness.addPreLoopHook(this::feedSimInputs);
  }

  /** Adds a display name for a motor in this fixture and returns the fixture for chaining. */
  public SimFixture nameMotor(TalonFX motor, String name) {
    if (!motorSims.containsKey(motor)) {
      throw new IllegalArgumentException("Motor does not belong to this fixture");
    }
    if (name.isBlank()) {
      throw new IllegalArgumentException("Motor name must contain visible text");
    }
    motorNames.put(motor, name.strip());
    return this;
  }

  /**
   * Removes the loop hook before closing owned handles. Borrowed handles remain open. Repeated
   * calls are harmless. All owned handles are attempted even if one fails to close.
   */
  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    hookRegistration.close();
    IllegalStateException failure = null;
    for (AutoCloseable device : ownedDevices) {
      try {
        device.close();
      } catch (Exception e) {
        if (failure == null) {
          failure = new IllegalStateException("Failed to close simulation fixture devices", e);
        } else {
          failure.addSuppressed(e);
        }
      }
    }
    ownedDevices.clear();
    if (failure != null) {
      throw failure;
    }
  }

  /**
   * Checks every motor before stepping and after each loop until all pass at the same time.
   * Describe the expected result in {@code failureMessage}. The timeout report uses the last
   * predicate results and samples diagnostic signals only on failure.
   *
   * @throws AssertionError if the fixture has no motors or the condition times out
   */
  public void checkMotorCondition(
      RobotSimHarness<?> harness,
      String failureMessage,
      Function<TalonFX, Boolean> condition,
      int maxLoops) {
    if (motorSims.isEmpty()) {
      throw new AssertionError(
          "Cannot check motor condition on a fixture with no motors: " + failureMessage);
    }
    if (maxLoops < 0) {
      throw new IllegalArgumentException("maxLoops must be nonnegative");
    }

    Map<TalonFX, Boolean> results = new LinkedHashMap<>();
    boolean passed =
        harness.stepUntil(
            () -> {
              boolean allPassed = true;
              for (TalonFX motor : motorSims.keySet()) {
                boolean matches = condition.apply(motor);
                results.put(motor, matches);
                allPassed &= matches;
              }
              return allPassed;
            },
            maxLoops);
    if (!passed) {
      throw new AssertionError(timeoutReport(failureMessage, maxLoops, results));
    }
  }

  private String timeoutReport(String failureMessage, int loops, Map<TalonFX, Boolean> results) {
    StringBuilder report =
        new StringBuilder()
            .append("Timed out after ")
            .append(loops)
            .append(loops == 1 ? " loop" : " loops")
            .append(" waiting for: ")
            .append(failureMessage)
            .append("\nRobot mode=")
            .append(RobotState.getRobotMode())
            .append(" enabled=")
            .append(RobotState.isEnabled());
    for (Map.Entry<TalonFX, Boolean> result : results.entrySet()) {
      TalonFX motor = result.getKey();
      report.append(result.getValue() ? "\nPASS  " : "\nFAIL  ");
      try {
        report.append(describe(motor));
      } catch (RuntimeException e) {
        // A failed signal read should not hide the timeout or the other motors' data.
        report.append(motorLabel(motor)).append(" diagnostics unavailable: ").append(e);
      }
    }
    return report.toString();
  }

  public void startCommand(RobotSimHarness<?> harness, Command command) {
    Scheduler.getDefault().cancelAll();
    harness.enableTeleop();
    Scheduler.getDefault().schedule(command);
  }

  public void assertMotorsRunning(RobotSimHarness<?> harness, String failureMessage, int maxLoops) {
    checkMotorCondition(
        harness,
        failureMessage + "\nExpected |torque current| > " + MIN_COMMAND_AMPS + " A on every motor",
        motor -> Math.abs(torqueCurrentAmps(motor)) > MIN_COMMAND_AMPS,
        maxLoops);
  }

  public void assertMotorsStopped(RobotSimHarness<?> harness, String failureMessage, int maxLoops) {
    checkMotorCondition(
        harness,
        failureMessage + "\nExpected |torque current| <= " + MIN_COMMAND_AMPS + " A on every motor",
        motor -> Math.abs(torqueCurrentAmps(motor)) <= MIN_COMMAND_AMPS,
        maxLoops);
  }

  /** Runs before every robot loop, standing in for the physical power and sensor wiring. */
  private void feedSimInputs() {
    encoders.forEach(
        (encoder, simState) -> {
          simState.setSupplyVoltage(SUPPLY_VOLTAGE);
        });
    motorSims.forEach(
        (motor, simState) -> {
          simState.setSupplyVoltage(SUPPLY_VOLTAGE);
        });
  }

  public Set<TalonFX> motors() {
    return Collections.unmodifiableSet(motorSims.keySet());
  }

  public Map<CANcoder, CANcoderSimState> encoders() {
    return Collections.unmodifiableMap(encoders);
  }

  /** Commanded torque current, the output of the shooter's {@code VelocityTorqueCurrentFOC}. */
  public double torqueCurrentAmps(TalonFX motor) {
    return motorSims.get(motor).getTorqueCurrent();
  }

  public double motorVoltageVolts(TalonFX motor) {
    return motorSims.get(motor).getMotorVoltage();
  }

  /** The velocity setpoint the motor is closing on, in rotations per second. */
  public double closedLoopReferenceRps(TalonFX motor) {
    return motor.getClosedLoopReference().getValueAsDouble();
  }

  public boolean remoteSensorInvalid(TalonFX motor) {
    return motor.getFault_RemoteSensorDataInvalid().getValue();
  }

  private String motorLabel(TalonFX motor) {
    String id = "CAN " + motor.getDeviceID();
    String name = motorNames.get(motor);
    return name == null ? id : name + " (" + id + ")";
  }

  /** Reports the raw closed-loop reference in the active control mode's units. */
  public String describe(TalonFX motor) {
    return String.format(
        Locale.ROOT,
        "%s  torqueCurrent=%.3f A  motorVoltage=%.3f V  closedLoopRef=%.3f  remoteSensorInvalid=%s",
        motorLabel(motor),
        torqueCurrentAmps(motor),
        motorVoltageVolts(motor),
        closedLoopReferenceRps(motor),
        remoteSensorInvalid(motor));
  }
}

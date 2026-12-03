package badgerutils.testing;

import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import com.ctre.phoenix6.sim.CANcoderSimState;
import com.ctre.phoenix6.sim.TalonFXSimState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.wpilib.command3.Command;
import org.wpilib.command3.Scheduler;

/**
 * Observes the four shooter motors through Phoenix's simulation layer, and feeds them the inputs a
 * physical robot would supply.
 *
 * <p>These are second handles on the same CAN IDs that the team robot drives. Phoenix keys a
 * device's simulation state purely by device ID, so a second {@code TalonFX} observes the identical
 * simulated device. That lets tests read what the real IO layer commanded without adding test-only
 * accessors to shipping code.
 *
 * <p>Note that the shooter's left and right pairs are configured with opposite inversion, so a
 * command that spins the wheels the same direction physically produces opposite-signed outputs.
 * Assertions must use magnitude, not sign.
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
    this.motorSims = new HashMap<>();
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

    // Deliberately no getConfigurator().apply(...) anywhere in this class: these handles observe
    // the devices, they must not reconfigure what ShooterIOReal set up.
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

  public void checkMotorCondition(
      RobotSimHarness<?> harness,
      String failureMessage,
      Function<TalonFX, Boolean> condition,
      int maxLoops) {
    harness.stepUntilOrFail(
        failureMessage,
        () -> {
          for (TalonFX motor : motors()) {
            if (!condition.apply(motor)) return false;
          }
          return true;
        },
        maxLoops);
  }

  public void startCommand(RobotSimHarness<?> harness, Command command) {
    Scheduler.getDefault().cancelAll();
    harness.enableTeleop();
    Scheduler.getDefault().schedule(command);
  }

  public void assertMotorsRunning(RobotSimHarness<?> harness, String failureMessage, int maxLoops) {
    checkMotorCondition(
        harness,
        failureMessage,
        motor -> Math.abs(torqueCurrentAmps(motor)) > MIN_COMMAND_AMPS,
        maxLoops);
  }

  public void assertMotorsStopped(RobotSimHarness<?> harness, String failureMessage, int maxLoops) {
    checkMotorCondition(
        harness,
        failureMessage,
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

  /** One-line dump of everything a failing assertion might want to explain itself. */
  public String describe(TalonFX motor) {
    return String.format(
        "%-12s torqueCurrent=%8.3fA motorVoltage=%7.3fV closedLoopRef=%7.3frps remoteSensorBad=%s",
        motor.getDeviceID(),
        torqueCurrentAmps(motor),
        motorVoltageVolts(motor),
        closedLoopReferenceRps(motor),
        remoteSensorInvalid(motor));
  }
}

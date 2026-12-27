package frc.robot.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import badgerutils.testing.RobotSimHarness;
import badgerutils.testing.SimFixture;
import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import frc.robot.RobotContainer;
import frc.robot.subsystems.testsubsystem.TestSubsystem;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.wpilib.command3.Command;
import org.wpilib.command3.Scheduler;
import org.wpilib.driverstation.RobotState;
import org.wpilib.driverstation.XboxController;
import org.wpilib.simulation.DriverStationSim;

/**
 * Runnable examples of the simulation API. These require desktop HAL and Phoenix simulation
 * natives. Motor assertions observe commanded output, not a physics model of a moving mechanism.
 */
@Timeout(60)
class SimulationFeaturesTest extends RobotSimulationTestBase {
  private static final int MAX_LOOPS = 150;
  private RobotSimHarness<RobotContainer> harness;
  private TestSubsystem subsystem;

  @BeforeEach
  void setUp() {
    // Access the harness after the extension initializes it, never from field initializers.
    harness = simulation.harness();
    subsystem = harness.robotContainer().getTestSubsystem();
  }

  @Test
  void defaultCommandResumesAfterCancelingAnIdleOverride() {
    // The fixture owns only these observer handles, not TestIOReal's production handles.
    try (SimFixture fixture = SimFixtures.createTestSubsystemFixture(harness)) {
      assertEquals(2, fixture.motors().size());
      assertEquals(1, fixture.encoders().size());
      Scheduler scheduler = Scheduler.getDefault();
      Command defaultCommand = scheduler.getDefaultCommandFor(subsystem);
      assertNotNull(defaultCommand);
      harness.enableTeleop();
      harness.stepUntilOrFail(
          "default starts", () -> scheduler.isRunning(defaultCommand), MAX_LOOPS);
      fixture.assertMotorsRunning(harness, "default drives both motors", MAX_LOOPS);

      // A zero-output command makes the handoff observable even with motor current limits.
      Command idle = subsystem.runDutyCycleCommand(0);
      scheduler.schedule(idle);
      try {
        harness.stepUntilOrFail("idle takes over", () -> scheduler.isRunning(idle), MAX_LOOPS);
        assertFalse(scheduler.isRunning(defaultCommand));
        fixture.assertMotorsStopped(harness, "idle overrides both motors", MAX_LOOPS);
      } finally {
        scheduler.cancel(idle);
      }
      harness.stepUntilOrFail(
          "default resumes", () -> scheduler.isRunning(defaultCommand), MAX_LOOPS);
      assertFalse(scheduler.isScheduledOrRunning(idle));
      fixture.checkMotorCondition(
          harness,
          "both motors receive voltage again",
          motor -> Math.abs(fixture.motorVoltageVolts(motor)) > 1.0,
          MAX_LOOPS);
      for (TalonFX motor : fixture.motors()) {
        assertFalse(fixture.remoteSensorInvalid(motor), () -> fixture.describe(motor));
      }
      harness.disable();
      assertFalse(RobotState.isEnabled());
      fixture.assertMotorsStopped(harness, "disabled motors idle", MAX_LOOPS);
    } // Unregisters fixture's supply-voltage hook, then closes its owned handles.
  }

  @Test
  void controllerInputsReachTheRobotAndCanBeReleased() {
    // This robot has no production bindings yet. This checks DS input delivery, not a binding.
    XboxController driver = new XboxController(RobotSimHarness.DRIVER_PORT);
    XboxController operator = new XboxController(RobotSimHarness.OPERATOR_PORT);
    // Disable input shaping for exact readback; production bindings can keep their own deadbands.
    driver.setLeftTriggerDeadband(0);
    operator.setRightTriggerDeadband(0);
    harness.enableTeleop();
    assertTrue(RobotState.isEnabled());
    harness.driver().setLeftTrigger(0.75);
    harness.operator().setRightTrigger(1.0);
    harness.operator().setAButton(true);
    harness.operator().setDpadUpButton(true); // 2027 Xbox D-pad directions are buttons.
    DriverStationSim.notifyNewData(); // Required after changing simulated controller inputs.
    assertTrue(harness.stepUntil(() -> operator.getAButton(), 5));
    harness.step();
    assertEquals(0.75, driver.getLeftTrigger(), 1e-6);
    assertEquals(1.0, operator.getRightTrigger(), 1e-6);
    assertTrue(operator.getDpadUpButton());

    harness.driver().setLeftTrigger(0);
    harness.operator().setRightTrigger(0);
    harness.operator().setAButton(false);
    harness.operator().setDpadUpButton(false);
    DriverStationSim.notifyNewData();
    harness.stepUntilOrFail("operator releases A", () -> !operator.getAButton(), 5);
    assertEquals(0, driver.getLeftTrigger(), 1e-6);
    assertEquals(0, operator.getRightTrigger(), 1e-6);
    assertFalse(operator.getDpadUpButton());
    // The extension also neutralizes inputs and cancels commands around every test.
  }

  @Test
  void customSensorHookIsRemovedWhenItsScopeEnds() {
    AtomicInteger calls = new AtomicInteger();
    try (SimFixture fixture = SimFixtures.createTestSubsystemFixture(harness)) {
      try (RobotSimHarness.HookRegistration hook =
          harness.addPreLoopHook(
              () -> {
                calls.incrementAndGet();
                // Feed a deterministic sensor input; this is not a mechanism physics model.
                fixture.encoders().values().forEach(state -> state.setRawPosition(0.25));
              })) {
        harness.step(3);
        assertEquals(3, calls.get());
      } // Remove sensor hook BEFORE closing the fixture whose devices it references.
      harness.step(2);
      assertEquals(3, calls.get(), "closed hook must no longer run");
    }
  }

  @Test
  void borrowedFixtureLeavesTheOwnersDevicesUsable() {
    try (SimFixture owner = SimFixtures.createTestSubsystemFixture(harness)) {
      // The three-argument constructor borrows handles. The outer fixture remains their owner.
      try (SimFixture borrowed =
          new SimFixture(
              harness,
              owner.motors().toArray(TalonFX[]::new),
              owner.encoders().keySet().toArray(CANcoder[]::new))) {
        assertEquals(owner.motors(), borrowed.motors());
        harness.step();
      }
      Command command = subsystem.runDutyCycleCommand(0.4);
      owner.startCommand(harness, command);
      try {
        harness.stepUntilOrFail(
            "duty cycle command starts",
            () -> Scheduler.getDefault().isRunning(command),
            MAX_LOOPS);
        owner.assertMotorsRunning(harness, "owner still usable after borrower closes", MAX_LOOPS);
      } finally {
        harness.disable();
      }
      owner.assertMotorsStopped(harness, "motors stopped before owner closes", MAX_LOOPS);
    }
  }
}

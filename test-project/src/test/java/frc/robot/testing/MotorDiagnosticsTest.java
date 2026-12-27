package frc.robot.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import badgerutils.testing.RobotSimHarness;
import badgerutils.testing.SimFixture;
import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import frc.robot.RobotContainer;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Exercise failure messages with the same simulated devices used by the command tests. */
@Timeout(60)
class MotorDiagnosticsTest extends RobotSimulationTestBase {
  @Test
  void timeoutReportsEveryMotorWithoutRecheckingThePredicate() {
    RobotSimHarness<RobotContainer> harness = simulation.harness();
    try (SimFixture fixture = SimFixtures.createTestSubsystemFixture(harness)) {
      harness.enableTeleop();
      AtomicInteger checks = new AtomicInteger();
      AssertionError timeout =
          assertThrows(
              AssertionError.class,
              () ->
                  fixture.checkMotorCondition(
                      harness,
                      "only CAN 1 passes",
                      motor -> {
                        checks.incrementAndGet();
                        return motor.getDeviceID() == 1;
                      },
                      2));

      // Two motors checked initially and after each of the two steps.
      assertEquals(6, checks.get());
      String message = timeout.getMessage();
      assertTrue(message.contains("2 loops waiting for: only CAN 1 passes"), message);
      assertTrue(message.contains("mode=TELEOPERATED enabled=true"), message);
      int left = message.indexOf("FAIL  Left (CAN 0)");
      int right = message.indexOf("PASS  Right (CAN 1)");
      assertTrue(left >= 0 && right > left, message);
      for (String row : new String[] {message.substring(left, right), message.substring(right)}) {
        assertTrue(row.contains("torqueCurrent="), row);
        assertTrue(row.contains("motorVoltage="), row);
        assertTrue(row.contains("closedLoopRef="), row);
        assertTrue(row.contains("remoteSensorInvalid="), row);
      }
    }
  }

  @Test
  void builtInChecksExplainTheThresholdAndUseCanIdsWithoutNames() {
    RobotSimHarness<RobotContainer> harness = simulation.harness();
    try (SimFixture owner = SimFixtures.createTestSubsystemFixture(harness);
        SimFixture fixture =
            new SimFixture(harness, owner.motors().toArray(TalonFX[]::new), new CANcoder[0])) {
      harness.disable();
      fixture.assertMotorsStopped(harness, "settle while disabled", 50);
      AssertionError running =
          assertThrows(
              AssertionError.class, () -> fixture.assertMotorsRunning(harness, "start motors", 0));
      assertTrue(running.getMessage().contains("enabled=false"), running::getMessage);
      assertTrue(running.getMessage().contains("> " + SimFixture.MIN_COMMAND_AMPS + " A"));
      assertTrue(running.getMessage().contains("FAIL  CAN 0"), running::getMessage);

      harness.enableTeleop();
      fixture.assertMotorsRunning(harness, "default drives both motors", 150);
      AssertionError stopped =
          assertThrows(
              AssertionError.class, () -> fixture.assertMotorsStopped(harness, "stop motors", 0));
      assertTrue(stopped.getMessage().contains("<= " + SimFixture.MIN_COMMAND_AMPS + " A"));
      assertTrue(stopped.getMessage().contains("FAIL  CAN 1"), stopped::getMessage);
    }
  }

  @Test
  void emptyFixtureFailsMotorChecksBeforeStepping() {
    RobotSimHarness<RobotContainer> harness = simulation.harness();
    AtomicInteger loops = new AtomicInteger();
    try (SimFixture fixture = new SimFixture(harness, new TalonFX[0], new CANcoder[0]);
        RobotSimHarness.HookRegistration hook = harness.addPreLoopHook(loops::incrementAndGet)) {
      AssertionError error =
          assertThrows(
              AssertionError.class, () -> fixture.assertMotorsStopped(harness, "intake idle", 10));
      assertTrue(error.getMessage().contains("no motors"));
      assertTrue(error.getMessage().contains("intake idle"));
      assertEquals(0, loops.get());
    }
  }
}

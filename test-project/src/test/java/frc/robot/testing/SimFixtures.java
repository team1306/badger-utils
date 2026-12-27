package frc.robot.testing;

import badgerutils.testing.RobotSimHarness;
import badgerutils.testing.SimFixture;
import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import frc.robot.Constants;

/** Team-specific device layouts belong here, not in the vendor library. */
public final class SimFixtures {
  private SimFixtures() {}

  /** Creates observer handles matching TestIOReal's IDs AND bus. Caller must close the fixture. */
  public static SimFixture createTestSubsystemFixture(RobotSimHarness<?> harness) {
    // Ownership transfers only after construction succeeds; clean up partial construction too.
    TalonFX left = new TalonFX(0, Constants.CAN_BUS);
    TalonFX right = new TalonFX(1, Constants.CAN_BUS);
    CANCoder encoder = new CANcoder(2, Constants.CAN_BUS);
    return new SimFixture(
        harness,
        new TalonFX[] {left, right},
        new CANcoder[] {encoder},
        SimFixture.DeviceOwnership.OWNED);
  }
}

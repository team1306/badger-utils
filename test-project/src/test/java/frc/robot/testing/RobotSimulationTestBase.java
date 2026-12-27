package frc.robot.testing;

import badgerutils.testing.RobotSimulationExtension;
import frc.robot.RobotContainer;
import frc.robot.SimulatedRobot;
import org.junit.jupiter.api.extension.RegisterExtension;

/** Inherit this one registration in every simulation test class; do not create another robot. */
public abstract class RobotSimulationTestBase {
  @RegisterExtension
  protected static final RobotSimulationExtension<RobotContainer> simulation =
      new RobotSimulationExtension<>(SimulatedRobot::new);
}

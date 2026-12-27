package frc.robot;

import badgerutils.testing.SimulationRobot;

/** Test-only adapter; the inherited getter returns the production robot's actual container. */
public class SimulatedRobot extends Robot implements SimulationRobot<RobotContainer> {
  @Override
  public void runLoopOnce() {
    loopFunc();
  }
}

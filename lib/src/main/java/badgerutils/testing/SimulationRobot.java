package badgerutils.testing;

/**
 * Adapter implemented by a team's simulation robot, usually a subclass of its production robot.
 *
 * <p>The factory supplied to {@link RobotSimHarness} must return an initialized robot with its
 * container and AdvantageKit logger ready. The harness initializes HAL before invoking the factory
 * and manages the logging cycle around each call to {@link #runLoopOnce()}.
 *
 * @param <C> the team's robot container type
 */
public interface SimulationRobot<C> {
  /** Runs one robot loop, including mode transitions and simulation periodic callbacks. */
  void runLoopOnce();

  /** Returns the team's robot container. */
  C getRobotContainer();
}

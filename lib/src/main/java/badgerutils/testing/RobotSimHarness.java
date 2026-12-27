package badgerutils.testing;

import com.ctre.phoenix6.unmanaged.Unmanaged;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.littletonrobotics.junction.AutoLogOutputManager;
import org.littletonrobotics.junction.Logger;
import org.wpilib.command3.Scheduler;
import org.wpilib.driverstation.RobotState;
import org.wpilib.driverstation.XboxController;
import org.wpilib.hardware.hal.AllianceStationID;
import org.wpilib.hardware.hal.HAL;
import org.wpilib.hardware.hal.RobotMode;
import org.wpilib.simulation.DriverStationSim;
import org.wpilib.simulation.SimHooks;
import org.wpilib.simulation.XboxControllerSim;
import org.wpilib.system.RobotController;

/**
 * Boots a team-supplied robot in simulation and drives it one loop at a time.
 *
 * <p>Use a shared {@link RobotSimulationExtension} registered with {@code @RegisterExtension} to
 * create the harness once and reset inputs between tests. The supplied factory is invoked only
 * after HAL and controller inputs are initialized.
 *
 * <p>Share one harness per JVM: robot startup may register commands and start AdvantageKit logging
 * that cannot be initialized a second time. Run simulation tests sequentially.
 *
 * @param <C> the team's robot container type
 */
public final class RobotSimHarness<C> {

  public static final double PERIOD_SECONDS = 0.02;

  private static final long PERIOD_MILLIS = (long) (PERIOD_SECONDS * 1000);

  public static final int DRIVER_PORT = 0;
  public static final int OPERATOR_PORT = 1;

  /**
   * Loops run after construction, before any test touches a control. The controls selector fires
   * its change callback a second time on the first logger cycle (its previous value starts as an
   * empty string), which re-runs {@code clear()} then {@code bind()}. Settling here means a held
   * input can never be swallowed by that re-bind.
   */
  private static final int SETTLE_LOOPS = 5;

  private final SimulationRobot<C> robot;
  private final XboxControllerSim driver;
  private final XboxControllerSim operator;
  private final PreLoopHooks preLoopHooks = new PreLoopHooks();

  /**
   * A removable loop callback. Closing it repeatedly is harmless and throws no checked exception.
   */
  public interface HookRegistration extends AutoCloseable {
    @Override
    void close();
  }

  /** Initializes simulation before invoking the factory for the team's initialized robot. */
  public RobotSimHarness(Supplier<? extends SimulationRobot<C>> robotFactory) {
    Objects.requireNonNull(robotFactory, "robotFactory");
    if (!HAL.initialize()) {
      throw new IllegalStateException("HAL.initialize failed; simulation natives may be missing");
    }
    SimHooks.setProgramStarted(true);
    SimHooks.restartTiming();
    // Deliberately NOT paused. SimHooks.stepTiming() blocks until every pending notifier alarm has
    // been serviced, and the robot leaves notifier threads parked (the IterativeRobotBase watchdog
    // among them), so stepping deadlocks. Phoenix also brings its simulated CAN bus up on a
    // real-time background thread. Running the clock free and pacing loops in real time is both
    // simpler and closer to how desktop simulation actually behaves.
    SimHooks.resumeTiming();

    // Reset first: the XboxControllerSim constructors set axis/button/POV counts, and resetData
    // would wipe them.
    DriverStationSim.resetData();
    driver = new XboxControllerSim(DRIVER_PORT);
    operator = new XboxControllerSim(OPERATOR_PORT);

    // Neutralize inputs BEFORE the robot is constructed, so no binding sees a spurious rising edge
    // as it is installed.
    neutralizeHid();
    DriverStationSim.setAllianceStationId(AllianceStationID.BLUE_1);
    DriverStationSim.setDsAttached(true);
    DriverStationSim.setFmsAttached(false);
    DriverStationSim.setRobotMode(RobotMode.TELEOPERATED);
    DriverStationSim.setEnabled(false);
    DriverStationSim.notifyNewData();

    // AdvantageKit's console capture buffers stdout unboundedly, which is pure overhead in tests.
    Logger.disableConsoleCapture();

    // Constructing Robot runs Logger.start() and builds RobotContainer, which installs bindings.
    robot = Objects.requireNonNull(robotFactory.get(), "robotFactory returned null");

    // Mirror what LoggedRobot.startCompetition() does after robotInit, so @AutoLogOutput fields are
    // registered and the cycle opened by Logger.start() is closed.
    AutoLogOutputManager.addObject(robot);
    Logger.AdvancedHooks.invokePeriodicAfterUser(0, 0);
    // Without startCompetition(), WPILib needs this notification to expose the selected mode.
    RobotState.observeUserProgramStarting();

    step(SETTLE_LOOPS);
  }

  /** Runs a single robot loop. */
  public void step() {
    step(1);
  }

  /** Runs {@code loops} robot loops, one robot period apart. */
  public void step(int loops) {
    for (int i = 0; i < loops; i++) {
      // Belt-and-braces: keeps Phoenix devices actuating even if the DS enable path lapses.
      Unmanaged.feedEnable((int) (PERIOD_MILLIS * 10));
      preLoopHooks.run();

      Logger.AdvancedHooks.invokePeriodicBeforeUser();
      long userCodeStart = RobotController.getTime();
      robot.runLoopOnce();
      long userCodeEnd = RobotController.getTime();
      Logger.AdvancedHooks.invokePeriodicAfterUser(userCodeEnd - userCodeStart, 0);

      // The clock free-runs, so pace loops in real time to give the HAL, Phoenix's device models,
      // and the notifier threads a period's worth of wall clock between cycles.
      sleep(PERIOD_MILLIS);
    }
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while running the robot simulation", e);
    }
  }

  /** Steps until {@code condition} holds, up to {@code maxLoops}. Returns whether it held. */
  public boolean stepUntil(BooleanSupplier condition, int maxLoops) {
    for (int i = 0; i < maxLoops; i++) {
      if (condition.getAsBoolean()) {
        return true;
      }
      step();
    }
    return condition.getAsBoolean();
  }

  /**
   * Steps until {@code condition} holds, throwing a described {@link AssertionError} if it never
   * does.
   */
  public void stepUntilOrFail(String description, BooleanSupplier condition, int maxLoops) {
    if (!stepUntil(condition, maxLoops)) {
      throw new AssertionError(
          "Timed out after " + maxLoops + " loops waiting for: " + description);
    }
  }

  /** Puts the Driver Station into enabled teleop and runs the transition loops. */
  public void enableTeleop() {
    setMode(true, RobotMode.TELEOPERATED);
  }

  /** Disables the robot and runs the transition loops. */
  public void disable() {
    setMode(false, RobotMode.TELEOPERATED);
  }

  private void setMode(boolean enabled, RobotMode mode) {
    DriverStationSim.setRobotMode(mode);
    DriverStationSim.setEnabled(enabled);
    DriverStationSim.notifyNewData();
    // Loop 1 refreshes DS data and runs the mode's init; loop 2 is the first full cycle in it.
    step(2);
  }

  /**
   * Gets the driver sim controller. {@code DriverStationSim.notifyNewData()}must be called after
   * inputting a control
   */
  public XboxControllerSim driver() {
    return driver;
  }

  /**
   * Gets the operator sim controller. {@code DriverStationSim.notifyNewData()}must be called after
   * inputting a control
   */
  public XboxControllerSim operator() {
    return operator;
  }

  public C robotContainer() {
    return robot.getRobotContainer();
  }

  /**
   * Registers a callback run before each loop, used by fixtures to feed simulated device inputs
   * (supply voltage, sensor readings) the way a physical robot would.
   *
   * @return a registration to close when the callback is no longer needed
   */
  public HookRegistration addPreLoopHook(Runnable hook) {
    return preLoopHooks.add(hook);
  }

  /** Returns all controls to neutral and cancels running commands. Called between tests. */
  void resetForTest() {
    neutralizeHid();
    DriverStationSim.notifyNewData();
    // Disabling lets any whileTrue command see its falling edge and run its end() action.
    disable();
    Scheduler.getDefault().cancelAll();
    step();
  }

  private void neutralizeHid() {
    for (int port : new int[] {DRIVER_PORT, OPERATOR_PORT}) {
      // XboxControllerSim configures the availability masks. The D-pad is represented by
      // buttons in the 2027 API, so reset every button, including the D-pad and Xbox button.
      for (XboxController.Axis axis : XboxController.Axis.values()) {
        DriverStationSim.setJoystickAxis(port, axis.value, 0.0);
      }
      for (XboxController.Button button : XboxController.Button.values()) {
        DriverStationSim.setJoystickButton(port, button.value, false);
      }
    }
  }
}

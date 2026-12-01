package badgerutils.testing;

import java.util.Objects;
import java.util.function.Supplier;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Lazily boots a team-supplied robot and resets controls around every test.
 *
 * <p>Register one shared instance using a static {@code @RegisterExtension} field in a common test
 * base class. All simulation tests must inherit that field so robot and logger initialization run
 * only once per JVM. Do not create a separate extension for each test class. Simulation tests must
 * run sequentially because they share robot, scheduler, and HAL state.
 *
 * @param <C> the team's robot container type
 */
public final class RobotSimulationExtension<C>
    implements BeforeAllCallback, BeforeEachCallback, AfterEachCallback {

  private final Supplier<? extends SimulationRobot<C>> robotFactory;
  private RobotSimHarness<C> harness;

  /** Stores the factory without constructing the robot or initializing HAL. */
  public RobotSimulationExtension(Supplier<? extends SimulationRobot<C>> robotFactory) {
    this.robotFactory = Objects.requireNonNull(robotFactory, "robotFactory");
  }

  @Override
  public synchronized void beforeAll(ExtensionContext context) {
    if (harness == null) {
      harness = new RobotSimHarness<>(robotFactory);
    }
  }

  /**
   * Returns the shared harness after JUnit has run this extension's {@code beforeAll} callback.
   *
   * @throws IllegalStateException if called before the extension is initialized
   */
  public synchronized RobotSimHarness<C> harness() {
    if (harness == null) {
      throw new IllegalStateException(
          "Simulation harness is not initialized; use a static @RegisterExtension field and access"
              + " harness() from @BeforeAll, @BeforeEach, or a test method.");
    }
    return harness;
  }

  @Override
  public void beforeEach(ExtensionContext context) {
    harness().resetForTest();
  }

  @Override
  public void afterEach(ExtensionContext context) {
    harness().resetForTest();
  }
}

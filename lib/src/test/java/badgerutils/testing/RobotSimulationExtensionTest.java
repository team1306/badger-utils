package badgerutils.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RobotSimulationExtensionTest {
  @Test
  void registeringExtensionDoesNotConstructRobot() {
    AtomicInteger constructions = new AtomicInteger();
    RobotSimulationExtension<Object> extension =
        new RobotSimulationExtension<>(
            () -> {
              constructions.incrementAndGet();
              throw new AssertionError("Robot must not be constructed before beforeAll");
            });

    assertThrows(IllegalStateException.class, extension::harness);
    assertEquals(0, constructions.get());
  }

  @Test
  void rejectsMissingFactoryBeforeInitializingSimulation() {
    assertThrows(NullPointerException.class, () -> new RobotSimulationExtension<>(null));
    assertThrows(NullPointerException.class, () -> new RobotSimHarness<>(null));
  }
}

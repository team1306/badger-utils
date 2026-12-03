# BadgerUtils
Utilities used by BadgerBOTS in robot code

## Installation

For the 2026 (stable) version, use this URL
```
https://raw.githubusercontent.com/team1306/badger-utils/2026-version/vendordep.json
```

For the 2027 alpha 8 version, use this URL
```
https://raw.githubusercontent.com/team1306/badger-utils/main/vendordep.json
```

The alpha 8 build uses WPILib/GradleRIO 2027.0.0-alpha-8 and AdvantageKit 27.0.0-alpha-7.
GradleRIO alpha 8 still requires the `2027_alpha7` compatibility identifier in vendor and project metadata.

## Simulation tests

Keep the robot adapter in your robot project's `src/test/java`, where it can extend your `Robot`:

```java
import badgerutils.testing.SimulationRobot;

public class SimulatedRobot extends Robot implements SimulationRobot<RobotContainer> {
  @Override
  public void runLoopOnce() {
    loopFunc();
  }

  @Override
  public RobotContainer getRobotContainer() {
    return robotContainer;
  }
}
```

Register one shared extension in a common base class for all simulation tests:

```java
import badgerutils.testing.RobotSimulationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;

public abstract class RobotSimulationTestBase {
  @RegisterExtension
  protected static final RobotSimulationExtension<RobotContainer> simulation =
      new RobotSimulationExtension<>(SimulatedRobot::new);
}
```

In tests extending this base class, use `simulation.harness()` for stepping and controller inputs,
and `simulation.harness().robotContainer()` for typed access to your container. Replace the old
`@ExtendWith(RobotSimulationExtension.class)` annotation and `RobotSimHarness.getInstance()` calls
with this registration and accessor. Access the harness in test methods or JUnit setup callbacks,
not field initializers.

The factory runs after HAL and neutral controller inputs are initialized. It must return a robot
whose container and AdvantageKit logger are initialized, as in the original constructor-based
setup. The harness manages AdvantageKit logging around `runLoopOnce()`.

All simulation test classes must share this extension and run sequentially in one JVM because HAL,
the command scheduler, and logging have shared state. The robot project must provide JUnit Jupiter
and the WPILib/Phoenix simulation natives through its GradleRIO test configuration.

### Fixture cleanup

Close each per-test fixture with try-with-resources (or in `@AfterEach` for fixtures created in
`@BeforeEach`). This removes its pre-loop callback so it does not accumulate across tests:

```java
try (SimFixture shooter = SimFixtures.createShooterSimFixture(simulation.harness())) {
  // Enable the robot, apply inputs, and assert outputs here.
}
```

For factories that create dedicated device handles, explicitly transfer ownership:

```java
return new SimFixture(
    harness,
    new TalonFX[] {new TalonFX(Constants.CanIds.INTAKE_LEFT_MOTOR_ID)},
    new CANcoder[] {},
    SimFixture.DeviceOwnership.OWNED);
```

`OWNED` closes those handles after unregistering the callback. The three-argument constructor
defaults to `BORROWED`: closing the fixture unregisters its callback but leaves the supplied handles
open. Use that default for handles obtained from the robot's subsystems. Do not mix borrowed and
owned handles in one fixture. Device ownership transfers only after construction succeeds.

Closing a fixture twice is harmless. Its device collections are read-only, and the fixture should
not be used after closing. Custom loop callbacks can also be removed by closing the registration
returned by `harness.addPreLoopHook(...)`. Create, use, and close fixtures on the sequential test
thread; closing a fixture does not cancel commands or reset the robot.

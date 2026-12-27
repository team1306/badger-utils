# BadgerUtils
Utilities used by BadgerBOTS in robot code

## Installation

For the 2026 (stable) version, use this URL
```
https://raw.githubusercontent.com/team1306/badger-utils/2026-version/vendordep.json
```

For the 2027 beta version (WPILib `2027.1-1.0-beta`), use this URL
```
https://raw.githubusercontent.com/team1306/badger-utils/main/vendordep.json
```

The library and test project require Java 25, AdvantageKit `27.0.0-beta-1`,
and Phoenix 6 `27.0.0-beta-1`. Install the WPILib 2027 beta toolchain before
building. From the repository root, run `./gradlew build` for the library and
`./test-project/gradlew -p test-project build` for the robot test project.
Ensure `JAVA_HOME` points to Java 25; with the Windows beta installation, this is
`C:\Users\Public\wpilib\2027\jdk\25`.

The NetworkTables helpers now use WPILib tunables, which AdvantageKit logs and
replays automatically. With AdvantageKit's default configuration, dashboard keys
are under `/Tunables` (for example, `/Tunables/Tuning/Subsystem/kP`).
`createSelectorFromEnum` now returns a WPILib `Selectable`; read its selection with
`getSelected()`.

The vendordep targets the BadgerUtils release `2027_beta_1.0.0`. Before distributing
the vendordep, publish that Git tag with these changes so JitPack can build the
matching artifact.

## Migrating to WPILib 2027 beta

| Removed BadgerUtils call | WPILib replacement |
| --- | --- |
| `RobotTriggers.autonomous()`, `teleop()`, `disabled()` | Call the same method on `org.wpilib.command3.button.RobotModeTriggers` |
| `LoggedNetworkTablesBuilder.createLoggedButton(key)` | `new Trigger(Tunables.addBoolean(key, false))` |
| `LoggedNetworkTablesBuilder.createLoggedButton(key, loop)` | `new Trigger(Scheduler.getDefault(), loop, Tunables.addBoolean(key, false))` |
| `Commands.createInstantCommand(action)` | `Command.noRequirements(coroutine -> action.run())` |
| `Commands.createRunEndCommand(action, onEnd, mechanism)` | `mechanism.runRepeatedly(action).whenCanceled(onEnd)` |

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

### Simulation examples

For runnable examples, see
[`SimulationFeaturesTest`](test-project/src/test/java/frc/robot/testing/SimulationFeaturesTest.java)
and the supporting adapter, shared test base, and fixture factory under `test-project/src/test/java`.
The suite covers typed subsystem access, command scheduling/cancellation, controller input delivery,
stepping and conditional waits, motor assertions and diagnostics, encoder input hooks, and both
owned and borrowed fixture lifetimes. This test robot has no production controller bindings, so
the controller example tests input readback separately from the subsystem command tests.

From `test-project`, with Java 25 configured, run:

```powershell
.\gradlew.bat :test --tests frc.robot.testing.SimulationFeaturesTest
```

The leading colon selects only the test project's test task, avoiding the same class filter being
applied to the library's separate unit tests. GradleRIO supplies desktop simulation natives. The
examples share one robot per JVM and disable JUnit parallel execution. The command test keeps
the robot's configured default, interrupts it with an idle command, and verifies that the default
resumes after cancellation. Disabling the robot should stop both motors.

### Motor assertion diagnostics

`assertMotorsRunning`, `assertMotorsStopped`, and `checkMotorCondition` automatically report
timeouts. Each report includes the assertion description, elapsed loops, robot mode, enabled
state, and a row for each motor in fixture order. The built-in checks include their torque
current thresholds. For custom checks, put the expected values and units in the description.

Motor names are optional. In your fixture factory, label the same handles you passed to the
constructor so failures show both names and CAN IDs.

```java
fixture.nameMotor(left, "Left").nameMotor(right, "Right");
```

An example timeout with a custom voltage check looks like this.

```text
Timed out after 25 loops waiting for: both motors above 1 V in magnitude
Robot mode=TELEOPERATED enabled=true
PASS  Left (CAN 0)  torqueCurrent=59.450 A  motorVoltage=-1.498 V  closedLoopRef=0.000  remoteSensorInvalid=false
FAIL  Right (CAN 1)  torqueCurrent=0.000 A  motorVoltage=0.000 V  closedLoopRef=0.000  remoteSensorInvalid=false
```

Each check evaluates every motor, so use a predicate without side effects. The result comes
from the last check. The fixture reads the diagnostic signals immediately afterward, without
stepping the robot again. The closed-loop reference uses the active control mode's units.
Encoder-only fixtures are valid, but motor assertions on them fail immediately.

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

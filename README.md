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

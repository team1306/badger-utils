package badgerutils.networktables;

import static org.wpilib.units.Units.Seconds;

import java.util.function.Consumer;
import org.wpilib.command3.Command;
import org.wpilib.command3.Scheduler;
import org.wpilib.command3.Trigger;
import org.wpilib.event.EventLoop;
import org.wpilib.tunable.Selectable;
import org.wpilib.tunable.TunableBoolean;
import org.wpilib.tunable.Tunables;

public final class LoggedNetworkTablesBuilder {

  private LoggedNetworkTablesBuilder() {}

  /**
   * Publishes a boolean tunable that resets to false 0.25 seconds after a rising edge.
   *
   * @param key the tunable key
   * @param eventLoop the event loop that polls the button
   * @return a trigger bound to the button
   */
  public static Trigger createLoggedAutoResettingButton(String key, EventLoop eventLoop) {
    TunableBoolean loggedNetworkBoolean = Tunables.addBoolean(key, false);

    return new Trigger(Scheduler.getDefault(), eventLoop, loggedNetworkBoolean)
        .onTrue(
            Command.noRequirements(
                    coroutine -> {
                      coroutine.wait(Seconds.of(.25));
                      loggedNetworkBoolean.set(false);
                    })
                .named("AutoResettingButton"));
  }

  /**
   * {@code eventLoop} defaults to the default button loop of the {@link Scheduler}
   *
   * @see #createLoggedAutoResettingButton(String, EventLoop)
   */
  public static Trigger createLoggedAutoResettingButton(String key) {
    return createLoggedAutoResettingButton(key, Scheduler.getDefault().getDefaultEventLoop());
  }

  /**
   * Creates a {@link Selectable} that contains the name of each Enum constant as an option.
   *
   * @param key the key on NetworkTables
   * @param tEnum the class of the Enum
   * @param startingValue the starting Enum value to use on the {@code Selectable}
   * @param onValueChange a {@link Consumer} that gets called on startup, and whenever the selector
   *     changes with the value it changed to
   * @param <T> the type of the Enum
   * @return the created and published {@code Selectable}
   */
  public static <T extends Enum<T>> Selectable<Enum<T>> createSelectorFromEnum(
      String key, Class<T> tEnum, Enum<T> startingValue, Consumer<Enum<T>> onValueChange) {
    Selectable<Enum<T>> chooser = new Selectable<>();

    chooser.addDefault(startingValue.toString(), startingValue);
    for (Enum<T> value : tEnum.getEnumConstants()) {
      if (value == startingValue) {
        continue;
      }
      chooser.add(value.toString(), value);
    }
    chooser.onChange((name, value) -> onValueChange.accept(value));
    Tunables.publish(key, chooser);
    onValueChange.accept(startingValue);
    return chooser;
  }

  /**
   * {@code defaultValue} defaults to the first defined Enum constant
   *
   * @see #createSelectorFromEnum(String, Class, Enum, Consumer)
   */
  public static <T extends Enum<T>> Selectable<Enum<T>> createSelectorFromEnum(
      String key, Class<T> tEnum, Consumer<Enum<T>> onValueChange) {
    return createSelectorFromEnum(key, tEnum, tEnum.getEnumConstants()[0], onValueChange);
  }
}

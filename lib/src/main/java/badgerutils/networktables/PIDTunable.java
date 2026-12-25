package badgerutils.networktables;

import com.ctre.phoenix6.configs.SlotConfigs;
import com.ctre.phoenix6.hardware.TalonFX;
import org.wpilib.tunable.TunableConfig;
import org.wpilib.tunable.TunableOption;
import org.wpilib.tunable.TunableTable;
import org.wpilib.tunable.Tunables;

/** Publishes PID and feedforward gains and applies tuned values to a group of TalonFX motors. */
public class PIDTunable {
  private final TalonFX[] motors;
  private final SlotConfigs config;

  /**
   * Publishes a copy of the slot's gains under {@code Tuning/<subsystemName>}.
   *
   * @param subsystemName the subsystem to tune
   * @param defaultConfig the initial slot configuration, left unchanged by tuning
   * @param motors the motors to update when a gain is tuned
   */
  public PIDTunable(String subsystemName, SlotConfigs defaultConfig, TalonFX... motors) {
    this.motors = motors;
    this.config = defaultConfig.clone();

    TunableTable table = Tunables.getTable("Tuning/" + subsystemName);
    TunableConfig options = TunableConfig.of(TunableOption.onTune(this::updatePID));

    table.publishDouble("kP", () -> config.kP, v -> config.kP = v, options);
    table.publishDouble("kI", () -> config.kI, v -> config.kI = v, options);
    table.publishDouble("kD", () -> config.kD, v -> config.kD = v, options);
    table.publishDouble("kS", () -> config.kS, v -> config.kS = v, options);
    table.publishDouble("kV", () -> config.kV, v -> config.kV = v, options);
    table.publishDouble("kG", () -> config.kG, v -> config.kG = v, options);
    table.publishDouble("kA", () -> config.kA, v -> config.kA = v, options);
  }

  private void updatePID() {
    for (TalonFX motor : motors) {
      motor.getConfigurator().apply(config);
    }
  }
}

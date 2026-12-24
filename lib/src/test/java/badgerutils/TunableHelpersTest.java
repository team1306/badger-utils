package badgerutils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import badgerutils.networktables.LoggedNetworkTablesBuilder;
import badgerutils.networktables.PIDTunable;

import com.ctre.phoenix6.configs.SlotConfigs;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.wpilib.tunable.MockTunableBackend;
import org.wpilib.tunable.Selectable;
import org.wpilib.tunable.TunableRegistry;

class TunableHelpersTest {
  private MockTunableBackend backend;

  private enum Mode {
    FIRST,
    SECOND
  }

  @BeforeEach
  void setUp() {
    TunableRegistry.reset();
    backend = new MockTunableBackend();
    TunableRegistry.registerBackend("", backend);
  }

  @AfterEach
  void tearDown() {
    TunableRegistry.reset();
  }

  @Test
  void tuningGainsKeepsTheOriginalSlotAndOtherSubsystemsIndependent() {
    SlotConfigs defaults =
        new SlotConfigs().withKP(1).withKI(2).withKD(3).withKS(4).withKV(5).withKG(6).withKA(7);
    new PIDTunable("Arm", defaults);
    new PIDTunable("Wrist", defaults);

    List<String> gains = List.of("kP", "kI", "kD", "kS", "kV", "kG", "kA");
    for (int i = 0; i < gains.size(); i++) {
      String key = "/Tuning/Arm/" + gains.get(i);
      assertEquals(i + 1.0, backend.getDouble(key));
      backend.setDouble(key, i + 10.0);
    }
    TunableRegistry.update();

    for (int i = 0; i < gains.size(); i++) {
      assertEquals(i + 10.0, backend.getDouble("/Tuning/Arm/" + gains.get(i)));
      assertEquals(i + 1.0, backend.getDouble("/Tuning/Wrist/" + gains.get(i)));
    }
    assertEquals(1.0, defaults.kP);
  }

  @Test
  void enumSelectorPublishesOptionsAndCallsBackOnStartupAndTuning() {
    List<Enum<Mode>> changes = new ArrayList<>();
    try (Selectable<Enum<Mode>> selector =
        LoggedNetworkTablesBuilder.createSelectorFromEnum(
            "Mode", Mode.class, Mode.SECOND, changes::add)) {
      assertEquals(Mode.SECOND, selector.getSelected());
      assertEquals(List.of(Mode.SECOND), changes);
      assertEquals("SECOND", backend.getValue("/Mode/default", String.class));

      backend.setValue("/Mode/selected", "FIRST");
      TunableRegistry.update();
      assertEquals(Mode.FIRST, selector.getSelected());
      assertEquals(List.of(Mode.SECOND, Mode.FIRST), changes);
    }
  }

  @Test
  void enumSelectorDefaultsToFirstConstant() {
    List<Enum<Mode>> changes = new ArrayList<>();
    try (Selectable<Enum<Mode>> selector =
        LoggedNetworkTablesBuilder.createSelectorFromEnum("Mode", Mode.class, changes::add)) {
      assertEquals(Mode.FIRST, selector.getSelected());
      assertEquals(List.of(Mode.FIRST), changes);
    }
  }
}

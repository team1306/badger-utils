package badgerutils.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PreLoopHooksTest {
  @Test
  void closingRegistrationStopsFutureCallsAndIsIdempotent() {
    PreLoopHooks hooks = new PreLoopHooks();
    AtomicInteger calls = new AtomicInteger();
    RobotSimHarness.HookRegistration registration = hooks.add(calls::incrementAndGet);
    hooks.run();
    registration.close();
    registration.close();
    hooks.run();
    assertEquals(1, calls.get());
  }

  @Test
  void duplicateCallbacksHaveIndependentRegistrations() {
    PreLoopHooks hooks = new PreLoopHooks();
    AtomicInteger calls = new AtomicInteger();
    Runnable callback = calls::incrementAndGet;
    RobotSimHarness.HookRegistration first = hooks.add(callback);
    RobotSimHarness.HookRegistration second = hooks.add(callback);
    first.close();
    first.close();
    hooks.run();
    assertEquals(1, calls.get());
    second.close();
    hooks.run();
    assertEquals(1, calls.get());
  }

  @Test
  void closingDuringIterationSkipsRemovedCallbackInCurrentSnapshot() {
    PreLoopHooks hooks = new PreLoopHooks();
    AtomicInteger calls = new AtomicInteger();
    RobotSimHarness.HookRegistration[] later = new RobotSimHarness.HookRegistration[1];
    hooks.add(() -> later[0].close());
    later[0] = hooks.add(calls::incrementAndGet);
    hooks.run();
    assertEquals(0, calls.get());
  }

  @Test
  void rejectsNullCallback() {
    assertThrows(NullPointerException.class, () -> new PreLoopHooks().add(null));
  }
}

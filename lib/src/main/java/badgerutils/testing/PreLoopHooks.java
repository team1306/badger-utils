package badgerutils.testing;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Independently removable registrations, including when the same callback is registered twice. */
final class PreLoopHooks {
  private final CopyOnWriteArrayList<Entry> entries = new CopyOnWriteArrayList<>();

  RobotSimHarness.HookRegistration add(Runnable hook) {
    Entry entry = new Entry(Objects.requireNonNull(hook, "hook"));
    entries.add(entry);
    return entry;
  }

  void run() {
    entries.forEach(t -> t.run());
  }

  private final class Entry implements RobotSimHarness.HookRegistration {
    private Runnable hook;

    Entry(Runnable hook) {
      this.hook = hook;
    }

    synchronized void run() {
      if (hook != null) {
        hook.run();
      }
    }

    @Override
    public synchronized void close() {
      hook = null;
      entries.remove(this);
    }
  }
}

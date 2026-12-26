package com.learn.backend.battle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Runs scheduled tasks only when the test advances time, moving the fake clock to each task's due time. */
class ManualScheduler implements GameScheduler {

    private static final class Task {
        final long dueAt;
        final long order;
        final Runnable runnable;
        boolean cancelled;

        Task(long dueAt, long order, Runnable runnable) {
            this.dueAt = dueAt;
            this.order = order;
            this.runnable = runnable;
        }
    }

    private final MutableClock clock;
    private final List<Task> tasks = new ArrayList<>();
    private long counter;

    ManualScheduler(MutableClock clock) {
        this.clock = clock;
    }

    @Override
    public Handle schedule(Runnable task, long delayMs) {
        Task t = new Task(clock.millis() + delayMs, counter++, task);
        tasks.add(t);
        return () -> t.cancelled = true;
    }

    void advance(long ms) {
        long target = clock.millis() + ms;
        while (true) {
            Task next = tasks.stream()
                    .filter(t -> !t.cancelled && t.dueAt <= target)
                    .min(Comparator.<Task>comparingLong(t -> t.dueAt).thenComparingLong(t -> t.order))
                    .orElse(null);
            if (next == null) {
                break;
            }
            tasks.remove(next);
            clock.set(next.dueAt);
            next.runnable.run();
        }
        clock.set(target);
    }

    long pendingCount() {
        return tasks.stream().filter(t -> !t.cancelled).count();
    }
}

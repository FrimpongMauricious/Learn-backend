package com.learn.backend.battle;

/**
 * Runs delayed tasks for the game engine. The real implementation wraps a ScheduledExecutorService; tests use a
 * manual scheduler driven by a fake clock.
 *
 * NOTE: timers live in this JVM only. Running more than one backend instance would need a shared scheduler
 * (or routing every battle to one instance), because another instance could not advance this one's battles.
 */
public interface GameScheduler {

    Handle schedule(Runnable task, long delayMs);

    @FunctionalInterface
    interface Handle {
        void cancel();
    }
}

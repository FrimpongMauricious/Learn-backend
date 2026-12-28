package com.learn.backend.battle.rtdb;

import com.google.api.core.SettableApiFuture;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** The blocking wait behind updateAndWait: returns only once Firebase confirms, and never throws. */
class FirebaseRtdbWriterAwaitTest {

    @Test
    void waitsUntilTheWriteIsConfirmed() {
        SettableApiFuture<Void> write = SettableApiFuture.create();
        CompletableFuture.runAsync(() -> write.set(null),
                CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS));

        long start = System.nanoTime();
        boolean confirmed = FirebaseRtdbWriter.await("update battles/x", write, Duration.ofSeconds(5));

        assertThat(confirmed).isTrue();
        assertThat(write.isDone()).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(100));
    }

    @Test
    void timeoutReturnsFalse() {
        long start = System.nanoTime();
        boolean confirmed = FirebaseRtdbWriter.await("update battles/x", SettableApiFuture.create(),
                Duration.ofMillis(200));

        assertThat(confirmed).isFalse();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void failureReturnsFalse() {
        SettableApiFuture<Void> write = SettableApiFuture.create();
        write.setException(new IllegalStateException("Permission denied"));

        assertThat(FirebaseRtdbWriter.await("update battles/x", write, Duration.ofSeconds(5))).isFalse();
    }
}

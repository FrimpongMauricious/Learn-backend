package com.learn.backend.battle.rtdb;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the server writes to (and the one thing it watches in) the Firebase Realtime Database.
 * Clients never write game state; only this interface does. Kept small so tests can use
 * {@link InMemoryRtdbWriter} instead of Firebase.
 *
 * Values must be RTDB-compatible: Map, List, String, Number, Boolean or null (null deletes).
 */
public interface RtdbWriter {

    /** Replaces the value at {@code path}. */
    void set(String path, Object value);

    /**
     * Atomic multi-path update relative to {@code path}: each key (which may contain '/') is replaced;
     * other children are left untouched. A null value deletes that key.
     */
    void update(String path, Map<String, Object> values);

    /**
     * Like {@link #update}, but blocks until the database has confirmed the write, for at most {@code timeout}.
     * Returns true when confirmed; false when it failed or timed out (the writer logs a WARN with the path, which
     * contains the battle id). Never throws. Only for writes a response depends on (lobby membership): game
     * broadcasts use the asynchronous {@link #update}.
     */
    boolean updateAndWait(String path, Map<String, Object> values, Duration timeout);

    void delete(String path);

    /**
     * Watches /battles/{battleId}/players/{uid}/connected (written by clients via onDisconnect presence).
     * Returns a handle that stops watching when closed.
     */
    AutoCloseable watchPresence(UUID battleId, PresenceListener listener);

    @FunctionalInterface
    interface PresenceListener {
        void onPresence(UUID userId, boolean connected);
    }
}

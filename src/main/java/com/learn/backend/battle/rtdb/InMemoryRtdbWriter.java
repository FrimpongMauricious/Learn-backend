package com.learn.backend.battle.rtdb;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory stand-in for the Realtime Database: a tree of nested maps with the same set/update/delete
 * semantics. Used by unit tests, and by the app when battles.fake-rtdb=true (local testing without Firebase).
 */
public class InMemoryRtdbWriter implements RtdbWriter {

    private static final Logger log = LoggerFactory.getLogger(InMemoryRtdbWriter.class);

    private final Map<String, Object> root = new LinkedHashMap<>();
    private final Map<UUID, PresenceListener> presenceListeners = new ConcurrentHashMap<>();
    private final List<String> writeLog = new ArrayList<>();
    private boolean failAwaitedWrites;

    @Override
    public synchronized void set(String path, Object value) {
        writeLog.add("set " + path);
        log.debug("RTDB set {} = {}", path, value);
        put(segments(path), copy(value));
    }

    @Override
    public synchronized void update(String path, Map<String, Object> values) {
        writeLog.add("update " + path + " " + values.keySet());
        log.debug("RTDB update {} {}", path, values);
        for (Map.Entry<String, Object> e : values.entrySet()) {
            put(segments(path + "/" + e.getKey()), copy(e.getValue()));
        }
    }

    /** Synchronous here, so confirmed at once; logged as "awaited update" so tests can tell it apart. */
    @Override
    public synchronized boolean updateAndWait(String path, Map<String, Object> values, Duration timeout) {
        if (failAwaitedWrites) {
            writeLog.add("awaited update FAILED " + path + " " + values.keySet());
            log.warn("RTDB update {} failed (simulated)", path);
            return false;
        }
        writeLog.add("awaited update " + path + " " + values.keySet());
        log.debug("RTDB awaited update {} {}", path, values);
        for (Map.Entry<String, Object> e : values.entrySet()) {
            put(segments(path + "/" + e.getKey()), copy(e.getValue()));
        }
        return true;
    }

    /** Test helper: make awaited writes fail (nothing is written, updateAndWait returns false). */
    public synchronized void failAwaitedWrites(boolean fail) {
        this.failAwaitedWrites = fail;
    }

    @Override
    public synchronized void delete(String path) {
        writeLog.add("delete " + path);
        log.debug("RTDB delete {}", path);
        put(segments(path), null);
    }

    @Override
    public AutoCloseable watchPresence(UUID battleId, PresenceListener listener) {
        presenceListeners.put(battleId, listener);
        return () -> presenceListeners.remove(battleId, listener);
    }

    /** Test helper: what a client's presence write would trigger. Calls the listener outside any lock. */
    public void simulatePresence(UUID battleId, UUID userId, boolean connected) {
        synchronized (this) {
            put(segments("battles/" + battleId + "/players/" + userId + "/connected"), connected);
        }
        PresenceListener listener = presenceListeners.get(battleId);
        if (listener != null) {
            listener.onPresence(userId, connected);
        }
    }

    /** Value at a path (a copy of the subtree), or null. */
    @SuppressWarnings("unchecked")
    public synchronized Object get(String path) {
        Object node = root;
        for (String s : segments(path)) {
            if (!(node instanceof Map<?, ?> map)) {
                return null;
            }
            node = ((Map<String, Object>) map).get(s);
            if (node == null) {
                return null;
            }
        }
        return copy(node);
    }

    public synchronized List<String> writeLog() {
        return List.copyOf(writeLog);
    }

    @SuppressWarnings("unchecked")
    private void put(String[] segs, Object value) {
        Map<String, Object> node = root;
        for (int i = 0; i < segs.length - 1; i++) {
            Object child = node.get(segs[i]);
            if (!(child instanceof Map)) {
                if (value == null) {
                    return; // deleting something that doesn't exist
                }
                child = new LinkedHashMap<String, Object>();
                node.put(segs[i], child);
            }
            node = (Map<String, Object>) child;
        }
        String last = segs[segs.length - 1];
        if (value == null) {
            node.remove(last);
        } else {
            node.put(last, value);
        }
    }

    private static String[] segments(String path) {
        return path.replaceAll("^/+|/+$", "").split("/+");
    }

    @SuppressWarnings("unchecked")
    private static Object copy(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((Map<String, Object>) map).forEach((k, v) -> {
                if (v != null) {
                    out.put(k, copy(v));
                }
            });
            return out;
        }
        if (value instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        return value;
    }
}

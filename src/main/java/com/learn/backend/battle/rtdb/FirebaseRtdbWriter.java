package com.learn.backend.battle.rtdb;

import com.google.api.core.ApiFuture;
import com.google.api.core.ApiFutureCallback;
import com.google.api.core.ApiFutures;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Real RTDB writer using the Firebase Admin SDK (which bypasses security rules). Writes are asynchronous; the
 * SDK delivers them in order from this single client. Failures are logged, never thrown into the game loop.
 * {@link #updateAndWait} is the one blocking write, for lobby membership that a response depends on.
 */
public class FirebaseRtdbWriter implements RtdbWriter {

    private static final Logger log = LoggerFactory.getLogger(FirebaseRtdbWriter.class);

    private final FirebaseDatabase database;

    public FirebaseRtdbWriter(FirebaseDatabase database) {
        this.database = database;
    }

    @Override
    public void set(String path, Object value) {
        logFailure("set " + path, database.getReference(path).setValueAsync(value));
    }

    @Override
    public void update(String path, Map<String, Object> values) {
        logFailure("update " + path, database.getReference(path).updateChildrenAsync(values));
    }

    @Override
    public boolean updateAndWait(String path, Map<String, Object> values, Duration timeout) {
        return await("update " + path, database.getReference(path).updateChildrenAsync(values), timeout);
    }

    /** Waits for a write's confirmation. Package-private for tests. */
    static boolean await(String what, ApiFuture<Void> future, Duration timeout) {
        try {
            future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException e) {
            log.warn("RTDB {} not confirmed within {} ms; continuing without it", what, timeout.toMillis());
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("RTDB {} failed: {}", what, cause.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("RTDB {} interrupted while waiting for confirmation", what);
        }
        return false;
    }

    @Override
    public void delete(String path) {
        logFailure("delete " + path, database.getReference(path).removeValueAsync());
    }

    @Override
    public AutoCloseable watchPresence(UUID battleId, PresenceListener listener) {
        DatabaseReference players = database.getReference("battles/" + battleId + "/players");
        ChildEventListener childListener = new ChildEventListener() {
            @Override
            public void onChildAdded(DataSnapshot snapshot, String previousChildName) {
                emit(snapshot);
            }

            @Override
            public void onChildChanged(DataSnapshot snapshot, String previousChildName) {
                emit(snapshot);
            }

            @Override
            public void onChildRemoved(DataSnapshot snapshot) {
            }

            @Override
            public void onChildMoved(DataSnapshot snapshot, String previousChildName) {
            }

            @Override
            public void onCancelled(DatabaseError error) {
                log.warn("Presence watch for battle {} cancelled: {}", battleId, error.getMessage());
            }

            private void emit(DataSnapshot snapshot) {
                Object connected = snapshot.child("connected").getValue();
                if (!(connected instanceof Boolean value)) {
                    return;
                }
                try {
                    listener.onPresence(UUID.fromString(snapshot.getKey()), value);
                } catch (IllegalArgumentException ignored) {
                    // Not a user-id key; ignore.
                }
            }
        };
        players.addChildEventListener(childListener);
        return () -> players.removeEventListener(childListener);
    }

    private static void logFailure(String what, ApiFuture<Void> future) {
        ApiFutures.addCallback(future, new ApiFutureCallback<>() {
            @Override
            public void onFailure(Throwable t) {
                log.error("RTDB {} failed: {}", what, t.getMessage());
            }

            @Override
            public void onSuccess(Void result) {
            }
        }, MoreExecutors.directExecutor());
    }
}

package com.learn.backend.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.FirebaseDatabase;
import com.learn.backend.battle.BattleFeature;
import com.learn.backend.battle.rtdb.FirebaseRtdbWriter;
import com.learn.backend.battle.rtdb.InMemoryRtdbWriter;
import com.learn.backend.battle.rtdb.RtdbWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Initialises the Firebase Admin SDK once at startup from the service-account key and FIREBASE_DATABASE_URL.
 * The key comes from FIREBASE_CREDENTIALS_JSON (the whole JSON, base64-encoded; preferred, so the key never
 * has to be a file in the image) or else from the file at FIREBASE_CREDENTIALS_PATH.
 * If either is missing (or init fails) the app still starts: battle endpoints return 503. Credential contents
 * are never logged.
 */
@Configuration
public class FirebaseConfig {

    private static final Logger log = LoggerFactory.getLogger(FirebaseConfig.class);

    private final BattleFeature feature;
    private final RtdbWriter rtdbWriter;

    public FirebaseConfig(@Value("${firebase.credentials-json:}") String credentialsJson,
                          @Value("${firebase.credentials-path:}") String credentialsPath,
                          @Value("${firebase.database-url:}") String databaseUrl,
                          @Value("${battles.fake-rtdb:false}") boolean fakeRtdb) {
        if (fakeRtdb) {
            log.warn("battles.fake-rtdb=true: battles run against an IN-MEMORY Realtime Database stand-in. "
                    + "Phones get no live updates and sign-in tokens are unavailable. Local testing only.");
            feature = new BattleFeature(true, null);
            rtdbWriter = new InMemoryRtdbWriter();
            return;
        }

        boolean hasJson = credentialsJson != null && !credentialsJson.isBlank();
        boolean hasPath = credentialsPath != null && !credentialsPath.isBlank();
        List<String> missing = new ArrayList<>();
        if (!hasJson && !hasPath) {
            missing.add("FIREBASE_CREDENTIALS_JSON (or FIREBASE_CREDENTIALS_PATH)");
        }
        if (databaseUrl == null || databaseUrl.isBlank()) {
            missing.add("FIREBASE_DATABASE_URL");
        }
        if (!missing.isEmpty()) {
            log.error("Battles are not configured: {} not set. The app will run, but battle endpoints "
                    + "return 503 until Firebase is configured (see README).", String.join(" and ", missing));
            feature = new BattleFeature(false, null);
            rtdbWriter = new DisabledRtdbWriter();
            return;
        }

        byte[] credentials;
        String source;
        if (hasJson) {
            // The env var wins when both are set. Never log its value.
            source = "FIREBASE_CREDENTIALS_JSON";
            try {
                credentials = Base64.getMimeDecoder().decode(credentialsJson.trim());
            } catch (IllegalArgumentException e) {
                log.error("Battles are not configured: FIREBASE_CREDENTIALS_JSON is not valid base64. "
                        + "Encode the whole service-account JSON file (see README). Battle endpoints will return 503.");
                feature = new BattleFeature(false, null);
                rtdbWriter = new DisabledRtdbWriter();
                return;
            }
        } else {
            source = "FIREBASE_CREDENTIALS_PATH";
            Path path = Path.of(credentialsPath.trim());
            if (!Files.isReadable(path)) {
                log.error("Battles are not configured: the file at FIREBASE_CREDENTIALS_PATH ({}) does not exist "
                        + "or is not readable. Battle endpoints will return 503.", path.toAbsolutePath());
                feature = new BattleFeature(false, null);
                rtdbWriter = new DisabledRtdbWriter();
                return;
            }
            try {
                credentials = Files.readAllBytes(path);
            } catch (IOException e) {
                log.error("Battles are not configured: could not read FIREBASE_CREDENTIALS_PATH ({}). "
                        + "Battle endpoints will return 503.", e.getClass().getSimpleName());
                feature = new BattleFeature(false, null);
                rtdbWriter = new DisabledRtdbWriter();
                return;
            }
        }

        BattleFeature f;
        RtdbWriter w;
        try (InputStream in = new ByteArrayInputStream(credentials)) {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(in))
                    .setDatabaseUrl(databaseUrl.trim())
                    .build();
            FirebaseApp app = FirebaseApp.getApps().isEmpty()
                    ? FirebaseApp.initializeApp(options)
                    : FirebaseApp.getInstance();
            FirebaseAuth auth = FirebaseAuth.getInstance(app);
            f = new BattleFeature(true, auth::createCustomToken);
            w = new FirebaseRtdbWriter(FirebaseDatabase.getInstance(app));
            log.info("Firebase initialised for Battle Mode (credentials from {}, database {})",
                    source, databaseUrl.trim());
        } catch (Exception e) {
            // Only the exception type: messages from credential parsing are not logged, to be safe.
            log.error("Battles are not configured: Firebase initialisation failed ({}). Check that "
                    + "{} holds a service-account JSON and FIREBASE_DATABASE_URL is the Realtime Database URL. "
                    + "Battle endpoints will return 503.", e.getClass().getSimpleName(), source);
            f = new BattleFeature(false, null);
            w = new DisabledRtdbWriter();
        }
        feature = f;
        rtdbWriter = w;
    }

    @Bean
    public BattleFeature battleFeature() {
        return feature;
    }

    @Bean
    public RtdbWriter rtdbWriter() {
        return rtdbWriter;
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Used when battles are disabled; nothing calls it because battle endpoints return 503 first. */
    static class DisabledRtdbWriter implements RtdbWriter {
        @Override public void set(String path, Object value) { }
        @Override public void update(String path, Map<String, Object> values) { }
        @Override public boolean updateAndWait(String path, Map<String, Object> values, Duration timeout) { return true; }
        @Override public void delete(String path) { }
        @Override public AutoCloseable watchPresence(UUID battleId, PresenceListener listener) { return () -> { }; }
    }
}

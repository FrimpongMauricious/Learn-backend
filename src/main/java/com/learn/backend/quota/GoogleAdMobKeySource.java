package com.learn.backend.quota;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Fetches Google's AdMob verifier keys ({"keys":[{"keyId":..., "pem":"-----BEGIN PUBLIC KEY-----..."}]}) and caches
 * them for a day. An unknown key_id (Google rotated keys) triggers a refetch, at most once a minute.
 */
@Component
public class GoogleAdMobKeySource implements AdMobKeySource {

    private static final Logger log = LoggerFactory.getLogger(GoogleAdMobKeySource.class);
    static final Duration CACHE_TTL = Duration.ofHours(24);
    static final Duration MIN_REFETCH_INTERVAL = Duration.ofMinutes(1);

    private final String keysUrl;
    private final ObjectMapper json;
    private final Clock clock;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private Map<Long, PublicKey> keys = Map.of();
    private Instant fetchedAt = Instant.EPOCH;
    private Instant lastAttempt = Instant.EPOCH;

    public GoogleAdMobKeySource(
            @Value("${admob.ssv.keys-url:https://www.gstatic.com/admob/reward/verifier-keys.json}") String keysUrl,
            ObjectMapper json, Clock clock) {
        this.keysUrl = keysUrl;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public synchronized Optional<PublicKey> find(long keyId) {
        Instant now = clock.instant();
        boolean stale = now.isAfter(fetchedAt.plus(CACHE_TTL));
        boolean unknown = !keys.containsKey(keyId);
        if ((stale || unknown) && now.isAfter(lastAttempt.plus(MIN_REFETCH_INTERVAL))) {
            lastAttempt = now;
            try {
                keys = fetch();
                fetchedAt = now;
            } catch (Exception e) {
                // Keep the old keys: a Google outage shouldn't reject callbacks signed with a key we already have.
                log.error("Could not fetch AdMob verifier keys from {}", keysUrl, e);
            }
        }
        return Optional.ofNullable(keys.get(keyId));
    }

    private Map<Long, PublicKey> fetch() throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(URI.create(keysUrl)).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        Map<Long, PublicKey> parsed = new HashMap<>();
        for (JsonNode k : json.readTree(response.body()).path("keys")) {
            parsed.put(k.path("keyId").asLong(), parsePem(k.path("pem").asText()));
        }
        if (parsed.isEmpty()) {
            throw new IllegalStateException("no keys in response");
        }
        return Map.copyOf(parsed);
    }

    /** An EC public key from "-----BEGIN PUBLIC KEY-----" PEM (X.509 SubjectPublicKeyInfo). */
    public static PublicKey parsePem(String pem) throws Exception {
        String base64 = pem.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }
}

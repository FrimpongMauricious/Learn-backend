package com.learn.backend.quota;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Verifies an AdMob rewarded-ad server-side verification (SSV) callback.
 *
 * Google signs the raw query string up to (not including) "&signature=" with ECDSA/SHA-256; signature (web-safe
 * base64, DER) and key_id are the last two parameters. Reward facts are read only from the signed part, so nothing
 * appended after the signature counts. After the signature: user_id must be one of our user ids
 * (the app sets it with ServerSideVerificationOptions), transaction_id must be present, and reward_item must match
 * ADMOB_REWARD_ITEM when that is set.
 */
@Component
public class AdMobSsvVerifier {

    /** The verified facts the grant needs. */
    public record VerifiedReward(UUID userId, String transactionId) {
    }

    public static class InvalidSsvException extends Exception {
        public InvalidSsvException(String message) {
            super(message);
        }
    }

    private static final String SIGNATURE_PARAM = "&signature=";

    private final AdMobKeySource keys;
    private final String expectedRewardItem;

    public AdMobSsvVerifier(AdMobKeySource keys, @Value("${admob.ssv.reward-item:}") String expectedRewardItem) {
        this.keys = keys;
        this.expectedRewardItem = expectedRewardItem == null ? "" : expectedRewardItem.trim();
    }

    /** @param rawQuery the request's query string exactly as received (not decoded) */
    public VerifiedReward verify(String rawQuery) throws InvalidSsvException {
        if (rawQuery == null || rawQuery.isEmpty()) {
            throw new InvalidSsvException("empty query");
        }
        int sigAt = rawQuery.indexOf(SIGNATURE_PARAM);
        if (sigAt <= 0) {
            throw new InvalidSsvException("no signature");
        }
        String signedContent = rawQuery.substring(0, sigAt);
        // Only the signed part is trusted for the reward's facts; signature and key_id come from the rest.
        Map<String, String> params = parse(signedContent);
        Map<String, String> trailer = parse(rawQuery.substring(sigAt + 1));

        long keyId;
        try {
            keyId = Long.parseLong(trailer.getOrDefault("key_id", ""));
        } catch (NumberFormatException e) {
            throw new InvalidSsvException("bad key_id");
        }
        PublicKey key = keys.find(keyId).orElseThrow(() -> new InvalidSsvException("unknown key_id " + keyId));
        byte[] signature;
        try {
            signature = Base64.getUrlDecoder().decode(trailer.getOrDefault("signature", ""));
        } catch (IllegalArgumentException e) {
            throw new InvalidSsvException("bad signature encoding");
        }
        if (!signatureValid(key, signedContent, signature)) {
            throw new InvalidSsvException("signature does not verify");
        }

        UUID userId;
        try {
            userId = UUID.fromString(params.getOrDefault("user_id", ""));
        } catch (IllegalArgumentException e) {
            throw new InvalidSsvException("user_id is not a user id");
        }
        String transactionId = params.getOrDefault("transaction_id", "");
        if (transactionId.isBlank() || transactionId.length() > 255) {
            throw new InvalidSsvException("missing transaction_id");
        }
        if (!expectedRewardItem.isEmpty() && !expectedRewardItem.equals(params.get("reward_item"))) {
            throw new InvalidSsvException("unexpected reward_item " + params.get("reward_item"));
        }
        return new VerifiedReward(userId, transactionId);
    }

    private static boolean signatureValid(PublicKey key, String content, byte[] signature) {
        try {
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(key);
            verifier.update(content.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(signature);
        } catch (Exception e) {
            return false; // malformed DER and the like
        }
    }

    /** First value wins for a repeated name. */
    private static Map<String, String> parse(String query) throws InvalidSsvException {
        Map<String, String> params = new HashMap<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String name = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            try {
                params.putIfAbsent(URLDecoder.decode(name, StandardCharsets.UTF_8),
                        URLDecoder.decode(value, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                throw new InvalidSsvException("malformed query");
            }
        }
        return params;
    }
}

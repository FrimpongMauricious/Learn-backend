package com.learn.backend.quota;

import java.security.PublicKey;
import java.util.Optional;

/** Google's public keys for AdMob server-side verification, by key_id. */
public interface AdMobKeySource {

    Optional<PublicKey> find(long keyId);
}

package com.learn.backend.quota;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/** Google publishes the verifier keys as PEM; this is the same format. */
class AdMobKeysTest {

    @Test
    void parsesAPemPublicKey() throws Exception {
        KeyPair key = QuotaTestSupport.newEcKey();
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(key.getPublic().getEncoded());
        String pem = "-----BEGIN PUBLIC KEY-----\n" + base64 + "\n-----END PUBLIC KEY-----";
        assertThat(GoogleAdMobKeySource.parsePem(pem)).isEqualTo(key.getPublic());
    }
}

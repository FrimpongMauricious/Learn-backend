package com.learn.backend.quota;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The verifier on raw query strings. (Through MockMvc a repeated parameter name is regrouped in the query string,
 * which real servlet containers don't do, so the appended-parameter case is tested here.)
 */
class AdMobSsvVerifierTest {

    private final AdMobSsvVerifier verifier = new AdMobSsvVerifier(
            id -> id == QuotaTestSupport.TEST_KEY_ID ? Optional.of(QuotaTestSupport.TEST_KEY.getPublic())
                    : Optional.empty(),
            "generation");

    @Test
    void aValidCallbackVerifies() throws Exception {
        UUID user = UUID.randomUUID();
        String q = QuotaTestSupport.signedSsvQuery(QuotaTestSupport.ssvParams(user, "txn-1"),
                QuotaTestSupport.TEST_KEY, QuotaTestSupport.TEST_KEY_ID);
        assertThat(verifier.verify(q)).isEqualTo(new AdMobSsvVerifier.VerifiedReward(user, "txn-1"));
    }

    @Test
    void parametersAppendedAfterTheSignatureAreIgnored() throws Exception {
        UUID user = UUID.randomUUID();
        String q = QuotaTestSupport.signedSsvQuery(QuotaTestSupport.ssvParams(user, "txn-1"),
                QuotaTestSupport.TEST_KEY, QuotaTestSupport.TEST_KEY_ID)
                + "&user_id=" + UUID.randomUUID() + "&transaction_id=other";
        assertThat(verifier.verify(q)).isEqualTo(new AdMobSsvVerifier.VerifiedReward(user, "txn-1"));
    }

    @Test
    void anyChangeToTheSignedPartFails() throws Exception {
        String q = QuotaTestSupport.signedSsvQuery(QuotaTestSupport.ssvParams(UUID.randomUUID(), "txn-1"),
                QuotaTestSupport.TEST_KEY, QuotaTestSupport.TEST_KEY_ID);
        assertThatThrownBy(() -> verifier.verify(q.replace("txn-1", "txn-2")))
                .isInstanceOf(AdMobSsvVerifier.InvalidSsvException.class)
                .hasMessageContaining("signature");
    }

    @Test
    void withNoRewardItemConfiguredAnyItemIsAccepted() throws Exception {
        AdMobSsvVerifier lenient = new AdMobSsvVerifier(id -> Optional.of(QuotaTestSupport.TEST_KEY.getPublic()), "");
        var params = QuotaTestSupport.ssvParams(UUID.randomUUID(), "txn-1");
        params.put("reward_item", "coins");
        lenient.verify(QuotaTestSupport.signedSsvQuery(params, QuotaTestSupport.TEST_KEY, 1));
    }
}

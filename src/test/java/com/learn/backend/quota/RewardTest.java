package com.learn.backend.quota;

import com.learn.backend.entity.RewardGrant;
import com.learn.backend.entity.User;
import com.learn.backend.enums.RewardSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/rewards/claim (enabled in these tests) and the AdMob SSV callback. */
class RewardTest extends QuotaTestSupport {

    private org.springframework.test.web.servlet.ResultActions ssv(String query) throws Exception {
        return mvc.perform(get("/api/rewards/admob-ssv?" + query));
    }

    // ---- client claim

    @Test
    void claimsAddBonusUpToTheDailyCap() throws Exception {
        User u = freeUser();
        for (int i = 1; i <= 3; i++) {
            mvc.perform(as(u, post("/api/rewards/claim")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.bonus").value(i))
                    .andExpect(jsonPath("$.remaining").value(3 + i))
                    .andExpect(jsonPath("$.rewardedRemainingToday").value(3 - i));
        }
        mvc.perform(as(u, post("/api/rewards/claim")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REWARD_LIMIT"))
                .andExpect(jsonPath("$.quota.bonus").value(3));
        assertThat(grants.count()).isEqualTo(3);
        assertThat(grants.findAll()).allMatch(g -> g.getSource() == RewardSource.CLIENT);
    }

    @Test
    void aRewardUnlocksAnotherGeneration() throws Exception {
        User u = freeUser();
        for (int i = 0; i < 3; i++) {
            issueUpload(u);
        }
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(403);
        mvc.perform(as(u, post("/api/rewards/claim"))).andExpect(jsonPath("$.remaining").value(1));
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(201);
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void theRewardCapResetsTheNextDay() throws Exception {
        User u = freeUser();
        for (int i = 0; i < 3; i++) {
            addGrant(u);
        }
        mvc.perform(as(u, post("/api/rewards/claim"))).andExpect(status().isForbidden());
        clock.set(java.time.Instant.parse("2027-01-03T00:00:00Z"));
        mvc.perform(as(u, post("/api/rewards/claim"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.bonus").value(1));
    }

    // ---- AdMob SSV

    @Test
    void aValidSignedCallbackGrantsOnceEvenIfRetried() throws Exception {
        User u = freeUser();
        String query = signedSsvQuery(ssvParams(u.getId(), "txn-1"), TEST_KEY, TEST_KEY_ID);
        ssv(query).andExpect(status().isOk());
        ssv(query).andExpect(status().isOk()); // Google retries: still one grant

        List<RewardGrant> all = grants.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getSource()).isEqualTo(RewardSource.SSV);
        assertThat(all.get(0).getAdTransactionId()).isEqualTo("txn-1");
        assertThat(all.get(0).getUserId()).isEqualTo(u.getId());
        assertThat(quota(u).get("bonus").asLong()).isEqualTo(1);
    }

    @Test
    void aTamperedCallbackIsRejected() throws Exception {
        User u = freeUser();
        User attacker = freeUser();
        String query = signedSsvQuery(ssvParams(u.getId(), "txn-2"), TEST_KEY, TEST_KEY_ID);
        ssv(query.replace(u.getId().toString(), attacker.getId().toString())).andExpect(status().isBadRequest());
        ssv(query.replace("reward_amount=1", "reward_amount=9")).andExpect(status().isBadRequest());
        assertThat(grants.count()).isZero();
    }

    @Test
    void aSignatureFromAnotherKeyIsRejected() throws Exception {
        User u = freeUser();
        ssv(signedSsvQuery(ssvParams(u.getId(), "txn-4"), newEcKey(), TEST_KEY_ID)).andExpect(status().isBadRequest());
        ssv(signedSsvQuery(ssvParams(u.getId(), "txn-5"), TEST_KEY, 999L)).andExpect(status().isBadRequest());
        assertThat(grants.count()).isZero();
    }

    @Test
    void malformedCallbacksAreRejected() throws Exception {
        User u = freeUser();
        String unsigned = "ad_network=1&reward_item=generation&transaction_id=t&user_id=" + u.getId();
        ssv(unsigned).andExpect(status().isBadRequest());
        ssv(unsigned + "&signature=not-base64!!&key_id=" + TEST_KEY_ID).andExpect(status().isBadRequest());
        ssv(unsigned + "&signature=AAAA&key_id=abc").andExpect(status().isBadRequest());
        mvc.perform(get("/api/rewards/admob-ssv")).andExpect(status().isBadRequest());
        assertThat(grants.count()).isZero();
    }

    @Test
    void signedButWrongFieldsAreRejected() throws Exception {
        User u = freeUser();
        Map<String, String> wrongItem = ssvParams(u.getId(), "txn-6");
        wrongItem.put("reward_item", "coins");
        ssv(signedSsvQuery(wrongItem, TEST_KEY, TEST_KEY_ID)).andExpect(status().isBadRequest());

        Map<String, String> noTxn = ssvParams(u.getId(), "");
        ssv(signedSsvQuery(noTxn, TEST_KEY, TEST_KEY_ID)).andExpect(status().isBadRequest());

        Map<String, String> notAUser = ssvParams(u.getId(), "txn-7");
        notAUser.put("user_id", "someone");
        ssv(signedSsvQuery(notAUser, TEST_KEY, TEST_KEY_ID)).andExpect(status().isBadRequest());

        ssv(signedSsvQuery(ssvParams(UUID.randomUUID(), "txn-8"), TEST_KEY, TEST_KEY_ID))
                .andExpect(status().isBadRequest()); // well-formed id, but no such user
        assertThat(grants.count()).isZero();
    }

    @Test
    void ssvRespectsTheCapAndPremium() throws Exception {
        User u = freeUser();
        for (int i = 0; i < 3; i++) {
            addGrant(u);
        }
        ssv(signedSsvQuery(ssvParams(u.getId(), "txn-9"), TEST_KEY, TEST_KEY_ID)).andExpect(status().isOk());
        assertThat(grants.count()).isEqualTo(3);

        User premium = user(false, true);
        ssv(signedSsvQuery(ssvParams(premium.getId(), "txn-10"), TEST_KEY, TEST_KEY_ID)).andExpect(status().isOk());
        assertThat(grants.count()).isEqualTo(3);
    }
}

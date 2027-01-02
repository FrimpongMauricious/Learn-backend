package com.learn.backend.quota;

import com.fasterxml.jackson.databind.JsonNode;
import com.learn.backend.config.PremiumGrants;
import com.learn.backend.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Effective premium (store OR granted): unlimited, recorded, reported by /api/users/me; the grant migration. */
class PremiumQuotaTest extends QuotaTestSupport {

    @Autowired
    PremiumGrants premiumGrants;
    @Autowired
    TransactionTemplate tx;

    @Test
    void grantedPremiumIsUnlimitedAndStillRecorded() throws Exception {
        User u = user(false, true);
        for (int i = 0; i < 6; i++) {
            issueUpload(u);
        }
        JsonNode q = quota(u);
        assertThat(q.get("premium").asBoolean()).isTrue();
        assertThat(q.get("remaining").isNull()).isTrue();
        assertThat(q.has("remaining")).isTrue(); // present as null, not omitted
        assertThat(q.get("used").asLong()).isEqualTo(6);
        assertThat(q.get("rewardedRemainingToday").asLong()).isZero();
        assertThat(tickets.count()).isEqualTo(6);
    }

    @Test
    void storePremiumIsUnlimited() throws Exception {
        User u = user(true, false);
        for (int i = 0; i < 4; i++) {
            issueUpload(u);
        }
        assertThat(quota(u).get("premium").asBoolean()).isTrue();
    }

    @Test
    void meReportsEffectivePremiumAndItsSource() throws Exception {
        mvc.perform(as(freeUser(), get("/api/users/me")))
                .andExpect(jsonPath("$.isPremium").value(false))
                .andExpect(jsonPath("$.premiumSource").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.premiumSource").hasJsonPath());
        mvc.perform(as(user(false, true), get("/api/users/me")))
                .andExpect(jsonPath("$.isPremium").value(true))
                .andExpect(jsonPath("$.premiumSource").value("granted"));
        mvc.perform(as(user(true, false), get("/api/users/me")))
                .andExpect(jsonPath("$.isPremium").value(true))
                .andExpect(jsonPath("$.premiumSource").value("store"));
        mvc.perform(as(user(true, true), get("/api/users/me")))
                .andExpect(jsonPath("$.premiumSource").value("store"));
    }

    @Test
    void premiumUsersCantClaimRewards() throws Exception {
        mvc.perform(as(user(false, true), post("/api/rewards/claim")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_NEEDED"));
        assertThat(grants.count()).isZero();
    }

    @Test
    void theMigrationGrantsTheOwnersAccountAndIsSafeToRepeat() throws Exception {
        User owner = users.save(User.builder().email(PremiumGrants.OWNER_EMAIL).username("owner")
                .passwordHash("x").build());
        User other = freeUser();
        assertThat(owner.isPremiumGranted()).isFalse();

        premiumGrants.run(new DefaultApplicationArguments());
        premiumGrants.run(new DefaultApplicationArguments()); // a second startup: no change, no error

        User after = users.findById(owner.getId()).orElseThrow();
        assertThat(after.isPremiumGranted()).isTrue();
        assertThat(after.isPremium()).isFalse(); // store premium untouched
        assertThat(users.findById(other.getId()).orElseThrow().isPremiumGranted()).isFalse();
        mvc.perform(as(after, get("/api/users/me")))
                .andExpect(jsonPath("$.isPremium").value(true))
                .andExpect(jsonPath("$.premiumSource").value("granted"));
        assertThat(quota(after).get("premium").asBoolean()).isTrue();
    }

    @Test
    void theMigrationMatchesEmailsCaseInsensitivelyAndTakesExtraEmails() {
        User owner = users.save(User.builder().email("MauriciousFrimpong@Gmail.com").username("owner2")
                .passwordHash("x").build());
        User tester = users.save(User.builder().email("tester@example.com").username("tester")
                .passwordHash("x").build());
        new PremiumGrants(users, tx, " Tester@Example.com , ,").run(new DefaultApplicationArguments());
        assertThat(users.findById(owner.getId()).orElseThrow().isPremiumGranted()).isTrue();
        assertThat(users.findById(tester.getId()).orElseThrow().isPremiumGranted()).isTrue();
    }

    @Test
    void theMigrationWithNoMatchingAccountDoesNothing() {
        User u = freeUser();
        premiumGrants.run(new DefaultApplicationArguments());
        assertThat(users.findById(u.getId()).orElseThrow().isPremiumGranted()).isFalse();
    }
}

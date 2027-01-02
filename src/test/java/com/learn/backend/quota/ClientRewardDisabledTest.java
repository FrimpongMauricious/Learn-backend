package com.learn.backend.quota;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The production default: ALLOW_CLIENT_REWARD=false. */
@TestPropertySource(properties = "rewards.allow-client=false")
class ClientRewardDisabledTest extends QuotaTestSupport {

    @Test
    void clientClaimsAreRefusedByDefault() throws Exception {
        mvc.perform(as(freeUser(), post("/api/rewards/claim")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CLIENT_REWARD_DISABLED"));
        assertThat(grants.count()).isZero();
    }
}

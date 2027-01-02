package com.learn.backend.quota;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.RewardGrant;
import com.learn.backend.entity.User;
import com.learn.backend.enums.Level;
import com.learn.backend.enums.RewardSource;
import com.learn.backend.repository.DeckRepository;
import com.learn.backend.repository.GenerationTicketRepository;
import com.learn.backend.repository.RewardGrantRepository;
import com.learn.backend.repository.UserRepository;
import com.learn.backend.security.JwtService;
import com.learn.backend.security.TestClock;
import com.learn.backend.security.TestTokens;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The whole app over an in-memory H2 database (real transactions and row locks, the real security chain), with a
 * clock the test controls and a test AdMob signing key. Subclasses share one Spring context.
 */
@SpringBootTest(properties = {
        TestTokens.SECRET_PROPERTY,
        "spring.datasource.url=jdbc:h2:mem:quota;DB_CLOSE_DELAY=-1;NON_KEYWORDS=DAY,VALUE;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        // Keep the developer's .env (real database, Firebase) out of the tests.
        "firebase.credentials-json=", "firebase.credentials-path=", "firebase.database-url=",
        "battles.fake-rtdb=false",
        "quota.free-daily-generations=3", "quota.max-rewarded-per-day=3", "quota.ticket-ttl-minutes=30",
        "rewards.allow-client=true",
        "admob.ssv.reward-item=generation",
        "premium.granted-emails="
})
@AutoConfigureMockMvc
@Import(QuotaTestSupport.Config.class)
abstract class QuotaTestSupport {

    /** 10:00 on 2 January 2027, Africa/Accra (= UTC). */
    static final Instant NOON_ISH = Instant.parse("2027-01-02T10:00:00Z");
    static final long TEST_KEY_ID = 1234L;
    static final KeyPair TEST_KEY = newEcKey();

    @TestConfiguration
    static class Config {
        @Bean
        TestClock quotaTestClock() {
            return new TestClock(NOON_ISH);
        }

        @Bean
        @Primary
        Clock primaryTestClock(TestClock quotaTestClock) {
            return quotaTestClock;
        }

        @Bean
        @Primary
        AdMobKeySource testAdMobKeys() {
            return keyId -> keyId == TEST_KEY_ID ? Optional.of(TEST_KEY.getPublic()) : Optional.empty();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    JwtService jwt;
    @Autowired
    TestClock clock;
    @Autowired
    UserRepository users;
    @Autowired
    DeckRepository decks;
    @Autowired
    GenerationTicketRepository tickets;
    @Autowired
    RewardGrantRepository grants;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void resetDatabaseAndClock() {
        clock.set(NOON_ISH);
        for (String table : new String[]{"generation_tickets", "reward_grants", "questions", "quiz_attempts",
                "battle_participants", "battles", "decks", "refresh_tokens", "users"}) {
            jdbc.update("delete from " + table);
        }
    }

    // ---- data

    User freeUser() {
        return user(false, false);
    }

    User user(boolean storePremium, boolean granted) {
        String name = "u" + UUID.randomUUID().toString().substring(0, 12);
        return users.save(User.builder().email(name + "@example.com").username(name).passwordHash("x")
                .isPremium(storePremium).premiumGranted(granted).build());
    }

    Deck deckOf(User owner) {
        return decks.save(Deck.builder().owner(owner).title("CPU Scheduling").subject("OS").level(Level.TERTIARY)
                .parsedContent("{}").build());
    }

    void addGrant(User user) {
        grants.save(RewardGrant.builder().userId(user.getId()).day(QuotaDay.of(clock.instant()))
                .source(RewardSource.CLIENT).createdAt(clock.instant()).build());
    }

    // ---- HTTP

    /** Signs the access token at the current (test) clock time, so it is valid even after the clock moves. */
    MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION,
                "Bearer " + jwt.createAccessToken(user.getId(), user.getUsername()));
    }

    MvcResult issue(User user, String kind, UUID deckId) throws Exception {
        String body = deckId == null ? "{\"kind\":\"" + kind + "\"}"
                : "{\"kind\":\"" + kind + "\",\"deckId\":\"" + deckId + "\"}";
        return mvc.perform(as(user, post("/api/generations/tickets"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    /** Issues an UPLOAD ticket and returns its id; fails unless 201. */
    UUID issueUpload(User user) throws Exception {
        MvcResult r = issue(user, "UPLOAD", null);
        if (r.getResponse().getStatus() != 201) {
            throw new AssertionError("expected 201, got " + r.getResponse().getStatus() + ": "
                    + r.getResponse().getContentAsString());
        }
        return UUID.fromString(body(r).get("ticketId").asText());
    }

    JsonNode quota(User user) throws Exception {
        return body(mvc.perform(as(user, get("/api/quota"))).andReturn());
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // ---- AdMob SSV

    /** A query string as AdMob sends it, signed with {@code key}, with {@code signature} and {@code key_id} last. */
    static String signedSsvQuery(Map<String, String> params, KeyPair key, long keyId) throws Exception {
        StringBuilder q = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (!q.isEmpty()) {
                q.append('&');
            }
            q.append(e.getKey()).append('=').append(java.net.URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(key.getPrivate());
        signer.update(q.toString().getBytes(StandardCharsets.UTF_8));
        String sig = Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        return q + "&signature=" + sig + "&key_id=" + keyId;
    }

    static Map<String, String> ssvParams(UUID userId, String transactionId) {
        Map<String, String> p = new java.util.LinkedHashMap<>();
        p.put("ad_network", "5450213213286189855");
        p.put("ad_unit", "1234567890");
        p.put("custom_data", "");
        p.put("reward_amount", "1");
        p.put("reward_item", "generation");
        p.put("timestamp", "1798884000000");
        p.put("transaction_id", transactionId);
        p.put("user_id", userId.toString());
        return p;
    }

    static KeyPair newEcKey() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

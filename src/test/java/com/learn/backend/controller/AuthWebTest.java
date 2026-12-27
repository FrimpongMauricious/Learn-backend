package com.learn.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.backend.entity.RefreshToken;
import com.learn.backend.entity.User;
import com.learn.backend.repository.RefreshTokenRepository;
import com.learn.backend.repository.UserRepository;
import com.learn.backend.security.JwtService;
import com.learn.backend.security.TestClock;
import com.learn.backend.security.TestTokens;
import com.learn.backend.security.WebSecurityTestConfig;
import com.learn.backend.service.AuthService;
import com.learn.backend.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Auth over HTTP with the real security chain, AuthService and UserService. The two repositories are
 * in-memory fakes (Mockito answers over maps); no database.
 */
@WebMvcTest(controllers = {AuthController.class, UserController.class, HealthController.class})
@Import({WebSecurityTestConfig.class, AuthService.class, UserService.class})
@TestPropertySource(properties = TestTokens.SECRET_PROPERTY)
class AuthWebTest {

    private static final AtomicInteger IP = new AtomicInteger(1);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JwtService jwt;
    @Autowired
    private TestClock clock;

    @MockBean
    private UserRepository userRepository;
    @MockBean
    private RefreshTokenRepository refreshTokenRepository;

    private final Map<UUID, User> users = new ConcurrentHashMap<>();
    private final Map<String, RefreshToken> tokens = new ConcurrentHashMap<>();
    /** Each test gets its own client IP so the login/register rate limit doesn't carry over between tests. */
    private String ip;

    @BeforeEach
    void fakeRepositories() {
        clock.set(Instant.now());
        ip = "10.0.0." + IP.getAndIncrement();
        when(userRepository.existsByEmail(anyString()))
                .thenAnswer(inv -> users.values().stream().anyMatch(u -> u.getEmail().equals(inv.getArgument(0))));
        when(userRepository.existsByUsername(anyString()))
                .thenAnswer(inv -> users.values().stream().anyMatch(u -> u.getUsername().equals(inv.getArgument(0))));
        when(userRepository.findByEmail(anyString()))
                .thenAnswer(inv -> users.values().stream().filter(u -> u.getEmail().equals(inv.getArgument(0))).findFirst());
        when(userRepository.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(users.get(inv.getArgument(0))));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                u.setId(UUID.randomUUID());
                u.setCreatedAt(clock.instant());
            }
            users.put(u.getId(), u);
            return u;
        });
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(UUID.randomUUID());
            }
            tokens.put(t.getTokenHash(), t);
            return t;
        });
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(tokens.get(inv.getArgument(0))));
        when(refreshTokenRepository.revokeAllForUser(any(UUID.class), any(Instant.class))).thenAnswer(inv -> {
            int n = 0;
            for (RefreshToken t : tokens.values()) {
                if (t.getUser().getId().equals(inv.getArgument(0)) && t.getRevokedAt() == null) {
                    t.setRevokedAt(inv.getArgument(1));
                    n++;
                }
            }
            return n;
        });
    }

    // ---- register / login

    @Test
    void registerReturnsTokensAndTheUserAndTheAccessTokenWorks() throws Exception {
        JsonNode body = register("alice@example.com", "alice");
        assertThat(body.get("refreshToken").asText()).hasSizeGreaterThanOrEqualTo(43);
        assertThat(body.at("/user/email").asText()).isEqualTo("alice@example.com");
        assertThat(body.at("/user/passwordHash").isMissingNode()).isTrue();

        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + body.get("accessToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.id").value(body.at("/user/id").asText()));
        // Only the hash is stored.
        assertThat(tokens).hasSize(1).doesNotContainKey(body.get("refreshToken").asText());
    }

    @Test
    void registeringATakenEmailIs409() throws Exception {
        register("dup@example.com", "dup1");
        mvc.perform(auth("/api/auth/register",
                        Map.of("email", "dup@example.com", "username", "dup2", "password", "password123")))
                .andExpect(status().isConflict());
    }

    @Test
    void loginReturnsTokensAndBadEmailOrPasswordGiveTheIdentical401() throws Exception {
        register("bob@example.com", "bob");

        MvcResult ok = mvc.perform(auth("/api/auth/login", Map.of("email", "bob@example.com", "password", "password123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.refreshToken").isString())
                .andExpect(jsonPath("$.user.username").value("bob"))
                .andReturn();
        assertThat(ok.getResponse().getContentAsString()).doesNotContain("password");

        String wrongPassword = mvc.perform(auth("/api/auth/login", Map.of("email", "bob@example.com", "password", "nope-nope")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid credentials"))
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = mvc.perform(auth("/api/auth/login", Map.of("email", "nobody@example.com", "password", "nope-nope")))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertThat(withoutTimestamp(unknownEmail)).isEqualTo(withoutTimestamp(wrongPassword));
    }

    @Test
    void loginStillWorksWithAStaleAuthorizationHeader() throws Exception {
        register("carol@example.com", "carol");
        mvc.perform(auth("/api/auth/login", Map.of("email", "carol@example.com", "password", "password123"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer expired.or.garbage"))
                .andExpect(status().isOk());
    }

    // ---- refresh: rotation and reuse detection

    @Test
    void refreshRotatesTheTokenAndTheOldOneStopsWorking() throws Exception {
        String first = register("dave@example.com", "dave").get("refreshToken").asText();

        JsonNode rotated = refresh(first, 200);
        String second = rotated.get("refreshToken").asText();
        assertThat(second).isNotEqualTo(first);
        assertThat(jwt.parseAccessToken(rotated.get("accessToken").asText()).username()).isEqualTo("dave");

        RefreshToken old = tokens.values().stream().filter(t -> t.getRevokedAt() != null).findFirst().orElseThrow();
        assertThat(old.getReplacedBy()).isNotNull();

        JsonNode third = refresh(second, 200);
        assertThat(third.get("refreshToken").asText()).isNotEqualTo(second);
    }

    @Test
    void reusingARevokedRefreshTokenRevokesAllOfTheUsersTokens() throws Exception {
        String original = register("erin@example.com", "erin").get("refreshToken").asText();
        String otherDevice = login("erin@example.com").get("refreshToken").asText();
        String rotated = refresh(original, 200).get("refreshToken").asText();

        JsonNode reuse = refresh(original, 401);
        assertThat(reuse.get("message").asText()).contains("revoked");

        // Everything is revoked now, including the legitimate rotated token and the other device's.
        refresh(rotated, 401);
        refresh(otherDevice, 401);
        assertThat(tokens.values()).allMatch(t -> t.getRevokedAt() != null);
    }

    @Test
    void unknownOrExpiredRefreshTokensAre401() throws Exception {
        refresh("not-a-real-token", 401);

        String token = register("frank@example.com", "frank").get("refreshToken").asText();
        clock.advance(Duration.ofDays(30).plusSeconds(1));
        assertThat(refresh(token, 401).get("message").asText()).contains("expired");
    }

    // ---- logout

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        JsonNode session = register("gina@example.com", "gina");
        String refreshToken = session.get("refreshToken").asText();

        mvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session.get("accessToken").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().isNoContent());
        refresh(refreshToken, 401);
    }

    @Test
    void logoutCannotRevokeSomeoneElsesToken() throws Exception {
        String victims = register("hank@example.com", "hank").get("refreshToken").asText();
        String attackerAccess = register("ivy@example.com", "ivy").get("accessToken").asText();

        mvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + attackerAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", victims))))
                .andExpect(status().isNoContent());
        refresh(victims, 200); // still valid
    }

    @Test
    void logoutNeedsAnAccessToken() throws Exception {
        mvc.perform(post("/api/auth/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ---- access token checks

    @Test
    void missingTokenIs401AsJson() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    @Test
    void expiredAccessTokenIs401() throws Exception {
        String access = register("jack@example.com", "jack").get("accessToken").asText();
        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + access))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Access token expired"));
    }

    @Test
    void tamperedOrForeignTokenIs401() throws Exception {
        JwtService otherKey = new JwtService("a-completely-different-secret-0123456789abcdef", clock);
        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + otherKey.createAccessToken(UUID.randomUUID(), "mallory")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid access token"));
    }

    @Test
    void healthIsPublic() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void malformedJsonIs400WithoutParserDetails() throws Exception {
        String clientIp = ip;
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{bad")
                        .with(r -> { r.setRemoteAddr(clientIp); return r; }))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed or missing request body"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    // ---- rate limit

    @Test
    void eleventhLoginAttemptFromOneIpIn15MinutesIs429() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(auth("/api/auth/login", Map.of("email", "x@example.com", "password", "wrong-pass")))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(auth("/api/auth/login", Map.of("email", "x@example.com", "password", "wrong-pass")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Too many attempts")));

        // Another IP is unaffected; after the window the first IP may try again.
        mvc.perform(auth("/api/auth/login", Map.of("email", "x@example.com", "password", "wrong-pass"))
                        .with(r -> { r.setRemoteAddr("10.9.9.9"); return r; }))
                .andExpect(status().isUnauthorized());
        clock.advance(Duration.ofMinutes(15));
        mvc.perform(auth("/api/auth/login", Map.of("email", "x@example.com", "password", "wrong-pass")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registerIsRateLimitedToo() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(auth("/api/auth/register", Map.of("email", "bad")))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(auth("/api/auth/register", Map.of("email", "bad")))
                .andExpect(status().isTooManyRequests());
    }

    // ---- helpers

    private MockHttpServletRequestBuilder auth(String path, Map<String, String> body) throws Exception {
        String clientIp = ip;
        return post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> { r.setRemoteAddr(clientIp); return r; });
    }

    private JsonNode register(String email, String username) throws Exception {
        String body = mvc.perform(auth("/api/auth/register",
                        Map.of("email", email, "username", username, "password", "password123")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private JsonNode login(String email) throws Exception {
        String body = mvc.perform(auth("/api/auth/login", Map.of("email", email, "password", "password123")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private JsonNode refresh(String refreshToken, int expectedStatus) throws Exception {
        String body = mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("refreshToken", refreshToken))))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static String withoutTimestamp(String body) {
        return body.replaceAll("\"timestamp\":\"[^\"]*\"", "");
    }
}

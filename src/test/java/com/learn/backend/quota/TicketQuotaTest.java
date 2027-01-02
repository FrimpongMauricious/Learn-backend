package com.learn.backend.quota;

import com.fasterxml.jackson.databind.JsonNode;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.GenerationTicket;
import com.learn.backend.entity.User;
import com.learn.backend.enums.TicketKind;
import com.learn.backend.enums.TicketStatus;
import com.learn.backend.security.TestTokens;
import com.learn.backend.service.GenerationTicketService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/quota, issuing, releasing and expiring tickets, the day boundary and the last-slot race. */
class TicketQuotaTest extends QuotaTestSupport {

    @Autowired
    GenerationTicketService ticketService;

    @Test
    void freshFreeUserHasTheDailyLimit() throws Exception {
        User u = freeUser();
        mvc.perform(as(u, get("/api/quota")))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"premium":false,"dailyLimit":3,"used":0,"bonus":0,"remaining":3,
                         "rewardedRemainingToday":3,"resetsAt":"2027-01-03T00:00:00Z"}""", true));
    }

    @Test
    void exactJsonForAFreeUserWithOneUsedAndOneBonus() throws Exception {
        User u = freeUser();
        issueUpload(u);
        addGrant(u);
        String body = mvc.perform(as(u, get("/api/quota"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        System.out.println("GET /api/quota (free, 1 used, 1 bonus) -> " + body);
        assertThat(body).isEqualTo("{\"premium\":false,\"dailyLimit\":3,\"used\":1,\"bonus\":1,\"remaining\":3,"
                + "\"rewardedRemainingToday\":2,\"resetsAt\":\"2027-01-03T00:00:00Z\"}");
    }

    @Test
    void quotaNeedsAToken() throws Exception {
        mvc.perform(get("/api/quota")).andExpect(status().isUnauthorized());
    }

    @Test
    void issuedTicketIsASignedJwtForTheParser() throws Exception {
        User u = freeUser();
        MvcResult r = issue(u, "UPLOAD", null);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        JsonNode b = body(r);
        Instant expiresAt = Instant.parse(b.get("expiresAt").asText());
        assertThat(expiresAt).isEqualTo(NOON_ISH.plus(Duration.ofMinutes(30)));
        assertThat(b.at("/quota/used").asLong()).isEqualTo(1);
        assertThat(b.at("/quota/remaining").asLong()).isEqualTo(2);

        Claims c = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(TestTokens.SECRET.getBytes(StandardCharsets.UTF_8)))
                .requireAudience("learn-parser")
                .clock(() -> Date.from(NOON_ISH))
                .build().parseSignedClaims(b.get("ticket").asText()).getPayload();
        assertThat(c.getSubject()).isEqualTo(u.getId().toString());
        assertThat(c.getId()).isEqualTo(b.get("ticketId").asText());
        assertThat(c.get("kind", String.class)).isEqualTo("UPLOAD");
        assertThat(c.getExpiration().toInstant()).isEqualTo(expiresAt);

        GenerationTicket t = tickets.findById(UUID.fromString(c.getId())).orElseThrow();
        assertThat(t.getStatus()).isEqualTo(TicketStatus.ISSUED);
        assertThat(t.getUserId()).isEqualTo(u.getId());
    }

    @Test
    void aTicketIsNotAnAccessToken() throws Exception {
        User u = freeUser();
        String ticket = body(issue(u, "UPLOAD", null)).get("ticket").asText();
        mvc.perform(get("/api/quota").header(HttpHeaders.AUTHORIZATION, "Bearer " + ticket))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theFourthTicketIsRefusedWithTheQuota() throws Exception {
        User u = freeUser();
        for (int i = 0; i < 3; i++) {
            issueUpload(u);
        }
        mvc.perform(as(u, post("/api/generations/tickets")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"UPLOAD\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.quota.used").value(3))
                .andExpect(jsonPath("$.quota.remaining").value(0))
                .andExpect(jsonPath("$.quota.rewardedRemainingToday").value(3));
        assertThat(tickets.count()).isEqualTo(3);
    }

    @Test
    void kindIsRequired() throws Exception {
        mvc.perform(as(freeUser(), post("/api/generations/tickets")).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }

    /** Repeated: the outcome must not depend on how the two requests interleave. */
    @RepeatedTest(5)
    void twoParallelRequestsForTheLastSlotGetOne201AndOne403() throws Exception {
        User u = freeUser();
        issueUpload(u);
        issueUpload(u);

        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return issue(u, "UPLOAD", null).getResponse().getStatus();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 403);
        } finally {
            pool.shutdownNow();
        }
        assertThat(tickets.count()).isEqualTo(3);
        assertThat(quota(u).get("remaining").asLong()).isZero();
    }

    @Test
    void releaseGivesTheSlotBack() throws Exception {
        User u = freeUser();
        UUID first = issueUpload(u);
        issueUpload(u);
        issueUpload(u);
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(403);

        mvc.perform(as(u, post("/api/generations/tickets/{id}/release", first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value(first.toString()))
                .andExpect(jsonPath("$.status").value("RELEASED"))
                .andExpect(jsonPath("$.quota.used").value(2))
                .andExpect(jsonPath("$.quota.remaining").value(1));
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void releaseIsIdempotent() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        for (int i = 0; i < 2; i++) {
            mvc.perform(as(u, post("/api/generations/tickets/{id}/release", id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RELEASED"))
                    .andExpect(jsonPath("$.quota.remaining").value(3));
        }
    }

    @Test
    void onlyTheOwnerCanReleaseAndNotOnceConsumed() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        mvc.perform(as(freeUser(), post("/api/generations/tickets/{id}/release", id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TICKET_NOT_FOUND"));
        mvc.perform(as(u, post("/api/generations/tickets/{id}/release", UUID.randomUUID())))
                .andExpect(status().isNotFound());

        GenerationTicket t = tickets.findById(id).orElseThrow();
        t.setStatus(TicketStatus.CONSUMED);
        tickets.save(t);
        mvc.perform(as(u, post("/api/generations/tickets/{id}/release", id)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TICKET_NOT_USABLE"));
        assertThat(quota(u).get("used").asLong()).isEqualTo(1);
    }

    @Test
    void expiryGivesTheSlotBack() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        issueUpload(u);
        issueUpload(u);
        assertThat(quota(u).get("remaining").asLong()).isZero();

        clock.advance(Duration.ofMinutes(31));
        // Expired tickets stop counting at once, before the cleanup job runs...
        assertThat(quota(u).get("remaining").asLong()).isEqualTo(3);
        // ...and the job marks them EXPIRED.
        assertThat(ticketService.expireOverdue()).isEqualTo(3);
        assertThat(tickets.findById(id).orElseThrow().getStatus()).isEqualTo(TicketStatus.EXPIRED);
        assertThat(quota(u).get("remaining").asLong()).isEqualTo(3);
        // Releasing an expired ticket is a harmless no-op.
        mvc.perform(as(u, post("/api/generations/tickets/{id}/release", id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void theJobLeavesLiveAndConsumedTicketsAlone() throws Exception {
        User u = freeUser();
        UUID live = issueUpload(u);
        UUID consumed = issueUpload(u);
        GenerationTicket t = tickets.findById(consumed).orElseThrow();
        t.setStatus(TicketStatus.CONSUMED);
        tickets.save(t);
        clock.advance(Duration.ofMinutes(29));
        assertThat(ticketService.expireOverdue()).isZero();
        clock.advance(Duration.ofMinutes(2));
        assertThat(ticketService.expireOverdue()).isEqualTo(1);
        assertThat(tickets.findById(live).orElseThrow().getStatus()).isEqualTo(TicketStatus.EXPIRED);
        assertThat(tickets.findById(consumed).orElseThrow().getStatus()).isEqualTo(TicketStatus.CONSUMED);
        assertThat(quota(u).get("used").asLong()).isEqualTo(1); // the consumed one still counts
    }

    @Test
    void theDayResetsAtMidnightAccra() throws Exception {
        User u = freeUser();
        clock.set(Instant.parse("2027-01-02T23:50:00Z"));
        UUID consumed = issueUpload(u);
        GenerationTicket t = tickets.findById(consumed).orElseThrow();
        t.setStatus(TicketStatus.CONSUMED);
        tickets.save(t);
        issueUpload(u);
        issueUpload(u);
        addGrant(u);
        issueUpload(u); // the bonus slot
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(403);

        clock.set(Instant.parse("2027-01-02T23:59:59.999Z"));
        JsonNode lastMoment = quota(u);
        assertThat(lastMoment.get("used").asLong()).isEqualTo(4);
        assertThat(lastMoment.get("remaining").asLong()).isZero();
        assertThat(lastMoment.get("resetsAt").asText()).isEqualTo("2027-01-03T00:00:00Z");

        // 00:00 the next day: yesterday's tickets (even the ISSUED ones still unexpired) and bonus don't count.
        clock.set(Instant.parse("2027-01-03T00:00:00Z"));
        JsonNode newDay = quota(u);
        assertThat(newDay.get("used").asLong()).isZero();
        assertThat(newDay.get("bonus").asLong()).isZero();
        assertThat(newDay.get("remaining").asLong()).isEqualTo(3);
        assertThat(newDay.get("rewardedRemainingToday").asLong()).isEqualTo(3);
        assertThat(newDay.get("resetsAt").asText()).isEqualTo("2027-01-04T00:00:00Z");
        assertThat(issue(u, "UPLOAD", null).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void regenerateNeedsAnOwnedDeck() throws Exception {
        User owner = freeUser();
        Deck deck = deckOf(owner);
        assertThat(issue(owner, "REGENERATE", null).getResponse().getStatus()).isEqualTo(400);
        assertThat(issue(owner, "REGENERATE", UUID.randomUUID()).getResponse().getStatus()).isEqualTo(404);
        assertThat(issue(freeUser(), "REGENERATE", deck.getId()).getResponse().getStatus()).isEqualTo(403);

        MvcResult ok = issue(owner, "REGENERATE", deck.getId());
        assertThat(ok.getResponse().getStatus()).isEqualTo(201);
        GenerationTicket t = tickets.findById(UUID.fromString(body(ok).get("ticketId").asText())).orElseThrow();
        assertThat(t.getKind()).isEqualTo(TicketKind.REGENERATE);
        assertThat(t.getDeckId()).isEqualTo(deck.getId());
        assertThat(tickets.count()).isEqualTo(1); // the refused requests took no slot
    }
}

package com.learn.backend.quota;

import com.learn.backend.entity.Deck;
import com.learn.backend.entity.GenerationTicket;
import com.learn.backend.entity.User;
import com.learn.backend.enums.TicketStatus;
import com.learn.backend.repository.QuestionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/decks and PUT /api/decks/{id}/questions consume the ticket they are given. */
class ConsumeTicketTest extends QuotaTestSupport {

    private static final String QUESTIONS = """
            "questions": [{"questionText": "Which is preemptive?",
              "options": ["FCFS", "SJF", "Round robin", "Priority"],
              "correctAnswer": "Round robin", "difficulty": "EASY"}]""";

    @Autowired
    QuestionRepository questions;

    private ResultActions createDeck(User user, UUID ticketId) throws Exception {
        String ticket = ticketId == null ? "" : ",\"ticketId\":\"" + ticketId + "\"";
        return mvc.perform(as(user, post("/api/decks")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"OS\",\"subject\":\"CS\",\"level\":\"TERTIARY\"" + ticket + "}"));
    }

    private ResultActions replaceQuestions(User user, UUID deckId, UUID ticketId, String questionsJson)
            throws Exception {
        String ticket = ticketId == null ? "" : ",\"ticketId\":\"" + ticketId + "\"";
        return mvc.perform(as(user, put("/api/decks/{id}/questions", deckId)).contentType(MediaType.APPLICATION_JSON)
                .content("{" + questionsJson + ticket + "}"));
    }

    private UUID regenerateTicket(User user, Deck deck) throws Exception {
        return UUID.fromString(body(issue(user, "REGENERATE", deck.getId())).get("ticketId").asText());
    }

    private TicketStatus statusOf(UUID ticketId) {
        return tickets.findById(ticketId).orElseThrow().getStatus();
    }

    @Test
    void createDeckConsumesTheUploadTicket() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        String deckId = body(createDeck(u, id).andExpect(status().isCreated()).andReturn()).get("id").asText();

        GenerationTicket t = tickets.findById(id).orElseThrow();
        assertThat(t.getStatus()).isEqualTo(TicketStatus.CONSUMED);
        assertThat(t.getConsumedAt()).isEqualTo(NOON_ISH);
        assertThat(t.getDeckId()).hasToString(deckId);
        assertThat(quota(u).get("used").asLong()).isEqualTo(1);

        // A consumed ticket keeps counting after its expiry time.
        clock.advance(Duration.ofHours(2));
        assertThat(quota(u).get("used").asLong()).isEqualTo(1);
    }

    @Test
    void aTicketCanOnlyBeConsumedOnce() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        createDeck(u, id).andExpect(status().isCreated());
        createDeck(u, id).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TICKET_NOT_USABLE"));
        assertThat(decks.count()).isEqualTo(1); // the refused request saved nothing
    }

    @Test
    void someoneElsesTicketIsNotFound() throws Exception {
        UUID id = issueUpload(freeUser());
        createDeck(freeUser(), id).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TICKET_NOT_FOUND"));
        createDeck(freeUser(), UUID.randomUUID()).andExpect(status().isNotFound());
        assertThat(statusOf(id)).isEqualTo(TicketStatus.ISSUED);
        assertThat(decks.count()).isZero();
    }

    @Test
    void anExpiredTicketCantBeConsumed() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        clock.advance(Duration.ofMinutes(30));
        createDeck(u, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TICKET_NOT_USABLE"));
        assertThat(decks.count()).isZero();
    }

    @Test
    void aReleasedTicketCantBeConsumed() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        mvc.perform(as(u, post("/api/generations/tickets/{id}/release", id))).andExpect(status().isOk());
        createDeck(u, id).andExpect(status().isConflict());
    }

    @Test
    void aRegenerateTicketCantCreateADeck() throws Exception {
        User u = freeUser();
        UUID id = regenerateTicket(u, deckOf(u));
        createDeck(u, id).andExpect(status().isConflict());
        assertThat(statusOf(id)).isEqualTo(TicketStatus.ISSUED);
    }

    @Test
    void oldAppsWithoutATicketStillWork() throws Exception {
        User u = freeUser();
        createDeck(u, null).andExpect(status().isCreated());
        replaceQuestions(u, deckOf(u).getId(), null, QUESTIONS).andExpect(status().isOk());
    }

    @Test
    void replaceQuestionsConsumesTheRegenerateTicketForThatDeck() throws Exception {
        User u = freeUser();
        Deck deck = deckOf(u);
        UUID id = regenerateTicket(u, deck);
        replaceQuestions(u, deck.getId(), id, QUESTIONS).andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo(TicketStatus.CONSUMED);
        replaceQuestions(u, deck.getId(), id, QUESTIONS).andExpect(status().isConflict());
    }

    @Test
    void aRegenerateTicketIsOnlyForItsOwnDeck() throws Exception {
        User u = freeUser();
        Deck deck = deckOf(u);
        Deck other = deckOf(u);
        UUID id = regenerateTicket(u, deck);
        replaceQuestions(u, other.getId(), id, QUESTIONS).andExpect(status().isConflict());
        assertThat(statusOf(id)).isEqualTo(TicketStatus.ISSUED);
        assertThat(questions.countByDeckId(other.getId())).isZero();
    }

    @Test
    void anUploadTicketCantReplaceQuestions() throws Exception {
        User u = freeUser();
        UUID id = issueUpload(u);
        replaceQuestions(u, deckOf(u).getId(), id, QUESTIONS).andExpect(status().isConflict());
        assertThat(statusOf(id)).isEqualTo(TicketStatus.ISSUED);
    }

    @Test
    void invalidQuestionsLeaveTheTicketIssued() throws Exception {
        User u = freeUser();
        Deck deck = deckOf(u);
        UUID id = regenerateTicket(u, deck);
        String bad = """
                "questions": [{"questionText": "Broken", "options": ["A", "B"],
                  "correctAnswer": "C", "difficulty": "EASY"}]""";
        replaceQuestions(u, deck.getId(), id, bad).andExpect(status().isBadRequest());
        assertThat(statusOf(id)).isEqualTo(TicketStatus.ISSUED);
    }
}

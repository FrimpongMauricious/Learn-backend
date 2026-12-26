package com.learn.backend.controller;

import com.learn.backend.entity.Deck;
import com.learn.backend.entity.Question;
import com.learn.backend.entity.User;
import com.learn.backend.enums.Difficulty;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.DeckRepository;
import com.learn.backend.repository.DeckSummary;
import com.learn.backend.repository.QuestionRepository;
import com.learn.backend.repository.QuizAttemptRepository;
import com.learn.backend.service.DeckService;
import com.learn.backend.service.QuestionService;
import com.learn.backend.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Owner checks on the deck endpoints (reads, the user's deck list, bulk add and replace of questions), through HTTP (controller, the real DeckService/QuestionService,
 * GlobalExceptionHandler). Only the repositories are mocked; no database.
 */
@WebMvcTest(controllers = {QuestionController.class, DeckController.class})
@Import({QuestionService.class, DeckService.class})
class DeckOwnershipWebTest {

    private final UUID owner = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();
    private final UUID deckId = UUID.randomUUID();

    private static final String BULK_BODY = """
            {"questions": [{"questionText": "Which is preemptive?",
              "options": ["FCFS", "SJF", "Round robin", "Priority (non-preemptive)"],
              "correctAnswer": "Round robin", "difficulty": "EASY"}]}
            """;

    @Autowired
    private MockMvc mvc;

    @MockBean
    private DeckRepository deckRepository;
    @MockBean
    private QuestionRepository questionRepository;
    @MockBean
    private QuizAttemptRepository quizAttemptRepository;
    @MockBean
    private BattleRepository battleRepository;
    @MockBean
    private BattleParticipantRepository battleParticipantRepository;
    @MockBean
    private UserService userService;

    @BeforeEach
    void setUp() {
        when(deckRepository.findOwnerIdById(deckId)).thenReturn(Optional.of(owner));
        when(deckRepository.findSummaryById(deckId)).thenReturn(Optional.of(
                new DeckSummary(deckId, "CPU Scheduling", null, null, null, owner, false, Instant.now())));
        Question q = Question.builder()
                .id(UUID.randomUUID())
                .deck(Deck.builder().id(deckId).build())
                .questionText("Which is preemptive?")
                .options(List.of("FCFS", "Round robin"))
                .correctAnswer("Round robin")
                .difficulty(Difficulty.EASY)
                .build();
        when(questionRepository.findByDeckId(deckId)).thenReturn(List.of(q));
        when(questionRepository.countByDeckId(deckId)).thenReturn(1L);

        Deck deck = Deck.builder().id(deckId).owner(User.builder().id(owner).build()).title("CPU Scheduling").build();
        when(deckRepository.findById(deckId)).thenReturn(Optional.of(deck));
        when(deckRepository.findSummariesByOwnerId(owner)).thenReturn(List.of(
                new DeckSummary(deckId, "CPU Scheduling", null, null, null, owner, false, Instant.now())));
        when(questionRepository.countByDeckOwnerId(owner)).thenReturn(List.of());
        when(questionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
    }

    // ---- GET /api/decks/user/{userId}?userId=

    @Test
    void listingAnotherUsersDecksIs403() throws Exception {
        mvc.perform(get("/api/decks/user/{userId}", owner).param("userId", stranger.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verify(deckRepository, never()).findSummariesByOwnerId(any());
    }

    @Test
    void listingOwnDecksWorks() throws Exception {
        mvc.perform(get("/api/decks/user/{userId}", owner).param("userId", owner.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(deckId.toString()));
    }

    @Test
    void listingDecksWithoutUserIdIs400() throws Exception {
        mvc.perform(get("/api/decks/user/{userId}", owner))
                .andExpect(status().isBadRequest());
        verify(deckRepository, never()).findSummariesByOwnerId(any());
    }

    // ---- POST /api/decks/{deckId}/questions/bulk?userId=

    @Test
    void nonOwnerGets403OnBulkAdd() throws Exception {
        mvc.perform(post("/api/decks/{deckId}/questions/bulk", deckId).param("userId", stranger.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isForbidden());
        verify(questionRepository, never()).saveAll(anyList());
    }

    @Test
    void bulkAddWithoutUserIdIs400() throws Exception {
        mvc.perform(post("/api/decks/{deckId}/questions/bulk", deckId)
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isBadRequest());
        verify(questionRepository, never()).saveAll(anyList());
    }

    @Test
    void ownerCanBulkAdd() throws Exception {
        mvc.perform(post("/api/decks/{deckId}/questions/bulk", deckId).param("userId", owner.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].questionText").value("Which is preemptive?"));
    }

    // ---- PUT /api/decks/{deckId}/questions?userId=

    @Test
    void nonOwnerGets403OnReplace() throws Exception {
        mvc.perform(put("/api/decks/{deckId}/questions", deckId).param("userId", stranger.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isForbidden());
        verify(questionRepository, never()).deleteByDeckId(any());
        verify(questionRepository, never()).saveAll(anyList());
    }

    @Test
    void replaceWithoutUserIdIs400() throws Exception {
        mvc.perform(put("/api/decks/{deckId}/questions", deckId)
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isBadRequest());
        verify(questionRepository, never()).deleteByDeckId(any());
    }

    @Test
    void ownerCanReplace() throws Exception {
        mvc.perform(put("/api/decks/{deckId}/questions", deckId).param("userId", owner.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isOk());
        verify(questionRepository).deleteByDeckId(deckId);
    }

    // ---- GET questions / GET deck

    @Test
    void nonOwnerGets403OnDeckQuestions() throws Exception {
        mvc.perform(get("/api/decks/{deckId}/questions", deckId).param("userId", stranger.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.correctAnswer").doesNotExist());
        verify(questionRepository, never()).findByDeckId(any());
    }

    @Test
    void ownerGetsDeckQuestions() throws Exception {
        mvc.perform(get("/api/decks/{deckId}/questions", deckId).param("userId", owner.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].correctAnswer").value("Round robin"));
    }

    @Test
    void deckQuestionsWithoutUserIdIs400() throws Exception {
        mvc.perform(get("/api/decks/{deckId}/questions", deckId))
                .andExpect(status().isBadRequest());
        verify(questionRepository, never()).findByDeckId(any());
    }

    @Test
    void unknownDeckQuestionsIs404() throws Exception {
        UUID missing = UUID.randomUUID();
        when(deckRepository.findOwnerIdById(missing)).thenReturn(Optional.empty());
        mvc.perform(get("/api/decks/{deckId}/questions", missing).param("userId", owner.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonOwnerGets403OnGetDeck() throws Exception {
        mvc.perform(get("/api/decks/{id}", deckId).param("userId", stranger.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerGetsDeck() throws Exception {
        mvc.perform(get("/api/decks/{id}", deckId).param("userId", owner.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(deckId.toString()))
                .andExpect(jsonPath("$.questionCount").value(1));
    }

    @Test
    void getDeckWithoutUserIdIs400() throws Exception {
        mvc.perform(get("/api/decks/{id}", deckId))
                .andExpect(status().isBadRequest());
    }
}

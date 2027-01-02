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
import com.learn.backend.security.JwtService;
import com.learn.backend.security.TestTokens;
import com.learn.backend.security.WebSecurityTestConfig;
import com.learn.backend.service.DeckService;
import com.learn.backend.service.GenerationTicketService;
import com.learn.backend.service.QuestionService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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
 * Deck ownership through HTTP with the real security chain: the user comes from the access token. Controllers,
 * the real DeckService/QuestionService and GlobalExceptionHandler; only the repositories are mocked.
 */
@WebMvcTest(controllers = {QuestionController.class, DeckController.class})
@Import({WebSecurityTestConfig.class, QuestionService.class, DeckService.class})
@TestPropertySource(properties = TestTokens.SECRET_PROPERTY)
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
    @Autowired
    private JwtService jwt;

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
    /** Ticket consumption is covered by QuotaIntegrationTest; without a ticketId it returns null. */
    @MockBean
    private GenerationTicketService ticketService;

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

    private MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, WebSecurityTestConfig.bearer(jwt, user));
    }

    // ---- GET /api/decks/mine

    @Test
    void myDecksListsTheTokenUsersDecks() throws Exception {
        mvc.perform(as(owner, get("/api/decks/mine")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(deckId.toString()));
    }

    @Test
    void anotherUserSeesOnlyTheirOwnDecks() throws Exception {
        mvc.perform(as(stranger, get("/api/decks/mine")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        verify(deckRepository, never()).findSummariesByOwnerId(owner);
    }

    @Test
    void myDecksWithoutATokenIs401() throws Exception {
        mvc.perform(get("/api/decks/mine"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        verify(deckRepository, never()).findSummariesByOwnerId(any());
    }

    @Test
    void theOldUserPathIsGone() throws Exception {
        mvc.perform(as(owner, get("/api/decks/user/{userId}", owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("No endpoint found")));
    }

    // ---- POST /api/decks/{deckId}/questions/bulk

    @Test
    void nonOwnerGets403OnBulkAdd() throws Exception {
        mvc.perform(as(stranger, post("/api/decks/{deckId}/questions/bulk", deckId))
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isForbidden());
        verify(questionRepository, never()).saveAll(anyList());
    }

    @Test
    void bulkAddWithoutATokenIs401() throws Exception {
        mvc.perform(post("/api/decks/{deckId}/questions/bulk", deckId)
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isUnauthorized());
        verify(questionRepository, never()).saveAll(anyList());
    }

    @Test
    void ownerCanBulkAdd() throws Exception {
        mvc.perform(as(owner, post("/api/decks/{deckId}/questions/bulk", deckId))
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].questionText").value("Which is preemptive?"));
    }

    // ---- PUT /api/decks/{deckId}/questions

    @Test
    void nonOwnerGets403OnReplace() throws Exception {
        mvc.perform(as(stranger, put("/api/decks/{deckId}/questions", deckId))
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isForbidden());
        verify(questionRepository, never()).deleteByDeckId(any());
        verify(questionRepository, never()).saveAll(anyList());
    }

    @Test
    void ownerCanReplace() throws Exception {
        mvc.perform(as(owner, put("/api/decks/{deckId}/questions", deckId))
                        .contentType(MediaType.APPLICATION_JSON).content(BULK_BODY))
                .andExpect(status().isOk());
        verify(questionRepository).deleteByDeckId(deckId);
    }

    // ---- GET /api/decks/{deckId}/questions

    @Test
    void nonOwnerGets403OnDeckQuestions() throws Exception {
        mvc.perform(as(stranger, get("/api/decks/{deckId}/questions", deckId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.correctAnswer").doesNotExist());
        verify(questionRepository, never()).findByDeckId(any());
    }

    @Test
    void ownerGetsDeckQuestions() throws Exception {
        mvc.perform(as(owner, get("/api/decks/{deckId}/questions", deckId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].correctAnswer").value("Round robin"));
    }

    @Test
    void deckQuestionsWithoutATokenIs401() throws Exception {
        mvc.perform(get("/api/decks/{deckId}/questions", deckId))
                .andExpect(status().isUnauthorized());
        verify(questionRepository, never()).findByDeckId(any());
    }

    @Test
    void unknownDeckQuestionsIs404() throws Exception {
        UUID missing = UUID.randomUUID();
        when(deckRepository.findOwnerIdById(missing)).thenReturn(Optional.empty());
        mvc.perform(as(owner, get("/api/decks/{deckId}/questions", missing)))
                .andExpect(status().isNotFound());
    }

    // ---- GET /api/decks/{id}

    @Test
    void nonOwnerGets403OnGetDeck() throws Exception {
        mvc.perform(as(stranger, get("/api/decks/{id}", deckId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerGetsDeck() throws Exception {
        mvc.perform(as(owner, get("/api/decks/{id}", deckId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(deckId.toString()))
                .andExpect(jsonPath("$.questionCount").value(1));
    }

    @Test
    void userIdQueryParamIsIgnored() throws Exception {
        // Claiming to be the owner via the old query param does nothing: the token decides.
        mvc.perform(as(stranger, get("/api/decks/{id}", deckId)).param("userId", owner.toString()))
                .andExpect(status().isForbidden());
    }
}

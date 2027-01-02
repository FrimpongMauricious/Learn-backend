package com.learn.backend.controller;

import com.learn.backend.entity.Deck;
import com.learn.backend.entity.Question;
import com.learn.backend.entity.User;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.DeckRepository;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Question validation through HTTP: bulk add and replace reject a bad batch with 400 and save nothing. */
@WebMvcTest(controllers = {QuestionController.class, DeckController.class})
@Import({WebSecurityTestConfig.class, QuestionService.class, DeckService.class})
@TestPropertySource(properties = TestTokens.SECRET_PROPERTY)
class QuestionValidationWebTest {

    private final UUID owner = UUID.randomUUID();
    private final UUID deckId = UUID.randomUUID();

    /** Question 0 is fine; question 1's answer isn't an option. */
    private static final String MIXED_BATCH = """
            {"questions": [
              {"questionText": "Which is preemptive?", "options": ["FCFS", "Round robin"],
               "correctAnswer": "Round robin", "difficulty": "EASY"},
              {"questionText": "Which never starves?", "options": ["SJF", "Priority"],
               "correctAnswer": "FCFS", "difficulty": "MEDIUM"}]}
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
        Deck deck = Deck.builder().id(deckId).owner(User.builder().id(owner).build()).title("CPU Scheduling").build();
        when(deckRepository.findById(deckId)).thenReturn(Optional.of(deck));
        when(questionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.header(HttpHeaders.AUTHORIZATION, WebSecurityTestConfig.bearer(jwt, owner))
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void bulkWithOneBadQuestionIs400NamingItsIndexAndSavesNothing() throws Exception {
        mvc.perform(json(post("/api/decks/{id}/questions/bulk", deckId), MIXED_BATCH))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.details[0]")
                        .value("questions[1]: correctAnswer must be exactly one of the options"))
                .andExpect(jsonPath("$.details.length()").value(1));
        verify(questionRepository, never()).saveAll(any());
    }

    @Test
    void replaceWithABadQuestionIs400AndKeepsTheOldQuestions() throws Exception {
        mvc.perform(json(put("/api/decks/{id}/questions", deckId), MIXED_BATCH))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verify(questionRepository, never()).deleteByDeckId(any());
        verify(questionRepository, never()).saveAll(any());
    }

    @Test
    void repeatedOptionsAre400() throws Exception {
        String body = """
                {"questions": [{"questionText": "Q", "options": ["A", "B", "A "],
                  "correctAnswer": "A", "difficulty": "EASY"}]}
                """;
        mvc.perform(json(post("/api/decks/{id}/questions/bulk", deckId), body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0]").value("questions[0]: options must not repeat (repeated: A)"));
    }

    @Test
    void tooFewOrTooManyOptionsAre400WithTheIndex() throws Exception {
        String body = """
                {"questions": [
                  {"questionText": "Q", "options": ["A", "B"], "correctAnswer": "A", "difficulty": "EASY"},
                  {"questionText": "Q", "options": ["A"], "correctAnswer": "A", "difficulty": "EASY"},
                  {"questionText": "Q", "options": ["A", "B", "C", "D", "E", "F", "G"],
                   "correctAnswer": "A", "difficulty": "EASY"}]}
                """;
        mvc.perform(json(post("/api/decks/{id}/questions/bulk", deckId), body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[?(@ =~ /questions\\[1\\]\\.options.*/)]").exists())
                .andExpect(jsonPath("$.details[?(@ =~ /questions\\[2\\]\\.options.*/)]").exists());
        verify(questionRepository, never()).saveAll(any());
    }

    @Test
    void aValidBatchIsSavedTrimmed() throws Exception {
        String body = """
                {"questions": [{"questionText": "Which is preemptive?",
                  "options": [" FCFS ", "Round robin  ", "SJF"], "correctAnswer": "  Round robin",
                  "difficulty": "EASY"}]}
                """;
        mvc.perform(json(post("/api/decks/{id}/questions/bulk", deckId), body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].options[0]").value("FCFS"))
                .andExpect(jsonPath("$[0].correctAnswer").value("Round robin"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Question>> saved = ArgumentCaptor.forClass(List.class);
        verify(questionRepository).saveAll(saved.capture());
        assertThat(saved.getValue().get(0).getOptions()).containsExactly("FCFS", "Round robin", "SJF");
        assertThat(saved.getValue().get(0).getCorrectAnswer()).isEqualTo("Round robin");
    }
}

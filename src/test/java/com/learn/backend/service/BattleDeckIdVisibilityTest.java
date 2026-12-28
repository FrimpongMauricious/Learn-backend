package com.learn.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.learn.backend.battle.BattleEngine;
import com.learn.backend.battle.BattleFeature;
import com.learn.backend.battle.JoinCodeGenerator;
import com.learn.backend.battle.QuestionPicker;
import com.learn.backend.battle.rtdb.InMemoryRtdbWriter;
import com.learn.backend.dto.response.BattleInfoResponse;
import com.learn.backend.entity.Battle;
import com.learn.backend.entity.BattleParticipant;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.User;
import com.learn.backend.enums.BattleStatus;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.QuestionRepository;
import com.learn.backend.repository.QuizAttemptRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * deckId must reach the host only: with it, any player could list the deck's questions (answers included)
 * mid-battle. Checks the JSON each battle response serialises to. Repositories are mocked; no database, no Firebase.
 */
class BattleDeckIdVisibilityTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);

    private final BattleRepository battleRepository = mock(BattleRepository.class);
    private final BattleParticipantRepository participantRepository = mock(BattleParticipantRepository.class);
    private final QuestionRepository questionRepository = mock(QuestionRepository.class);
    private final UserService userService = mock(UserService.class);
    private final BattleEngine engine = mock(BattleEngine.class);

    private final User host = User.builder().id(UUID.randomUUID()).username("alice").build();
    private final User guest = User.builder().id(UUID.randomUUID()).username("bob").build();
    private final Deck deck = Deck.builder().id(UUID.randomUUID()).owner(host).title("CPU Scheduling").build();
    private final Battle battle = Battle.builder()
            .id(UUID.randomUUID())
            .deck(deck)
            .host(host)
            .status(BattleStatus.WAITING)
            .joinCode("ABCDE")
            .questionCount(5)
            .secondsPerQuestion(15)
            .build();
    private final List<BattleParticipant> participants = new ArrayList<>();

    private BattleService service;

    @BeforeEach
    void setUp() {
        BattleResultsService resultsService = new BattleResultsService(battleRepository, participantRepository,
                mock(QuizAttemptRepository.class), json, clock);
        service = new BattleService(battleRepository, participantRepository, questionRepository,
                mock(DeckService.class), userService, resultsService, engine, new InMemoryRtdbWriter(),
                new BattleFeature(true, null), new JoinCodeGenerator(), new QuestionPicker(), json, clock,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));

        participants.add(participant(host, 0));
        when(userService.getEntityById(guest.getId())).thenReturn(guest);
        when(battleRepository.findFirstByJoinCodeAndStatusInOrderByCreatedAtDesc(eq("ABCDE"), anyList()))
                .thenReturn(Optional.of(battle));
        when(battleRepository.findByIdForUpdate(battle.getId())).thenReturn(Optional.of(battle));
        when(battleRepository.findById(battle.getId())).thenReturn(Optional.of(battle));
        when(participantRepository.findByBattleId(battle.getId())).thenAnswer(inv -> List.copyOf(participants));
        when(participantRepository.findWithUserByBattleId(battle.getId())).thenAnswer(inv -> List.copyOf(participants));
        when(participantRepository.save(any(BattleParticipant.class))).thenAnswer(inv -> {
            BattleParticipant p = inv.getArgument(0);
            participants.add(p);
            return p;
        });
        when(participantRepository.existsByBattleIdAndUserId(eq(battle.getId()), any()))
                .thenAnswer(inv -> participants.stream()
                        .anyMatch(p -> p.getUser().getId().equals(inv.getArgument(1))));
        when(questionRepository.countByDeckId(deck.getId())).thenReturn(8L);
        when(engine.snapshot(battle.getId())).thenReturn(Optional.empty());
    }

    @Test
    void joinedNonHostGetsNoDeckIdInJoinResponse() throws Exception {
        BattleInfoResponse joined = service.join(guest.getId(), "abcde");

        JsonNode body = json.valueToTree(joined);
        assertThat(body.has("deckId")).isFalse();
        assertThat(body.get("deckTitle").asText()).isEqualTo("CPU Scheduling");
        assertThat(json.writeValueAsString(joined)).doesNotContain(deck.getId().toString());
    }

    @Test
    void joinedNonHostGetsNoDeckIdInSnapshot() throws Exception {
        service.join(guest.getId(), "ABCDE");

        JsonNode body = json.valueToTree(service.state(battle.getId(), guest.getId()));
        assertThat(body.has("deckId")).isFalse();
        assertThat(body.at("/meta/deckTitle").asText()).isEqualTo("CPU Scheduling");
        assertThat(body.at("/meta/deckQuestionCount").asLong()).isEqualTo(8);
        assertThat(json.writeValueAsString(body)).doesNotContain(deck.getId().toString());
    }

    @Test
    void joinedNonHostGetsNoDeckIdInResults() throws Exception {
        service.join(guest.getId(), "ABCDE");
        battle.setStatus(BattleStatus.COMPLETED);

        JsonNode body = json.valueToTree(service.results(battle.getId(), guest.getId()));
        assertThat(body.has("deckId")).isFalse();
        assertThat(body.get("deckTitle").asText()).isEqualTo("CPU Scheduling");
        assertThat(json.writeValueAsString(body)).doesNotContain(deck.getId().toString());
    }

    @Test
    void hostStillGetsDeckIdEverywhere() {
        service.join(guest.getId(), "ABCDE");

        assertThat(service.join(host.getId(), "ABCDE").getDeckId()).isEqualTo(deck.getId()); // rejoin
        assertThat(service.state(battle.getId(), host.getId())).containsEntry("deckId", deck.getId().toString());
        battle.setStatus(BattleStatus.COMPLETED);
        assertThat(service.results(battle.getId(), host.getId()).getDeckId()).isEqualTo(deck.getId());
    }

    private BattleParticipant participant(User user, int seat) {
        return BattleParticipant.builder().battle(battle).user(user).seat(seat).finalScore(0).rank(0)
                .correctCount(0).bestStreak(0).joinedAt(clock.instant()).build();
    }
}

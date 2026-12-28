package com.learn.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.learn.backend.battle.BattleEngine;
import com.learn.backend.battle.BattleFeature;
import com.learn.backend.battle.JoinCodeGenerator;
import com.learn.backend.battle.QuestionPicker;
import com.learn.backend.battle.rtdb.InMemoryRtdbWriter;
import com.learn.backend.dto.request.BattleCreateRequest;
import com.learn.backend.dto.response.BattleInfoResponse;
import com.learn.backend.entity.Battle;
import com.learn.backend.entity.BattleParticipant;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.Question;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phones start their RTDB listeners as soon as create/join returns, and the security rules only allow reading a
 * battle once /battles/{id}/players/{uid} exists. So create and join must use the awaited (confirmed) write, with
 * the player entry in the same multi-path update as meta, and must still succeed if that write fails.
 */
class BattleMembershipWriteTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);

    private final BattleRepository battleRepository = mock(BattleRepository.class);
    private final BattleParticipantRepository participantRepository = mock(BattleParticipantRepository.class);
    private final QuestionRepository questionRepository = mock(QuestionRepository.class);
    private final DeckService deckService = mock(DeckService.class);
    private final UserService userService = mock(UserService.class);
    private final InMemoryRtdbWriter rtdb = new InMemoryRtdbWriter();

    private final User host = User.builder().id(UUID.randomUUID()).username("alice").build();
    private final User guest = User.builder().id(UUID.randomUUID()).username("bob").build();
    private final Deck deck = Deck.builder().id(UUID.randomUUID()).owner(host).title("CPU Scheduling").build();
    private final List<BattleParticipant> participants = new ArrayList<>();
    private Battle saved;

    private BattleService service;

    @BeforeEach
    void setUp() {
        BattleResultsService resultsService = new BattleResultsService(battleRepository, participantRepository,
                mock(QuizAttemptRepository.class), json, clock);
        service = new BattleService(battleRepository, participantRepository, questionRepository, deckService,
                userService, resultsService, mock(BattleEngine.class), rtdb, new BattleFeature(true, null),
                new JoinCodeGenerator(), new QuestionPicker(), json, clock,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));

        List<Question> pool = IntStream.range(0, 5).mapToObj(i -> Question.builder().id(UUID.randomUUID())
                .deck(deck).questionText("Q" + i).options(List.of("a", "b", "c", "d")).correctAnswer("a")
                .build()).toList();
        when(userService.getEntityById(host.getId())).thenReturn(host);
        when(userService.getEntityById(guest.getId())).thenReturn(guest);
        when(deckService.getOwnedEntity(deck.getId(), host.getId())).thenReturn(deck);
        when(questionRepository.findByDeckId(deck.getId())).thenReturn(pool);
        when(questionRepository.countByDeckId(deck.getId())).thenReturn(5L);
        when(battleRepository.save(any(Battle.class))).thenAnswer(inv -> {
            saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            when(battleRepository.findFirstByJoinCodeAndStatusInOrderByCreatedAtDesc(eq(saved.getJoinCode()),
                    anyList())).thenReturn(Optional.of(saved));
            when(battleRepository.findByIdForUpdate(saved.getId())).thenReturn(Optional.of(saved));
            return saved;
        });
        when(participantRepository.findByBattleId(any())).thenAnswer(inv -> List.copyOf(participants));
        when(participantRepository.save(any(BattleParticipant.class))).thenAnswer(inv -> {
            BattleParticipant p = inv.getArgument(0);
            participants.add(p);
            return p;
        });
    }

    @Test
    void createWritesPlayerAndMetaInOneAwaitedUpdateBeforeReturning() {
        BattleInfoResponse created = service.create(host.getId(), createRequest());

        String battle = "battles/" + created.getBattleId();
        assertThat(rtdb.writeLog()).containsExactly("awaited update " + battle + " [players/" + host.getId() + ", meta]");
        assertThat(rtdb.get(battle + "/players/" + host.getId())).isNotNull();
        assertThat(rtdb.get(battle + "/meta/status")).isEqualTo("waiting");
        assertThat(rtdb.get(battle + "/players/" + host.getId() + "/connected")).isEqualTo(true);
    }

    @Test
    void joinAwaitsItsPlayerEntryBeforeReturning() {
        BattleInfoResponse created = service.create(host.getId(), createRequest());

        service.join(guest.getId(), created.getJoinCode().toLowerCase());

        String battle = "battles/" + created.getBattleId();
        assertThat(rtdb.writeLog()).last().isEqualTo("awaited update " + battle + " [players/" + guest.getId() + "]");
        @SuppressWarnings("unchecked")
        Map<String, Object> node = (Map<String, Object>) rtdb.get(battle + "/players/" + guest.getId());
        assertThat(node).containsEntry("name", "bob").containsEntry("connected", true);
        assertThat(rtdb.get(battle + "/players/" + host.getId())).isNotNull(); // host untouched
    }

    @Test
    void aFailedMembershipWriteDoesNotFailTheRequest() {
        rtdb.failAwaitedWrites(true);

        BattleInfoResponse created = service.create(host.getId(), createRequest());
        BattleInfoResponse joined = service.join(guest.getId(), created.getJoinCode());

        assertThat(created.getStatus()).isEqualTo(BattleStatus.WAITING);
        assertThat(joined.getPlayerCount()).isEqualTo(2);
        assertThat(rtdb.get("battles/" + created.getBattleId())).isNull();
    }

    @Test
    void rejoiningTheLobbyRewritesALostEntry() {
        rtdb.failAwaitedWrites(true);
        BattleInfoResponse created = service.create(host.getId(), createRequest()); // write lost
        rtdb.failAwaitedWrites(false);

        service.join(host.getId(), created.getJoinCode()); // e.g. the app retries after permission_denied

        String battle = "battles/" + created.getBattleId();
        assertThat(rtdb.get(battle + "/players/" + host.getId())).isNotNull();
        assertThat(rtdb.get(battle + "/meta/code")).isEqualTo(created.getJoinCode());
    }

    @Test
    void rejoiningARunningGameWritesNothing() {
        BattleInfoResponse created = service.create(host.getId(), createRequest());
        service.join(guest.getId(), created.getJoinCode());
        saved.setStatus(BattleStatus.ACTIVE);
        int writes = rtdb.writeLog().size();

        service.join(guest.getId(), created.getJoinCode());

        assertThat(rtdb.writeLog()).hasSize(writes); // the engine owns player nodes (scores) once running
    }

    private BattleCreateRequest createRequest() {
        return BattleCreateRequest.builder().deckId(deck.getId()).questionCount(3).secondsPerQuestion(15).build();
    }
}

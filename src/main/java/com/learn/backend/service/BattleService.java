package com.learn.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.backend.battle.AnswerRecord;
import com.learn.backend.battle.BattleEngine;
import com.learn.backend.battle.BattleFeature;
import com.learn.backend.battle.BattlePayloads;
import com.learn.backend.battle.BattleRules;
import com.learn.backend.battle.JoinCodeGenerator;
import com.learn.backend.battle.LiveGame;
import com.learn.backend.battle.LivePlayer;
import com.learn.backend.battle.LiveQuestion;
import com.learn.backend.battle.QuestionPicker;
import com.learn.backend.battle.rtdb.RtdbWriter;
import com.learn.backend.dto.request.BattleAnswerRequest;
import com.learn.backend.dto.request.BattleCreateRequest;
import com.learn.backend.dto.request.BattleSettingsRequest;
import com.learn.backend.dto.response.AnswerAcceptedResponse;
import com.learn.backend.dto.response.BattleInfoResponse;
import com.learn.backend.dto.response.BattleResultsResponse;
import com.learn.backend.entity.Battle;
import com.learn.backend.entity.BattleParticipant;
import com.learn.backend.entity.Deck;
import com.learn.backend.entity.Question;
import com.learn.backend.entity.User;
import com.learn.backend.enums.BattleStatus;
import com.learn.backend.exception.ConflictException;
import com.learn.backend.exception.ForbiddenException;
import com.learn.backend.exception.ResourceNotFoundException;
import com.learn.backend.repository.BattleParticipantRepository;
import com.learn.backend.repository.BattleRepository;
import com.learn.backend.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Battle lobby and lifecycle (Postgres + RTDB). The running game itself is {@link BattleEngine}.
 *
 * Every method takes the acting user's id: the authenticated user (from the access token).
 *
 * RTDB writes for lobby changes are made after the transaction commits, so phones never see a change that was
 * rolled back.
 *
 * Membership writes (create, join, rejoin) are awaited before the response returns: the phone starts its RTDB
 * listeners as soon as it gets the response, and database.rules.json only lets a user read a battle once
 * /battles/{id}/players/{uid} exists. They run after the transaction has fully completed (via
 * {@link TransactionTemplate}), so no pooled DB connection is held while waiting on Firebase.
 */
@Service
@RequiredArgsConstructor
public class BattleService {

    static final List<BattleStatus> OPEN_STATUSES = List.of(BattleStatus.WAITING, BattleStatus.ACTIVE);
    static final Duration MEMBERSHIP_WRITE_TIMEOUT = Duration.ofSeconds(5);

    private static final Logger log = LoggerFactory.getLogger(BattleService.class);

    private final BattleRepository battleRepository;
    private final BattleParticipantRepository participantRepository;
    private final QuestionRepository questionRepository;
    private final DeckService deckService;
    private final UserService userService;
    private final BattleResultsService resultsService;
    private final BattleEngine engine;
    private final RtdbWriter rtdb;
    private final BattleFeature feature;
    private final JoinCodeGenerator joinCodeGenerator;
    private final QuestionPicker questionPicker;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate tx;

    /** A lobby response plus the RTDB membership write it depends on (null: nothing to write). */
    private record LobbyChange(BattleInfoResponse info, Map<String, Object> membershipWrite) {
    }

    public BattleInfoResponse create(UUID userId, BattleCreateRequest request) {
        feature.requireEnabled();
        return publishMembership(tx.execute(status -> createInTx(userId, request)), userId);
    }

    private LobbyChange createInTx(UUID userId, BattleCreateRequest request) {
        User host = userService.getEntityById(userId);
        Deck deck = deckService.getOwnedEntity(request.getDeckId(), userId);

        int questionCount = request.getQuestionCount() == null
                ? BattleRules.DEFAULT_QUESTIONS : request.getQuestionCount();
        int seconds = request.getSecondsPerQuestion() == null
                ? BattleRules.DEFAULT_SECONDS : request.getSecondsPerQuestion();
        BattleRules.validateRanges(questionCount, seconds);

        List<Question> pool = questionRepository.findByDeckId(deck.getId());
        requireEnoughQuestions(pool.size());
        List<Question> picked = questionPicker.pick(pool, questionCount);

        String code = joinCodeGenerator.generate(c -> battleRepository.existsByJoinCodeAndStatusIn(c, OPEN_STATUSES));
        Battle battle = battleRepository.save(Battle.builder()
                .deck(deck)
                .host(host)
                .status(BattleStatus.WAITING)
                .joinCode(code)
                .questionCount(picked.size())
                .secondsPerQuestion(seconds)
                .questionIdsJson(idsJson(picked))
                .build());
        BattleParticipant hostSeat = participantRepository.save(newParticipant(battle, host, 0));

        // One multi-path update: a client can never see meta without its own player entry.
        Map<String, Object> write = new LinkedHashMap<>();
        write.put("players/" + userId, lobbyPlayer(hostSeat));
        write.put("meta", waitingMeta(battle, pool.size()));
        return new LobbyChange(info(battle, 1, userId), write);
    }

    @Transactional
    public BattleInfoResponse updateSettings(UUID battleId, UUID userId, BattleSettingsRequest request) {
        feature.requireEnabled();
        Battle battle = lockBattle(battleId);
        requireHost(battle, userId, "Only the host can change the battle settings");
        if (battle.getStatus() != BattleStatus.WAITING) {
            throw new ConflictException("Settings can only be changed before the battle starts");
        }
        List<Question> pool = questionRepository.findByDeckId(battle.getDeck().getId());
        BattleRules.validateSettings(request.getQuestionCount(), request.getSecondsPerQuestion(), pool.size());

        List<Question> picked = questionPicker.pick(pool, request.getQuestionCount());
        battle.setQuestionCount(picked.size());
        battle.setSecondsPerQuestion(request.getSecondsPerQuestion());
        battle.setQuestionIdsJson(idsJson(picked));

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("questionCount", picked.size());
        meta.put("secondsPerQuestion", request.getSecondsPerQuestion());
        meta.put("deckQuestionCount", pool.size());
        afterCommit(() -> rtdb.update(BattlePayloads.battlePath(battleId) + "/meta", meta));

        return info(battle, participantRepository.findByBattleId(battleId).size(), userId);
    }

    public BattleInfoResponse join(UUID userId, String rawCode) {
        feature.requireEnabled();
        return publishMembership(tx.execute(status -> joinInTx(userId, rawCode)), userId);
    }

    private LobbyChange joinInTx(UUID userId, String rawCode) {
        User user = userService.getEntityById(userId);
        String code = JoinCodeGenerator.normalize(rawCode);
        UUID battleId = battleRepository.findFirstByJoinCodeAndStatusInOrderByCreatedAtDesc(code, OPEN_STATUSES)
                .map(Battle::getId)
                .orElseThrow(() -> new ResourceNotFoundException("No battle with that code"));
        Battle battle = lockBattle(battleId);
        if (!OPEN_STATUSES.contains(battle.getStatus())) {
            throw new ResourceNotFoundException("No battle with that code");
        }

        List<BattleParticipant> participants = participantRepository.findByBattleId(battleId);
        boolean alreadyIn = participants.stream().anyMatch(p -> p.getUser().getId().equals(userId));
        if (alreadyIn) {
            // Rejoining, e.g. after an app restart. In the lobby, rewrite our entry and meta (both derived from the
            // database) so a membership write that was lost earlier heals. A running game owns the player nodes
            // (scores), so leave them alone.
            Map<String, Object> write = null;
            if (battle.getStatus() == BattleStatus.WAITING) {
                BattleParticipant me = participants.stream().filter(p -> p.getUser().getId().equals(userId))
                        .findFirst().orElseThrow();
                write = new LinkedHashMap<>();
                write.put("players/" + userId, lobbyPlayer(me));
                write.put("meta", waitingMeta(battle, questionRepository.countByDeckId(battle.getDeck().getId())));
            }
            return new LobbyChange(info(battle, participants.size(), userId), write);
        }
        if (battle.getStatus() == BattleStatus.ACTIVE) {
            throw new ConflictException("This battle has already started");
        }
        if (participants.size() >= BattleRules.MAX_PLAYERS) {
            throw new ConflictException("This battle is full");
        }

        Set<Integer> taken = participants.stream().map(BattleParticipant::getSeat)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        int seat = 0;
        while (taken.contains(seat)) {
            seat++;
        }
        BattleParticipant participant = participantRepository.save(newParticipant(battle, user, seat));
        // meta already exists (written at create, before the join code was ever shown); only our entry is new.
        Map<String, Object> write = Map.of("players/" + userId, lobbyPlayer(participant));
        return new LobbyChange(info(battle, participants.size() + 1, userId), write);
    }

    /**
     * Runs after the transaction has committed and released its connection. Waits (at most
     * {@link #MEMBERSHIP_WRITE_TIMEOUT}) for RTDB to confirm, so the phone's listeners aren't denied. On failure or
     * timeout the request still succeeds: the battle exists in Postgres, and rejoining rewrites the entry.
     */
    private BattleInfoResponse publishMembership(LobbyChange change, UUID userId) {
        if (change.membershipWrite() != null) {
            UUID battleId = change.info().getBattleId();
            if (!rtdb.updateAndWait(BattlePayloads.battlePath(battleId), change.membershipWrite(),
                    MEMBERSHIP_WRITE_TIMEOUT)) {
                log.warn("Battle {}: RTDB membership write for user {} was not confirmed; returning anyway. The "
                        + "phone may get permission_denied until it lands (rejoining rewrites it).", battleId, userId);
            }
        }
        return change.info();
    }

    @Transactional
    public void leave(UUID battleId, UUID userId) {
        feature.requireEnabled();
        Battle battle = lockBattle(battleId);
        BattleParticipant participant = participantRepository.findByBattleIdAndUserId(battleId, userId)
                .orElseThrow(() -> new ForbiddenException("You are not a participant in this battle"));

        switch (battle.getStatus()) {
            case WAITING -> {
                participantRepository.delete(participant);
                boolean host = battle.getHost().getId().equals(userId);
                if (host) {
                    battle.setStatus(BattleStatus.CANCELLED);
                    battle.setEndedAt(clock.instant());
                }
                afterCommit(() -> {
                    Map<String, Object> update = new LinkedHashMap<>();
                    update.put("players/" + userId, null);
                    if (host) {
                        update.put("meta/status", "cancelled");
                    }
                    rtdb.update(BattlePayloads.battlePath(battleId), update);
                    if (host) {
                        engine.scheduleRtdbCleanup(battleId, BattleRules.RTDB_CLEANUP_DELAY_MS);
                    }
                });
            }
            case ACTIVE -> {
                if (participant.getLeftAt() == null) {
                    participant.setLeftAt(clock.instant());
                }
                afterCommit(() -> engine.playerLeft(battleId, userId));
            }
            default -> throw new ConflictException("This battle is already over");
        }
    }

    @Transactional
    public BattleInfoResponse start(UUID battleId, UUID userId) {
        feature.requireEnabled();
        Battle battle = lockBattle(battleId);
        requireHost(battle, userId, "Only the host can start the battle");
        if (battle.getStatus() == BattleStatus.ACTIVE) {
            throw new ConflictException("This battle has already started");
        }
        if (battle.getStatus() != BattleStatus.WAITING) {
            throw new ConflictException("This battle is already over");
        }
        List<BattleParticipant> participants = participantRepository.findWithUserByBattleId(battleId);
        if (participants.size() < BattleRules.MIN_PLAYERS) {
            throw new ConflictException("At least " + BattleRules.MIN_PLAYERS + " players are needed to start");
        }

        List<Question> questions = loadChosenQuestions(battle);
        Instant now = clock.instant();
        battle.setStatus(BattleStatus.ACTIVE);
        battle.setStartedAt(now);

        Deck deck = battle.getDeck();
        List<LiveQuestion> liveQuestions = questions.stream()
                .map(q -> new LiveQuestion(q.getId(), q.getQuestionText(), List.copyOf(q.getOptions()),
                        q.getDifficulty() == null ? null : q.getDifficulty().name(), q.getCorrectAnswer()))
                .toList();
        List<LivePlayer> players = participants.stream()
                .map(p -> new LivePlayer(p.getUser().getId(), p.getUser().getUsername(), seatOf(p),
                        p.getUser().getId().equals(battle.getHost().getId())))
                .toList();
        LiveGame game = new LiveGame(battle.getId(), deck.getId(), battle.getJoinCode(), battle.getHost().getId(),
                deck.getTitle(), questionRepository.countByDeckId(deck.getId()), battle.getSecondsPerQuestion(),
                liveQuestions, players);
        afterCommit(() -> engine.begin(game));

        return info(battle, participants.size(), userId);
    }

    public AnswerAcceptedResponse answer(UUID battleId, UUID userId, BattleAnswerRequest request) {
        feature.requireEnabled();
        AnswerRecord answer = engine.submitAnswer(battleId, userId, request.getQuestionIndex(), request.getOption())
                .orElseThrow(() -> notRunningReason(battleId, userId));
        return AnswerAcceptedResponse.builder()
                .accepted(true)
                .questionIndex(request.getQuestionIndex())
                .answerMs(answer.answerMs())
                .build();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> state(UUID battleId, UUID userId) {
        feature.requireEnabled();
        Battle battle = getBattle(battleId);
        requireParticipant(battleId, userId);
        Map<String, Object> state = engine.snapshot(battleId).orElseGet(() -> storedState(battle));
        if (isHost(battle, userId)) {
            state.put("deckId", battle.getDeck().getId().toString()); // host only, like the other responses
        }
        return state;
    }

    @Transactional(readOnly = true)
    public BattleResultsResponse results(UUID battleId, UUID userId) {
        feature.requireEnabled();
        Battle battle = getBattle(battleId);
        requireParticipant(battleId, userId);
        return resultsService.results(battle, userId);
    }

    // ---- helpers ------------------------------------------------------------------------------------------

    private RuntimeException notRunningReason(UUID battleId, UUID userId) {
        Battle battle = getBattle(battleId);
        requireParticipant(battleId, userId);
        return switch (battle.getStatus()) {
            case WAITING -> new ConflictException("This battle hasn't started yet");
            case COMPLETED -> new ConflictException("This battle has finished");
            case CANCELLED -> new ConflictException("This battle was cancelled");
            case ACTIVE -> new ConflictException("This battle is not running on this server");
        };
    }

    private Map<String, Object> storedState(Battle battle) {
        List<BattleParticipant> participants = participantRepository.findWithUserByBattleId(battle.getId());
        String status = switch (battle.getStatus()) {
            case WAITING -> "waiting";
            case COMPLETED -> "finished";
            case CANCELLED, ACTIVE -> "cancelled"; // ACTIVE without a live game only happens after a restart
        };
        Map<String, Object> players = new LinkedHashMap<>();
        for (BattleParticipant p : participants) {
            LivePlayer lp = new LivePlayer(p.getUser().getId(), p.getUser().getUsername(), seatOf(p),
                    p.getUser().getId().equals(battle.getHost().getId()))
                    .withStoredTotals(p.getFinalScore(), nz(p.getCorrectCount()), nz(p.getBestStreak()),
                            p.getRank() == 0 ? 1 : p.getRank(), p.getLeftAt() != null);
            players.put(p.getUser().getId().toString(), BattlePayloads.player(lp));
        }
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("battleId", battle.getId().toString());
        state.put("serverTime", clock.millis());
        state.put("meta", BattlePayloads.meta(battle.getJoinCode(), battle.getHost().getId(),
                battle.getDeck().getTitle(), questionRepository.countByDeckId(battle.getDeck().getId()),
                nz(battle.getQuestionCount()), nz(battle.getSecondsPerQuestion()), status, null, null, null));
        state.put("players", players);
        return state;
    }

    /** The chosen questions in order. If the deck's questions were replaced since, re-pick from the current deck. */
    private List<Question> loadChosenQuestions(Battle battle) {
        List<UUID> ids = parseIds(battle.getQuestionIdsJson());
        Map<UUID, Question> byId = questionRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Question::getId, Function.identity()));
        if (!ids.isEmpty() && byId.keySet().containsAll(ids)) {
            return ids.stream().map(byId::get).toList();
        }
        List<Question> pool = questionRepository.findByDeckId(battle.getDeck().getId());
        requireEnoughQuestions(pool.size());
        List<Question> picked = questionPicker.pick(pool, nz(battle.getQuestionCount()));
        battle.setQuestionCount(picked.size());
        battle.setQuestionIdsJson(idsJson(picked));
        return picked;
    }

    private Map<String, Object> waitingMeta(Battle battle, long deckQuestionCount) {
        return BattlePayloads.meta(battle.getJoinCode(), battle.getHost().getId(), battle.getDeck().getTitle(),
                deckQuestionCount, battle.getQuestionCount(), battle.getSecondsPerQuestion(), "waiting",
                null, null, null);
    }

    private Map<String, Object> lobbyPlayer(BattleParticipant p) {
        LivePlayer lp = new LivePlayer(p.getUser().getId(), p.getUser().getUsername(), seatOf(p),
                p.getUser().getId().equals(p.getBattle().getHost().getId()));
        Map<String, Object> node = BattlePayloads.player(lp);
        // They just called the API, so they're online; from here on the client owns this field (onDisconnect).
        node.put("connected", true);
        return node;
    }

    private BattleParticipant newParticipant(Battle battle, User user, int seat) {
        return BattleParticipant.builder()
                .battle(battle)
                .user(user)
                .seat(seat)
                .finalScore(0)
                .rank(0)
                .correctCount(0)
                .bestStreak(0)
                .joinedAt(clock.instant())
                .build();
    }

    private Battle lockBattle(UUID battleId) {
        return battleRepository.findByIdForUpdate(battleId)
                .orElseThrow(() -> new ResourceNotFoundException("Battle not found: " + battleId));
    }

    private Battle getBattle(UUID battleId) {
        return battleRepository.findById(battleId)
                .orElseThrow(() -> new ResourceNotFoundException("Battle not found: " + battleId));
    }

    private static boolean isHost(Battle battle, UUID userId) {
        return battle.getHost().getId().equals(userId);
    }

    private static void requireHost(Battle battle, UUID userId, String message) {
        if (!isHost(battle, userId)) {
            throw new ForbiddenException(message);
        }
    }

    private void requireParticipant(UUID battleId, UUID userId) {
        if (!participantRepository.existsByBattleIdAndUserId(battleId, userId)) {
            throw new ForbiddenException("You are not a participant in this battle");
        }
    }

    private static void requireEnoughQuestions(int available) {
        if (available < BattleRules.MIN_QUESTIONS) {
            throw new ConflictException("A battle needs a deck with at least " + BattleRules.MIN_QUESTIONS
                    + " questions (this deck has " + available + ")");
        }
    }

    /** deckId only for the host: with it a player could list the deck's questions and answers mid-battle. */
    private BattleInfoResponse info(Battle battle, int playerCount, UUID viewerId) {
        return BattleInfoResponse.builder()
                .battleId(battle.getId())
                .joinCode(battle.getJoinCode())
                .status(battle.getStatus())
                .hostId(battle.getHost().getId())
                .deckId(isHost(battle, viewerId) ? battle.getDeck().getId() : null)
                .deckTitle(battle.getDeck().getTitle())
                .questionCount(nz(battle.getQuestionCount()))
                .secondsPerQuestion(nz(battle.getSecondsPerQuestion()))
                .playerCount(playerCount)
                .build();
    }

    private String idsJson(List<Question> questions) {
        try {
            return objectMapper.writeValueAsString(questions.stream().map(Question::getId).toList());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<UUID> parseIds(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<UUID> ids = objectMapper.readValue(json, new TypeReference<>() {
            });
            return new HashSet<>(ids).size() == ids.size() ? ids : List.of();
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static int seatOf(BattleParticipant p) {
        return p.getSeat() == null ? 0 : p.getSeat();
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}

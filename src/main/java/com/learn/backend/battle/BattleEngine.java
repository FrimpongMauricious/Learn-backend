package com.learn.backend.battle;

import com.learn.backend.battle.rtdb.RtdbWriter;
import com.learn.backend.exception.ConflictException;
import com.learn.backend.exception.ForbiddenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The authority for running battles: phase timing, answer acceptance, scoring and ranking. State lives in memory
 * (one {@link LiveGame} per running battle) and is broadcast to RTDB; Postgres is written when a game finishes.
 *
 * Phases: countdown (COUNTDOWN_SECONDS) -> question i (secondsPerQuestion, or until everyone has answered) -> reveal (REVEAL_SECONDS)
 * -> next question ... -> finished.
 *
 * Thread safety: every transition and every answer runs under the game's lock. Each transition bumps
 * {@code phaseSeq}; a timer only acts if its captured sequence is still current, so an early end and a timer
 * can never both advance the same question.
 *
 * Timers live in this JVM, so this works with ONE backend instance only (see {@link GameScheduler}).
 */
@Component
public class BattleEngine {

    private static final Logger log = LoggerFactory.getLogger(BattleEngine.class);

    private final RtdbWriter rtdb;
    private final GameScheduler scheduler;
    private final Clock clock;
    private final BattleResultSink resultSink;
    private final Map<UUID, LiveGame> games = new ConcurrentHashMap<>();

    public BattleEngine(RtdbWriter rtdb, GameScheduler scheduler, Clock clock, BattleResultSink resultSink) {
        this.rtdb = rtdb;
        this.scheduler = scheduler;
        this.clock = clock;
        this.resultSink = resultSink;
    }

    /** Starts the countdown. Called once the battle is ACTIVE in Postgres. */
    public void begin(LiveGame game) {
        if (games.putIfAbsent(game.battleId, game) != null) {
            log.warn("Battle {} is already running", game.battleId);
            return;
        }
        game.lock.lock();
        try {
            long now = clock.millis();
            game.phase = LiveGame.Phase.COUNTDOWN;
            game.currentIndex = 0;
            game.phaseStartedAt = now;
            game.phaseEndsAt = now + BattleRules.COUNTDOWN_SECONDS * 1000L;
            Map<String, Object> update = new LinkedHashMap<>();
            // Reset every server-owned player field for a clean start. `connected` is client-owned: left alone.
            for (LivePlayer p : game.players.values()) {
                BattlePayloads.player(p).forEach((k, v) -> {
                    if (!"connected".equals(k)) {
                        update.put("players/" + p.userId + "/" + k, v);
                    }
                });
            }
            putMeta(update, game);
            rtdb.update(BattlePayloads.battlePath(game.battleId), update);
            scheduleNext(game, BattleRules.COUNTDOWN_SECONDS * 1000L, () -> startQuestion(game, 0));
        } finally {
            game.lock.unlock();
        }
        try {
            game.presenceWatch = rtdb.watchPresence(game.battleId,
                    (userId, connected) -> onPresence(game.battleId, userId, connected));
        } catch (RuntimeException e) {
            log.warn("Could not watch presence for battle {}: {}", game.battleId, e.getMessage());
        }
    }

    public boolean isRunning(UUID battleId) {
        return games.containsKey(battleId);
    }

    /**
     * Records an answer, or throws with the reason it was rejected. Returns empty if this battle isn't running
     * here (the caller then explains why from the database).
     */
    public Optional<AnswerRecord> submitAnswer(UUID battleId, UUID userId, int questionIndex, String option) {
        LiveGame game = games.get(battleId);
        if (game == null) {
            return Optional.empty();
        }
        game.lock.lock();
        try {
            long now = clock.millis();
            LivePlayer player = game.players.get(userId);
            if (player == null) {
                throw new ForbiddenException("You are not a participant in this battle");
            }
            if (player.left) {
                throw new ConflictException("You have left this battle");
            }
            if (game.phase != LiveGame.Phase.QUESTION) {
                throw new ConflictException("Answers are not being accepted right now (status: "
                        + game.phase.rtdbStatus + ")");
            }
            if (questionIndex != game.currentIndex) {
                throw new ConflictException("Question " + questionIndex + " is not the current question (current: "
                        + game.currentIndex + ")");
            }
            if (player.answers[questionIndex] != null) {
                throw new ConflictException("You have already answered this question");
            }
            if (now > game.phaseEndsAt + BattleRules.ANSWER_GRACE_MS) {
                throw new ConflictException("Time is up for this question");
            }
            LiveQuestion question = game.questions.get(questionIndex);
            if (option == null || !question.options().contains(option)) {
                throw new IllegalArgumentException("option must be exactly one of the question's options");
            }

            long elapsed = Math.max(0, now - game.phaseStartedAt);
            boolean correct = option.equals(question.correctAnswer());
            AnswerRecord answer = new AnswerRecord(option, correct,
                    BattleRules.points(correct, elapsed, game.secondsPerQuestion), elapsed);
            player.answers[questionIndex] = answer;
            player.answeredCurrent = true;
            // Only reveal THAT they answered; correctness and points are published at reveal.
            rtdb.update(BattlePayloads.battlePath(battleId),
                    Map.of("players/" + userId + "/answeredCurrent", true));

            endQuestionEarlyIfEveryoneAnswered(game);
            return Optional.of(answer);
        } finally {
            game.lock.unlock();
        }
    }

    /** A participant left mid-game: they stay in the ranking and score 0 for the remaining questions. */
    public void playerLeft(UUID battleId, UUID userId) {
        LiveGame game = games.get(battleId);
        if (game == null) {
            return;
        }
        game.lock.lock();
        try {
            LivePlayer player = game.players.get(userId);
            if (player == null || player.left) {
                return;
            }
            player.left = true;
            rtdb.update(BattlePayloads.battlePath(battleId), Map.of("players/" + userId + "/left", true));
            endQuestionEarlyIfEveryoneAnswered(game);
        } finally {
            game.lock.unlock();
        }
    }

    void onPresence(UUID battleId, UUID userId, boolean connected) {
        LiveGame game = games.get(battleId);
        if (game == null) {
            return;
        }
        game.lock.lock();
        try {
            LivePlayer player = game.players.get(userId);
            if (player == null) {
                return;
            }
            player.connected = connected;
            if (!connected) {
                // The others may all have answered already; don't make them wait for someone who has gone.
                endQuestionEarlyIfEveryoneAnswered(game);
            }
        } finally {
            game.lock.unlock();
        }
    }

    /** Same shape as RTDB meta + players, for GET /api/battles/{id}. Empty if not running here. */
    public Optional<Map<String, Object>> snapshot(UUID battleId) {
        LiveGame game = games.get(battleId);
        if (game == null) {
            return Optional.empty();
        }
        game.lock.lock();
        try {
            Map<String, Object> players = new LinkedHashMap<>();
            game.players.values().forEach(p -> players.put(p.userId.toString(), BattlePayloads.player(p)));
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("battleId", battleId.toString());
            state.put("serverTime", clock.millis());
            state.put("meta", BattlePayloads.meta(game));
            state.put("players", players);
            return Optional.of(state);
        } finally {
            game.lock.unlock();
        }
    }

    /** Deletes /battles/{id} from RTDB after the standard delay. */
    public void scheduleRtdbCleanup(UUID battleId, long delayMs) {
        scheduler.schedule(() -> rtdb.delete(BattlePayloads.battlePath(battleId)), delayMs);
    }

    // ---- transitions (all called with game.lock held) -------------------------------------------------------

    private void startQuestion(LiveGame game, int index) {
        long now = clock.millis();
        game.phase = LiveGame.Phase.QUESTION;
        game.currentIndex = index;
        game.phaseStartedAt = now;
        game.phaseEndsAt = now + game.secondsPerQuestion * 1000L;

        Map<String, Object> update = new LinkedHashMap<>();
        // The question is published only now, and never with its answer.
        update.put("questions/" + index, BattlePayloads.question(game.questions.get(index)));
        for (LivePlayer p : game.players.values()) {
            p.answeredCurrent = false;
            update.put("players/" + p.userId + "/answeredCurrent", false);
        }
        putMeta(update, game);
        rtdb.update(BattlePayloads.battlePath(game.battleId), update);

        // The timer fires after the grace period so late-but-allowed answers are still in when we reveal.
        scheduleNext(game, game.secondsPerQuestion * 1000L + BattleRules.ANSWER_GRACE_MS,
                () -> endQuestion(game, index));
    }

    private void endQuestionEarlyIfEveryoneAnswered(LiveGame game) {
        if (game.phase != LiveGame.Phase.QUESTION) {
            return;
        }
        int index = game.currentIndex;
        List<LivePlayer> waitingFor = new ArrayList<>();
        int eligible = 0;
        for (LivePlayer p : game.players.values()) {
            if (p.left || Boolean.FALSE.equals(p.connected)) {
                continue;
            }
            eligible++;
            if (p.answers[index] == null) {
                waitingFor.add(p);
            }
        }
        if (eligible > 0 && waitingFor.isEmpty()) {
            endQuestion(game, index);
        }
    }

    private void endQuestion(LiveGame game, int index) {
        if (game.phase != LiveGame.Phase.QUESTION || game.currentIndex != index) {
            return; // already ended (idempotent)
        }
        long now = clock.millis();
        LiveQuestion question = game.questions.get(index);
        long window = game.secondsPerQuestion * 1000L;

        long fastest = Long.MAX_VALUE;
        for (LivePlayer p : game.players.values()) {
            AnswerRecord a = p.answers[index];
            if (a != null && a.correct()) {
                fastest = Math.min(fastest, a.answerMs());
            }
        }

        List<Ranking.Entry<UUID>> entries = new ArrayList<>();
        for (LivePlayer p : game.players.values()) {
            AnswerRecord a = p.answers[index];
            if (a == null) {
                p.streak = 0;
                p.lastCorrect = false;
                p.lastPoints = 0;
                p.lastAnswerMs = null;
                p.fastestCorrect = false;
                p.totalAnswerMs += window;
            } else {
                p.answeredCount++;
                p.answeredMsSum += a.answerMs();
                p.totalAnswerMs += a.answerMs();
                p.lastCorrect = a.correct();
                p.lastPoints = a.points();
                p.lastAnswerMs = a.answerMs();
                p.fastestCorrect = a.correct() && a.answerMs() == fastest;
                if (a.correct()) {
                    p.score += a.points();
                    p.correctCount++;
                    p.streak++;
                    p.bestStreak = Math.max(p.bestStreak, p.streak);
                } else {
                    p.streak = 0;
                }
            }
            entries.add(new Ranking.Entry<>(p.userId, p.score, p.totalAnswerMs));
        }
        Map<UUID, Integer> ranks = Ranking.rank(entries);

        game.phase = LiveGame.Phase.REVEAL;
        game.phaseStartedAt = now;
        game.phaseEndsAt = now + BattleRules.REVEAL_SECONDS * 1000L;

        Map<String, Object> update = new LinkedHashMap<>();
        update.put("reveal/" + index, Map.of("correctAnswer", question.correctAnswer()));
        for (LivePlayer p : game.players.values()) {
            p.rank = ranks.get(p.userId);
            String base = "players/" + p.userId + "/";
            update.put(base + "score", p.score);
            update.put(base + "correctCount", p.correctCount);
            update.put(base + "streak", p.streak);
            update.put(base + "lastCorrect", p.lastCorrect);
            update.put(base + "lastPoints", p.lastPoints);
            update.put(base + "lastAnswerMs", p.lastAnswerMs);
            update.put(base + "fastestCorrect", p.fastestCorrect);
            update.put(base + "rank", p.rank);
        }
        putMeta(update, game);
        rtdb.update(BattlePayloads.battlePath(game.battleId), update);

        boolean last = index == game.questions.size() - 1;
        scheduleNext(game, BattleRules.REVEAL_SECONDS * 1000L, last ? () -> finish(game) : () -> startQuestion(game, index + 1));
    }

    private void finish(LiveGame game) {
        game.phase = LiveGame.Phase.FINISHED;
        game.phaseStartedAt = clock.millis();
        game.phaseEndsAt = null;
        game.phaseSeq++;
        game.pendingTimer = null;

        Map<String, Object> update = new LinkedHashMap<>();
        putMeta(update, game);
        rtdb.update(BattlePayloads.battlePath(game.battleId), update);

        closePresence(game);
        try {
            resultSink.persistResults(game);
        } catch (RuntimeException e) {
            log.error("Failed to persist results for battle {}", game.battleId, e);
        }
        games.remove(game.battleId);
        scheduleRtdbCleanup(game.battleId, BattleRules.RTDB_CLEANUP_DELAY_MS);
    }

    private void scheduleNext(LiveGame game, long delayMs, Runnable step) {
        if (game.pendingTimer != null) {
            game.pendingTimer.cancel();
        }
        int seq = ++game.phaseSeq;
        game.pendingTimer = scheduler.schedule(() -> runIfCurrent(game, seq, step), delayMs);
    }

    private void runIfCurrent(LiveGame game, int seq, Runnable step) {
        game.lock.lock();
        try {
            if (game.phaseSeq != seq || game.phase == LiveGame.Phase.FINISHED) {
                return; // superseded (e.g. the question already ended early)
            }
            step.run();
        } finally {
            game.lock.unlock();
        }
    }

    private static void putMeta(Map<String, Object> update, LiveGame game) {
        BattlePayloads.meta(game).forEach((k, v) -> update.put("meta/" + k, v));
    }

    private static void closePresence(LiveGame game) {
        if (game.presenceWatch != null) {
            try {
                game.presenceWatch.close();
            } catch (Exception ignored) {
                // best effort
            }
            game.presenceWatch = null;
        }
    }
}

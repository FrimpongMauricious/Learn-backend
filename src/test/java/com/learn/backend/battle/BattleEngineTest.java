package com.learn.backend.battle;

import com.learn.backend.battle.rtdb.InMemoryRtdbWriter;
import com.learn.backend.exception.ConflictException;
import com.learn.backend.exception.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phase transitions with a fake clock, a manual scheduler and the in-memory RTDB. No Firebase, no database. */
class BattleEngineTest {

    private static final long T0 = 1_700_000_000_000L;
    private static final int SECONDS = 10;
    private static final long COUNTDOWN_MS = BattleRules.COUNTDOWN_SECONDS * 1000L;
    private static final long REVEAL_MS = BattleRules.REVEAL_SECONDS * 1000L;

    private final UUID battleId = UUID.randomUUID();
    private final UUID alice = UUID.randomUUID(); // host
    private final UUID bob = UUID.randomUUID();

    private MutableClock clock;
    private ManualScheduler scheduler;
    private InMemoryRtdbWriter rtdb;
    private final List<LiveGame> persisted = new ArrayList<>();
    private BattleEngine engine;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(T0);
        scheduler = new ManualScheduler(clock);
        rtdb = new InMemoryRtdbWriter();
        engine = new BattleEngine(rtdb, scheduler, clock, persisted::add);
    }

    private void beginGame(int questions) {
        List<LiveQuestion> qs = new ArrayList<>();
        for (int i = 0; i < questions; i++) {
            qs.add(new LiveQuestion(UUID.randomUUID(), "Question " + i, List.of("A", "B", "C", "D"), "EASY", "B"));
        }
        LiveGame game = new LiveGame(battleId, UUID.randomUUID(), "K7QXM", alice, "Cells", 12, SECONDS, qs,
                List.of(new LivePlayer(alice, "alice", 0, true), new LivePlayer(bob, "bob", 1, false)));
        engine.begin(game);
    }

    private Object at(String relative) {
        return rtdb.get("battles/" + battleId + "/" + relative);
    }

    private String status() {
        return (String) at("meta/status");
    }

    private void answer(UUID user, int index, String option) {
        engine.submitAnswer(battleId, user, index, option).orElseThrow();
    }

    @Test
    void countdownThenFirstQuestionIsPublishedWithoutItsAnswer() {
        beginGame(3);
        assertThat(status()).isEqualTo("countdown");
        assertThat(at("meta/phaseEndsAt")).isEqualTo(T0 + COUNTDOWN_MS);
        assertThat(at("questions/0")).isNull(); // not before it starts

        scheduler.advance(COUNTDOWN_MS - 1);
        assertThat(status()).isEqualTo("countdown");
        scheduler.advance(1);

        assertThat(status()).isEqualTo("question");
        assertThat(at("meta/currentIndex")).isEqualTo(0);
        assertThat(at("meta/phaseStartedAt")).isEqualTo(T0 + COUNTDOWN_MS);
        assertThat(at("meta/phaseEndsAt")).isEqualTo(T0 + COUNTDOWN_MS + SECONDS * 1000L);
        @SuppressWarnings("unchecked")
        Map<String, Object> q0 = (Map<String, Object>) at("questions/0");
        assertThat(q0).containsKeys("text", "options", "difficulty").doesNotContainKey("correctAnswer");
        assertThat(at("questions/1")).isNull();
        assertThat(at("reveal/0")).isNull();
        assertThat(at("players/" + alice + "/answeredCurrent")).isEqualTo(false);
    }

    @Test
    void answersAreHiddenUntilRevealAndEveryoneAnsweringEndsTheQuestionEarly() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);

        scheduler.advance(2_000);
        answer(alice, 0, "B"); // correct after 2 s -> 500 + round(500 * 0.8) = 900
        assertThat(at("players/" + alice + "/answeredCurrent")).isEqualTo(true);
        assertThat(at("players/" + alice + "/score")).isEqualTo(0); // not revealed yet
        assertThat(at("players/" + alice + "/lastCorrect")).isNull();
        assertThat(at("reveal/0")).isNull();
        assertThat(status()).isEqualTo("question");

        scheduler.advance(1_000);
        answer(bob, 0, "C"); // wrong; now everyone has answered

        assertThat(status()).isEqualTo("reveal");
        assertThat(at("reveal/0/correctAnswer")).isEqualTo("B");
        assertThat(at("players/" + alice + "/score")).isEqualTo(900);
        assertThat(at("players/" + alice + "/lastCorrect")).isEqualTo(true);
        assertThat(at("players/" + alice + "/lastPoints")).isEqualTo(900);
        assertThat(at("players/" + alice + "/lastAnswerMs")).isEqualTo(2_000L);
        assertThat(at("players/" + alice + "/fastestCorrect")).isEqualTo(true);
        assertThat(at("players/" + alice + "/streak")).isEqualTo(1);
        assertThat(at("players/" + alice + "/rank")).isEqualTo(1);
        assertThat(at("players/" + bob + "/score")).isEqualTo(0);
        assertThat(at("players/" + bob + "/lastCorrect")).isEqualTo(false);
        assertThat(at("players/" + bob + "/fastestCorrect")).isEqualTo(false);
        assertThat(at("players/" + bob + "/rank")).isEqualTo(2);
        assertThat(at("meta/phaseEndsAt")).isEqualTo(clock.millis() + REVEAL_MS);
    }

    @Test
    void earlyEndAndTheOriginalTimerCannotBothAdvanceTheQuestion() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        answer(alice, 0, "B");
        answer(bob, 0, "B"); // early end as soon as question 0 starts
        assertThat(status()).isEqualTo("reveal");

        // The question-0 timer would have fired at countdown + 10 s + 300 ms; it must not end anything.
        scheduler.advance(REVEAL_MS - 1);
        assertThat(status()).isEqualTo("reveal");
        assertThat(at("meta/currentIndex")).isEqualTo(0);
        scheduler.advance(1); // reveal is over
        assertThat(status()).isEqualTo("question");
        assertThat(at("meta/currentIndex")).isEqualTo(1);

        scheduler.advance(SECONDS * 1000L); // past phaseEndsAt, still within the grace period
        assertThat(status()).isEqualTo("question");
        assertThat(at("meta/currentIndex")).isEqualTo(1);
        scheduler.advance(BattleRules.ANSWER_GRACE_MS);
        assertThat(status()).isEqualTo("reveal");
        assertThat(at("meta/currentIndex")).isEqualTo(1);
        // Exactly one reveal per question so far.
        assertThat(rtdb.writeLog().stream().filter(w -> w.contains("reveal/")).count()).isEqualTo(2);
    }

    @Test
    void timeoutRevealsWithZeroForNonAnswerersAndResetsStreaks() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        answer(alice, 0, "B");
        answer(bob, 0, "B");
        scheduler.advance(REVEAL_MS); // question 1; nobody answers

        scheduler.advance(SECONDS * 1000L + BattleRules.ANSWER_GRACE_MS);
        assertThat(status()).isEqualTo("reveal");
        assertThat(at("players/" + alice + "/streak")).isEqualTo(0);
        assertThat(at("players/" + alice + "/lastPoints")).isEqualTo(0);
        assertThat(at("players/" + alice + "/lastAnswerMs")).isNull();
        assertThat(at("players/" + alice + "/score")).isEqualTo(1000); // unchanged from question 0
    }

    @Test
    void answerRejections() {
        beginGame(3);
        assertThatThrownBy(() -> answer(alice, 0, "B"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("status: countdown");
        scheduler.advance(COUNTDOWN_MS);

        assertThatThrownBy(() -> answer(alice, 1, "B"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("not the current question");
        assertThatThrownBy(() -> answer(UUID.randomUUID(), 0, "B"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> answer(alice, 0, "Z"))
                .isInstanceOf(IllegalArgumentException.class);

        answer(alice, 0, "A");
        assertThatThrownBy(() -> answer(alice, 0, "B"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already answered");

        assertThat(engine.submitAnswer(UUID.randomUUID(), alice, 0, "B")).isEmpty(); // unknown battle
    }

    @Test
    void answersWithinTheGracePeriodCountAtMinimumPoints() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        scheduler.advance(SECONDS * 1000L + 200); // 200 ms after phaseEndsAt
        answer(alice, 0, "B");
        scheduler.advance(100); // timer fires at +300 ms
        assertThat(status()).isEqualTo("reveal");
        assertThat(at("players/" + alice + "/lastPoints")).isEqualTo(500);
        assertThatThrownBy(() -> answer(bob, 0, "B"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("status: reveal");
    }

    @Test
    void disconnectedPlayersDoNotHoldUpTheQuestion() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        rtdb.simulatePresence(battleId, bob, false);
        answer(alice, 0, "B");
        assertThat(status()).isEqualTo("reveal");
    }

    @Test
    void disconnectingWhenEveryoneElseHasAnsweredEndsTheQuestion() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        answer(alice, 0, "B");
        assertThat(status()).isEqualTo("question");
        rtdb.simulatePresence(battleId, bob, false);
        assertThat(status()).isEqualTo("reveal");
    }

    @Test
    void playersWhoLeaveScoreZeroAndCannotAnswer() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        engine.playerLeft(battleId, bob);
        assertThat(at("players/" + bob + "/left")).isEqualTo(true);
        assertThatThrownBy(() -> answer(bob, 0, "B"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("left");
        answer(alice, 0, "B"); // only remaining player -> early end
        assertThat(status()).isEqualTo("reveal");
        assertThat(at("players/" + bob + "/score")).isEqualTo(0);
    }

    @Test
    void tiesShareARank() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        scheduler.advance(1_500);
        answer(alice, 0, "B");
        answer(bob, 0, "B"); // same server time -> same points and same answer time
        assertThat(at("players/" + alice + "/rank")).isEqualTo(1);
        assertThat(at("players/" + bob + "/rank")).isEqualTo(1);
        assertThat(at("players/" + alice + "/fastestCorrect")).isEqualTo(true);
        assertThat(at("players/" + bob + "/fastestCorrect")).isEqualTo(true);
    }

    @Test
    void publishedOptionsAreTheBattleOrderThatResultsAlsoUse() {
        beginGame(5);
        scheduler.advance(COUNTDOWN_MS);
        for (int i = 0; i < 5; i++) {
            List<String> expected = OptionOrder.forBattle(battleId, i, List.of("A", "B", "C", "D"));
            assertThat(at("questions/" + i + "/options")).isEqualTo(expected);
            answer(alice, i, "B"); // marked by text, wherever "B" now sits
            answer(bob, i, "A");
            assertThat(at("players/" + alice + "/lastCorrect")).isEqualTo(true);
            scheduler.advance(REVEAL_MS);
        }

        assertThat(persisted).hasSize(1);
        List<LiveQuestion> stored = persisted.get(0).getQuestions(); // what results and the review are built from
        for (int i = 0; i < 5; i++) {
            assertThat(stored.get(i).options()).isEqualTo(at("questions/" + i + "/options"));
            assertThat(stored.get(i).correctAnswer()).isEqualTo("B");
        }
    }

    @Test
    void finishesAfterTheLastRevealPersistsOnceAndCleansUpRtdbLater() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        for (int i = 0; i < 3; i++) {
            scheduler.advance(1_000);
            answer(alice, i, "B");
            answer(bob, i, i == 1 ? "A" : "B");
            assertThat(status()).isEqualTo("reveal");
            scheduler.advance(REVEAL_MS);
        }

        assertThat(status()).isEqualTo("finished");
        assertThat(at("meta/phaseEndsAt")).isNull();
        assertThat(persisted).hasSize(1);
        LiveGame done = persisted.get(0);
        LivePlayer a = done.getPlayers().get(alice);
        LivePlayer b = done.getPlayers().get(bob);
        assertThat(a.getScore()).isEqualTo(3 * 950);
        assertThat(a.getCorrectCount()).isEqualTo(3);
        assertThat(a.getBestStreak()).isEqualTo(3);
        assertThat(a.avgAnswerMs()).isEqualTo(1_000);
        assertThat(a.getRank()).isEqualTo(1);
        assertThat(b.getCorrectCount()).isEqualTo(2);
        assertThat(b.getBestStreak()).isEqualTo(1);
        assertThat(b.getRank()).isEqualTo(2);
        assertThat(engine.isRunning(battleId)).isFalse();

        // No more phase timers; only the RTDB cleanup remains.
        scheduler.advance(BattleRules.RTDB_CLEANUP_DELAY_MS - 1);
        assertThat(rtdb.get("battles/" + battleId)).isNotNull();
        scheduler.advance(1);
        assertThat(rtdb.get("battles/" + battleId)).isNull();
        assertThat(persisted).hasSize(1);
        assertThat(scheduler.pendingCount()).isZero();
    }

    @Test
    void snapshotHasTheSameShapeAsRtdb() {
        beginGame(3);
        scheduler.advance(COUNTDOWN_MS);
        Map<String, Object> snap = engine.snapshot(battleId).orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Object> meta = (Map<String, Object>) snap.get("meta");
        assertThat(meta).containsEntry("status", "question").containsEntry("currentIndex", 0)
                .containsKeys("code", "hostId", "deckTitle", "deckQuestionCount", "questionCount",
                        "secondsPerQuestion", "phaseStartedAt", "phaseEndsAt");
        @SuppressWarnings("unchecked")
        Map<String, Object> players = (Map<String, Object>) snap.get("players");
        assertThat(players).containsKeys(alice.toString(), bob.toString());
        @SuppressWarnings("unchecked")
        Map<String, Object> p = (Map<String, Object>) players.get(alice.toString());
        assertThat(p).containsKeys("name", "initials", "seat", "isHost", "score", "correctCount", "streak",
                "answeredCurrent", "lastCorrect", "lastPoints", "lastAnswerMs", "fastestCorrect", "rank",
                "connected");
    }
}

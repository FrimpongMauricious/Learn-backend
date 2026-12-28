package com.learn.backend.battle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/** One running battle. All mutable fields are guarded by {@link #lock}. */
public class LiveGame {

    public enum Phase {
        COUNTDOWN("countdown"), QUESTION("question"), REVEAL("reveal"), FINISHED("finished");

        public final String rtdbStatus;

        Phase(String rtdbStatus) {
            this.rtdbStatus = rtdbStatus;
        }
    }

    final UUID battleId;
    final UUID deckId;
    final String code;
    final UUID hostId;
    final String deckTitle;
    final long deckQuestionCount;
    final int secondsPerQuestion;
    final List<LiveQuestion> questions;
    /** Keyed by user id, in seat order. */
    final Map<UUID, LivePlayer> players = new LinkedHashMap<>();

    final ReentrantLock lock = new ReentrantLock();

    Phase phase = Phase.COUNTDOWN;
    int currentIndex = 0;
    long phaseStartedAt;
    Long phaseEndsAt;
    /** Incremented on every transition; a timer only acts if the sequence it captured is still current. */
    int phaseSeq;
    GameScheduler.Handle pendingTimer;
    AutoCloseable presenceWatch;

    public LiveGame(UUID battleId, UUID deckId, String code, UUID hostId, String deckTitle, long deckQuestionCount,
                    int secondsPerQuestion, List<LiveQuestion> questions, List<LivePlayer> players) {
        this.battleId = battleId;
        this.deckId = deckId;
        this.code = code;
        this.hostId = hostId;
        this.deckTitle = deckTitle;
        this.deckQuestionCount = deckQuestionCount;
        this.secondsPerQuestion = secondsPerQuestion;
        // Options in this battle's order (see OptionOrder). Everything downstream (RTDB questions, answer checks,
        // snapshots, stored results and the quiz-attempt review) reads this list, so all see the same order.
        List<LiveQuestion> ordered = new ArrayList<>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            LiveQuestion q = questions.get(i);
            ordered.add(q.withOptions(OptionOrder.forBattle(battleId, i, q.options())));
        }
        this.questions = List.copyOf(ordered);
        for (LivePlayer p : players) {
            p.startGame(questions.size());
            this.players.put(p.userId, p);
        }
    }

    public UUID getBattleId() { return battleId; }
    public UUID getDeckId() { return deckId; }
    public int getSecondsPerQuestion() { return secondsPerQuestion; }
    public List<LiveQuestion> getQuestions() { return questions; }
    public Map<UUID, LivePlayer> getPlayers() { return Collections.unmodifiableMap(players); }
}

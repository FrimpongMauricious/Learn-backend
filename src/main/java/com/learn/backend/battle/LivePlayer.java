package com.learn.backend.battle;

import java.util.Locale;
import java.util.UUID;

/**
 * A player's live state. Mutated only by {@link BattleEngine} while holding the game's lock; the getters are for
 * building payloads and persisting results.
 */
public class LivePlayer {

    final UUID userId;
    final String name;
    final String initials;
    final int seat;
    final boolean host;

    boolean left;
    /** Last known presence; null means unknown (nothing reported yet). Unknown counts as connected. */
    Boolean connected;

    int score;
    int correctCount;
    int streak;
    int bestStreak;
    /** Sum of answer times, counting a missed question as the full window. Used as the rank tie-breaker. */
    long totalAnswerMs;
    long answeredMsSum;
    int answeredCount;
    int rank = 1;

    boolean answeredCurrent;
    Boolean lastCorrect;
    Integer lastPoints;
    Long lastAnswerMs;
    boolean fastestCorrect;

    AnswerRecord[] answers = new AnswerRecord[0];

    public LivePlayer(UUID userId, String name, int seat, boolean host) {
        this.userId = userId;
        this.name = name;
        this.initials = initialsOf(name);
        this.seat = seat;
        this.host = host;
    }

    /** For snapshots built from the database (finished battles). */
    public LivePlayer withStoredTotals(int score, int correctCount, int bestStreak, int rank, boolean left) {
        this.score = score;
        this.correctCount = correctCount;
        this.bestStreak = bestStreak;
        this.rank = rank;
        this.left = left;
        return this;
    }

    void startGame(int questionCount) {
        answers = new AnswerRecord[questionCount];
    }

    /** "ama_owusu" -> "AO", "kwame" -> "KW", "" -> "?" */
    static String initialsOf(String name) {
        if (name == null || name.isBlank()) {
            return "?";
        }
        String[] parts = name.trim().split("[^\\p{L}\\p{N}]+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) {
                sb.appendCodePoint(p.codePointAt(0));
                if (sb.length() >= 2) {
                    break;
                }
            }
        }
        if (sb.length() < 2) {
            String compact = name.replaceAll("[^\\p{L}\\p{N}]", "");
            sb.setLength(0);
            sb.append(compact, 0, Math.min(2, compact.length()));
        }
        return sb.length() == 0 ? "?" : sb.toString().toUpperCase(Locale.ROOT);
    }

    public Integer avgAnswerMs() {
        return answeredCount == 0 ? null : (int) Math.round((double) answeredMsSum / answeredCount);
    }

    public UUID getUserId() { return userId; }
    public String getName() { return name; }
    public String getInitials() { return initials; }
    public int getSeat() { return seat; }
    public boolean isHost() { return host; }
    public boolean isLeft() { return left; }
    public Boolean getConnected() { return connected; }
    public int getScore() { return score; }
    public int getCorrectCount() { return correctCount; }
    public int getStreak() { return streak; }
    public int getBestStreak() { return bestStreak; }
    public int getRank() { return rank; }
    public boolean isAnsweredCurrent() { return answeredCurrent; }
    public AnswerRecord answerAt(int index) { return index < answers.length ? answers[index] : null; }
}

package com.learn.backend.battle;

/** Battle Mode limits, timings and scoring. Pure functions, no Spring, so they are easy to unit-test. */
public final class BattleRules {

    public static final int MIN_QUESTIONS = 3;
    public static final int MAX_QUESTIONS = 20;
    public static final int DEFAULT_QUESTIONS = 10;
    public static final int MIN_SECONDS = 10;
    public static final int MAX_SECONDS = 30;
    public static final int DEFAULT_SECONDS = 15;

    public static final int MIN_PLAYERS = 2;
    public static final int MAX_PLAYERS = 6;

    /** Answers arriving up to this long after phaseEndsAt are still accepted (network latency). */
    public static final long ANSWER_GRACE_MS = 300;
    /** Countdown before question 1, so every player is ready. */
    public static final int COUNTDOWN_SECONDS = 5;
    /** Reveal phase after each question (correct answer and scores shown). */
    public static final int REVEAL_SECONDS = 3;

    /** RTDB data for a battle is deleted this long after it finishes or is cancelled. */
    public static final long RTDB_CLEANUP_DELAY_MS = 10 * 60 * 1000L;
    /** WAITING battles older than this are cancelled. */
    public static final long WAITING_TIMEOUT_MS = 30 * 60 * 1000L;

    public static final int MIN_POINTS = 500;
    public static final int MAX_POINTS = 1000;

    private BattleRules() {
    }

    /** Range checks shared by create and settings. Throws IllegalArgumentException (mapped to 400). */
    public static void validateRanges(int questionCount, int secondsPerQuestion) {
        if (questionCount < MIN_QUESTIONS || questionCount > MAX_QUESTIONS) {
            throw new IllegalArgumentException("questionCount must be between " + MIN_QUESTIONS + " and "
                    + MAX_QUESTIONS + " (got " + questionCount + ")");
        }
        if (secondsPerQuestion < MIN_SECONDS || secondsPerQuestion > MAX_SECONDS) {
            throw new IllegalArgumentException("secondsPerQuestion must be between " + MIN_SECONDS + " and "
                    + MAX_SECONDS + " (got " + secondsPerQuestion + ")");
        }
    }

    /** Settings change: ranges plus "no more questions than the deck has". */
    public static void validateSettings(int questionCount, int secondsPerQuestion, long deckQuestionCount) {
        validateRanges(questionCount, secondsPerQuestion);
        if (questionCount > deckQuestionCount) {
            throw new IllegalArgumentException("questionCount must be at most " + deckQuestionCount
                    + " (the number of questions in the deck)");
        }
    }

    /**
     * Correct: 500 + round(500 * (1 - elapsed / window)), clamped to 500..1000, so instant answers get 1000
     * and answers at (or, within the grace period, after) the deadline get 500. Wrong: 0.
     */
    public static int points(boolean correct, long elapsedMs, int secondsPerQuestion) {
        if (!correct) {
            return 0;
        }
        double window = secondsPerQuestion * 1000.0;
        long raw = MIN_POINTS + Math.round(500 * (1 - Math.max(0, elapsedMs) / window));
        return (int) Math.max(MIN_POINTS, Math.min(MAX_POINTS, raw));
    }
}

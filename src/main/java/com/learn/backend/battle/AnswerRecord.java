package com.learn.backend.battle;

/** One player's answer to one question, scored on the server clock at submission time. */
public record AnswerRecord(String option, boolean correct, int points, long answerMs) {
}

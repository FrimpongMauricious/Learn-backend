package com.learn.backend.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BattleResultsResponse {

    private UUID battleId;
    /** Host only; omitted for everyone else (see BattleInfoResponse.deckId). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private UUID deckId;
    private String deckTitle;
    private int questionCount;
    private int secondsPerQuestion;
    private Instant endedAt;
    /** All participants, best rank first. */
    private List<PlayerResult> ranking;
    /** Each question with the correct answer and the requesting user's answer. */
    private List<QuestionReview> questions;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PlayerResult {
        private UUID userId;
        private String name;
        private int rank;
        private int score;
        private int correctCount;
        private int bestStreak;
        private Integer avgAnswerMs;
        private boolean left;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class QuestionReview {
        private int index;
        private UUID questionId;
        private String text;
        private List<String> options;
        private String difficulty;
        private String correctAnswer;
        /** Null if the user didn't answer. */
        private String yourAnswer;
        private boolean yourCorrect;
        private int yourPoints;
        private Long yourAnswerMs;
    }
}

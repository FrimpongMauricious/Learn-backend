package com.learn.backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Deliberately says nothing about correctness or points: those are revealed when the question ends. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AnswerAcceptedResponse {

    private boolean accepted;
    private int questionIndex;
    /** Server-measured time from the question starting to the answer arriving. */
    private long answerMs;
}

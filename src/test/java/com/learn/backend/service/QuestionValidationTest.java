package com.learn.backend.service;

import com.learn.backend.dto.request.QuestionRequest;
import com.learn.backend.enums.Difficulty;
import com.learn.backend.exception.ValidationFailedException;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class QuestionValidationTest {

    private static QuestionRequest q(String answer, String... options) {
        return new QuestionRequest("Which is preemptive?", options == null ? null : Arrays.asList(options), answer,
                Difficulty.EASY, "scheduling");
    }

    private static List<String> errors(QuestionRequest... questions) {
        return catchThrowableOfType(() -> QuestionValidation.normalizeAndValidate(List.of(questions)),
                ValidationFailedException.class).getDetails();
    }

    @Test
    void trimsOptionsAndAnswerAndKeepsTheRest() {
        List<QuestionRequest> out = QuestionValidation.normalizeAndValidate(
                List.of(q("  Round robin ", " FCFS", "Round robin  ", "SJF")));

        assertThat(out.get(0).getOptions()).containsExactly("FCFS", "Round robin", "SJF");
        assertThat(out.get(0).getCorrectAnswer()).isEqualTo("Round robin");
        assertThat(out.get(0).getQuestionText()).isEqualTo("Which is preemptive?");
        assertThat(out.get(0).getDifficulty()).isEqualTo(Difficulty.EASY);
        assertThat(out.get(0).getTopicTag()).isEqualTo("scheduling");
    }

    @Test
    void acceptsTwoToSixOptions() {
        QuestionValidation.normalizeAndValidate(List.of(q("A", "A", "B"), q("F", "A", "B", "C", "D", "E", "F")));
    }

    @Test
    void answerMustBeExactlyOneOfTheOptions() {
        assertThat(errors(q("Round Robin", "FCFS", "Round robin")))
                .containsExactly("questions[0]: correctAnswer must be exactly one of the options");
        assertThat(errors(q("Round", "FCFS", "Round robin")))
                .containsExactly("questions[0]: correctAnswer must be exactly one of the options");
    }

    @Test
    void repeatedOptionsAreRejectedEvenWhenOnlyWhitespaceDiffers() {
        assertThat(errors(q("A", "A", "B", " A ")))
                .containsExactly("questions[0]: options must not repeat (repeated: A)");
    }

    @Test
    void optionCountOutsideTwoToSixIsRejected() {
        assertThat(errors(q("A", "A"))).containsExactly("questions[0]: options must contain 2 to 6 choices (got 1)");
        assertThat(errors(q("A", "A", "B", "C", "D", "E", "F", "G")))
                .containsExactly("questions[0]: options must contain 2 to 6 choices (got 7)");
        assertThat(errors(q("A", (String[]) null))).first().asString().contains("(got 0)");
    }

    @Test
    void blankAnswerOrOptionIsRejected() {
        assertThat(errors(q("   ", "A", "B"))).containsExactly("questions[0]: correctAnswer must not be blank");
        assertThat(errors(q("A", "A", "  "))).containsExactly("questions[0]: options must not be blank");
    }

    @Test
    void everyFailingQuestionIsReportedByIndex() {
        assertThat(errors(q("A", "A", "B"), q("X", "A", "B"), q("A", "A", "B"), q("A", "A", "A")))
                .containsExactly("questions[1]: correctAnswer must be exactly one of the options",
                        "questions[3]: options must not repeat (repeated: A)");
    }

    @Test
    void theExceptionIsValidationFailed() {
        assertThatThrownBy(() -> QuestionValidation.normalizeAndValidate(List.of(q("X", "A", "B"))))
                .isInstanceOf(ValidationFailedException.class).hasMessage("Validation failed");
    }
}

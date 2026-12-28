package com.learn.backend.service;

import com.learn.backend.dto.request.QuestionRequest;
import com.learn.backend.exception.ValidationFailedException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks questions before they are stored, so a question whose correct answer isn't one of its options can never
 * be saved. Options and correctAnswer are trimmed first. The whole batch is checked and every problem reported
 * (by index) in one 400 VALIDATION_FAILED; callers save nothing unless the whole batch passes.
 */
final class QuestionValidation {

    static final int MIN_OPTIONS = 2;
    static final int MAX_OPTIONS = 6;

    private QuestionValidation() {
    }

    /** Returns trimmed copies of the questions, or throws {@link ValidationFailedException}. */
    static List<QuestionRequest> normalizeAndValidate(List<QuestionRequest> questions) {
        List<String> errors = new ArrayList<>();
        List<QuestionRequest> normalized = new ArrayList<>(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            QuestionRequest q = questions.get(i);
            String at = "questions[" + i + "]: ";
            if (q == null) {
                errors.add(at + "question is missing");
                continue;
            }
            List<String> options = q.getOptions() == null ? null
                    : q.getOptions().stream().map(o -> o == null ? null : o.trim()).toList();
            String answer = q.getCorrectAnswer() == null ? null : q.getCorrectAnswer().trim();

            if (options == null || options.size() < MIN_OPTIONS || options.size() > MAX_OPTIONS) {
                errors.add(at + "options must contain " + MIN_OPTIONS + " to " + MAX_OPTIONS + " choices (got "
                        + (options == null ? 0 : options.size()) + ")");
            }
            if (options != null) {
                if (options.stream().anyMatch(o -> o == null || o.isEmpty())) {
                    errors.add(at + "options must not be blank");
                }
                Set<String> seen = new HashSet<>();
                List<String> repeated = options.stream().filter(o -> o != null && !o.isEmpty() && !seen.add(o))
                        .distinct().toList();
                if (!repeated.isEmpty()) {
                    errors.add(at + "options must not repeat (repeated: " + String.join(", ", repeated) + ")");
                }
            }
            if (answer == null || answer.isEmpty()) {
                errors.add(at + "correctAnswer must not be blank");
            } else if (options != null && !options.contains(answer)) {
                errors.add(at + "correctAnswer must be exactly one of the options");
            }

            normalized.add(new QuestionRequest(q.getQuestionText(), options, answer, q.getDifficulty(),
                    q.getTopicTag()));
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors);
        }
        return normalized;
    }
}

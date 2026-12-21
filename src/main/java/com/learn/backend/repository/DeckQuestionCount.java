package com.learn.backend.repository;

import java.util.UUID;

/** Number of questions in one deck, as returned by the grouped count query. */
public record DeckQuestionCount(UUID deckId, long questionCount) {
}

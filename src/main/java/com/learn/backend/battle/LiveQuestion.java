package com.learn.backend.battle;

import java.util.List;
import java.util.UUID;

/** In-memory copy of a battle question (so mid-game deck edits can't change the running game). */
public record LiveQuestion(UUID id, String text, List<String> options, String difficulty, String correctAnswer) {
}

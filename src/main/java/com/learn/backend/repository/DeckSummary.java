package com.learn.backend.repository;

import com.learn.backend.enums.Level;

import java.time.Instant;
import java.util.UUID;

/**
 * Read-only view of a deck for list/detail responses. Deliberately excludes {@code parsedContent}
 * (potentially large) and only carries whether it is present.
 */
public record DeckSummary(
        UUID id,
        String title,
        String subject,
        Level level,
        String sourceFileRef,
        UUID ownerId,
        boolean hasParsedContent,
        Instant createdAt) {
}

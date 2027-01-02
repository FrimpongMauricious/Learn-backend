package com.learn.backend.entity;

import com.learn.backend.enums.TicketKind;
import com.learn.backend.enums.TicketStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * One AI generation (parse + generate, or Regenerate). Issued before the work starts; the parser checks the signed
 * ticket. A ticket counts toward the day it was created in while it is CONSUMED, or ISSUED and not yet expired.
 * user_id and deck_id are plain columns (no foreign keys), so deleting a deck keeps its usage history.
 */
@Entity
@Table(name = "generation_tickets", indexes = {
        @Index(name = "idx_generation_tickets_user_created", columnList = "user_id, created_at"),
        @Index(name = "idx_generation_tickets_status_expires", columnList = "status, expires_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GenerationTicket {

    /** Assigned by the service (not generated), because it is also the signed ticket's jti. */
    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TicketStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TicketKind kind;

    @Column(name = "deck_id")
    private UUID deckId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;
}

package com.learn.backend.dto.response;

import com.learn.backend.enums.TicketStatus;

import java.util.UUID;

/** The ticket's status after a release (RELEASED, or EXPIRED if it had already expired) and the new quota. */
public record TicketReleaseResponse(UUID ticketId, TicketStatus status, QuotaResponse quota) {
}

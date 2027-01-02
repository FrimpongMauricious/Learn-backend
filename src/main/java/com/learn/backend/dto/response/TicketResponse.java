package com.learn.backend.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * An issued generation ticket.
 *
 * @param ticket    signed JWT for the parser (sub = user id, aud = "learn-parser", jti = ticketId, kind, exp)
 * @param ticketId  pass it to POST /api/decks or PUT /api/decks/{id}/questions, or release it on failure
 * @param expiresAt after this the ticket can't be consumed and its slot is returned
 * @param quota     the quota after issuing (the ticket already counts as used)
 */
public record TicketResponse(String ticket, UUID ticketId, Instant expiresAt, QuotaResponse quota) {
}

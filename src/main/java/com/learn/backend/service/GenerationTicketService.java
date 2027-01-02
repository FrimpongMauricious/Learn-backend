package com.learn.backend.service;

import com.learn.backend.dto.response.QuotaResponse;
import com.learn.backend.dto.response.TicketReleaseResponse;
import com.learn.backend.dto.response.TicketResponse;
import com.learn.backend.entity.GenerationTicket;
import com.learn.backend.entity.User;
import com.learn.backend.enums.TicketKind;
import com.learn.backend.enums.TicketStatus;
import com.learn.backend.exception.ForbiddenException;
import com.learn.backend.exception.QuotaException;
import com.learn.backend.exception.ResourceNotFoundException;
import com.learn.backend.quota.QuotaSettings;
import com.learn.backend.repository.DeckRepository;
import com.learn.backend.repository.GenerationTicketRepository;
import com.learn.backend.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Generation tickets: issued before an AI generation (taking a quota slot), then consumed when the result is saved,
 * released when the job fails or is cancelled, or expired after TICKET_TTL_MINUTES. Released and expired tickets
 * give the slot back. Premium users get tickets too (never refused), so their usage is recorded.
 */
@Service
@RequiredArgsConstructor
public class GenerationTicketService {

    private static final Logger log = LoggerFactory.getLogger(GenerationTicketService.class);

    private final GenerationTicketRepository ticketRepository;
    private final DeckRepository deckRepository;
    private final QuotaService quotaService;
    private final QuotaSettings settings;
    private final JwtService jwtService;
    private final Clock clock;

    /**
     * 201 if premium or a slot is left, else 403 QUOTA_EXCEEDED. The user's row is locked first, so two quick requests
     * can't both take the last slot. REGENERATE needs a deck the caller owns (404 / 403 otherwise).
     */
    @Transactional
    public TicketResponse issue(UUID userId, TicketKind kind, UUID deckId) {
        UUID ticketDeckId = null;
        if (kind == TicketKind.REGENERATE) {
            if (deckId == null) {
                throw new IllegalArgumentException("deckId is required for a REGENERATE ticket");
            }
            UUID ownerId = deckRepository.findOwnerIdById(deckId)
                    .orElseThrow(() -> new ResourceNotFoundException("Deck not found: " + deckId));
            if (!ownerId.equals(userId)) {
                throw new ForbiddenException("User " + userId + " does not own deck " + deckId);
            }
            ticketDeckId = deckId;
        }

        User user = quotaService.lockUser(userId);
        Instant now = clock.instant();
        QuotaResponse quota = quotaService.compute(user, now);
        if (!quota.premium() && quota.remaining() <= 0) {
            throw new QuotaException(HttpStatus.FORBIDDEN, QuotaException.QUOTA_EXCEEDED,
                    "Daily generation limit reached", quota);
        }

        GenerationTicket ticket = ticketRepository.save(GenerationTicket.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .status(TicketStatus.ISSUED)
                .kind(kind)
                .deckId(ticketDeckId)
                .createdAt(now)
                .expiresAt(now.plus(settings.ticketTtl()))
                .build());
        ticketRepository.flush();

        String jwt = jwtService.createGenerationTicket(ticket.getId(), userId, kind.name(), now,
                ticket.getExpiresAt());
        return new TicketResponse(jwt, ticket.getId(), ticket.getExpiresAt(), quotaService.compute(user, now));
    }

    /**
     * Gives the slot back. Idempotent: releasing a RELEASED or EXPIRED ticket changes nothing and returns 200.
     * A CONSUMED ticket can't be released (409 TICKET_NOT_USABLE); someone else's ticket is 404.
     */
    @Transactional
    public TicketReleaseResponse release(UUID userId, UUID ticketId) {
        GenerationTicket ticket = lockOwned(userId, ticketId);
        if (ticket.getStatus() == TicketStatus.CONSUMED) {
            throw new QuotaException(HttpStatus.CONFLICT, QuotaException.TICKET_NOT_USABLE,
                    "Ticket " + ticketId + " was already used and can't be released", null);
        }
        if (ticket.getStatus() == TicketStatus.ISSUED) {
            ticket.setStatus(TicketStatus.RELEASED);
            ticketRepository.flush();
        }
        return new TicketReleaseResponse(ticketId, ticket.getStatus(), quotaService.getQuota(userId));
    }

    /**
     * Marks the ticket CONSUMED, inside the caller's transaction (so a failed save leaves it ISSUED). It must be
     * ISSUED, the caller's, not expired, of {@code kind}, and for REGENERATE issued for {@code deckId}.
     * A null {@code ticketId} is allowed for now (old app versions) and logged; returns null then.
     */
    @Transactional
    public GenerationTicket consumeIfPresent(UUID userId, UUID ticketId, TicketKind kind, UUID deckId,
                                             String endpoint) {
        if (ticketId == null) {
            log.warn("{} without a generation ticket (user {}); allowed for old app versions", endpoint, userId);
            return null;
        }
        GenerationTicket ticket = lockOwned(userId, ticketId);
        Instant now = clock.instant();
        String problem = null;
        if (ticket.getStatus() != TicketStatus.ISSUED) {
            problem = "is " + ticket.getStatus();
        } else if (!ticket.getExpiresAt().isAfter(now)) {
            problem = "has expired";
        } else if (ticket.getKind() != kind) {
            problem = "is for " + ticket.getKind() + ", not " + kind;
        } else if (kind == TicketKind.REGENERATE && !ticket.getDeckId().equals(deckId)) {
            problem = "was issued for another deck";
        }
        if (problem != null) {
            throw new QuotaException(HttpStatus.CONFLICT, QuotaException.TICKET_NOT_USABLE,
                    "Ticket " + ticketId + " " + problem, null);
        }
        ticket.setStatus(TicketStatus.CONSUMED);
        ticket.setConsumedAt(now);
        return ticket;
    }

    /** Marks ISSUED tickets past their expiry as EXPIRED. (They stop counting at expiry anyway; this tidies up.) */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    @Transactional
    public int expireOverdue() {
        int expired = ticketRepository.expireIssuedBefore(clock.instant(), TicketStatus.ISSUED, TicketStatus.EXPIRED);
        if (expired > 0) {
            log.info("Expired {} generation ticket(s) that were never used or released", expired);
        }
        return expired;
    }

    /** 404 for a missing ticket and for someone else's (so ticket ids can't be probed). */
    private GenerationTicket lockOwned(UUID userId, UUID ticketId) {
        return ticketRepository.findByIdForUpdate(ticketId)
                .filter(t -> t.getUserId().equals(userId))
                .orElseThrow(() -> new QuotaException(HttpStatus.NOT_FOUND, QuotaException.TICKET_NOT_FOUND,
                        "Ticket not found: " + ticketId, null));
    }
}

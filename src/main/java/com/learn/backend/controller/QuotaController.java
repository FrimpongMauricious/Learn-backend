package com.learn.backend.controller;

import com.learn.backend.dto.request.TicketRequest;
import com.learn.backend.dto.response.QuotaResponse;
import com.learn.backend.dto.response.TicketReleaseResponse;
import com.learn.backend.dto.response.TicketResponse;
import com.learn.backend.security.AuthUser;
import com.learn.backend.service.GenerationTicketService;
import com.learn.backend.service.QuotaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@Tag(name = "Quota", description = "Free-plan generation limits and generation tickets")
public class QuotaController {

    private final QuotaService quotaService;
    private final GenerationTicketService ticketService;

    @GetMapping("/api/quota")
    @Operation(summary = "My generation quota for today",
            description = "The day resets at 00:00 Africa/Accra. remaining is null for premium users (unlimited).")
    public ResponseEntity<QuotaResponse> quota(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me) {
        return ResponseEntity.ok(quotaService.getQuota(me.id()));
    }

    @PostMapping("/api/generations/tickets")
    @Operation(summary = "Take a generation slot before parsing/generating",
            description = "Returns a signed ticket for the parser. Pass ticketId to POST /api/decks (UPLOAD) or "
                    + "PUT /api/decks/{id}/questions (REGENERATE), or release it if the job fails or is cancelled.")
    @ApiResponse(responseCode = "201", description = "Ticket issued")
    @ApiResponse(responseCode = "400", description = "kind missing, or REGENERATE without deckId")
    @ApiResponse(responseCode = "403", description = "QUOTA_EXCEEDED (body includes quota), or deck not owned")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<TicketResponse> issue(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me,
                                                @Valid @RequestBody TicketRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ticketService.issue(me.id(), request.getKind(), request.getDeckId()));
    }

    @PostMapping("/api/generations/tickets/{id}/release")
    @Operation(summary = "Give a slot back after a failed or cancelled job",
            description = "Idempotent: releasing a released or expired ticket returns 200 and changes nothing.")
    @ApiResponse(responseCode = "200", description = "Released (or already released/expired)")
    @ApiResponse(responseCode = "404", description = "TICKET_NOT_FOUND: no such ticket of yours")
    @ApiResponse(responseCode = "409", description = "TICKET_NOT_USABLE: already consumed")
    public ResponseEntity<TicketReleaseResponse> release(@PathVariable UUID id,
                                                         @Parameter(hidden = true) @AuthenticationPrincipal AuthUser me) {
        return ResponseEntity.ok(ticketService.release(me.id(), id));
    }
}

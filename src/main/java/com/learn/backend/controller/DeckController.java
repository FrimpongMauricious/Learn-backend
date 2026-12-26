package com.learn.backend.controller;

import com.learn.backend.dto.request.DeckCreateRequest;
import com.learn.backend.dto.request.DeckRenameRequest;
import com.learn.backend.dto.response.DeckResponse;
import com.learn.backend.dto.response.ParsedContentResponse;
import com.learn.backend.service.DeckService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/decks")
@RequiredArgsConstructor
@Tag(name = "Decks", description = "Create, read, rename and delete decks")
public class DeckController {

    // TEMPORARY: the userId query param on the owner-only endpoints below stands in for real auth.
    // Replace it with the authenticated user from the JWT once JWT auth is added.
    private static final String USER_ID_DOC = "Id of the requesting user; must be the deck's owner. "
            + "Temporary until JWT auth replaces it.";

    private static final Logger log = LoggerFactory.getLogger(DeckController.class);

    private final DeckService deckService;

    @PostMapping
    @Operation(summary = "Create a deck",
            description = "parsedContent is optional: the parser's /parse JSON as a string. "
                    + "It is stored but never returned in deck responses; canRegenerate reports whether it exists.")
    @ApiResponse(responseCode = "201", description = "Deck created")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "404", description = "Owner not found")
    public ResponseEntity<DeckResponse> create(@Valid @RequestBody DeckCreateRequest request) {
        DeckResponse response = deckService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a deck", description = "Owner only.")
    @ApiResponse(responseCode = "200", description = "Deck found")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<DeckResponse> getById(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        return ResponseEntity.ok(deckService.getById(id, userId));
    }

    @GetMapping("/user/{userId}")
    @Operation(summary = "List decks owned by a user",
            description = "Newest first. Each deck includes questionCount. Only the user themselves may list them.")
    @ApiResponse(responseCode = "200", description = "Decks returned")
    @ApiResponse(responseCode = "400", description = "userId query param missing or not a UUID")
    @ApiResponse(responseCode = "403", description = "userId query param does not match the path userId")
    public ResponseEntity<List<DeckResponse>> getByUser(
            @PathVariable("userId") UUID ownerId,
            // TEMPORARY: the requester's id comes from a query param until JWT auth replaces it.
            @Parameter(description = "Id of the requesting user; must be the same user as in the path. "
                    + "Temporary until JWT auth replaces it.", required = true)
            @RequestParam("userId") UUID requesterId) {
        long start = System.nanoTime();
        List<DeckResponse> decks = deckService.getByOwner(ownerId, requesterId);
        if (log.isDebugEnabled()) {
            log.debug("GET /api/decks/user/{} returned {} deck(s) in {} ms",
                    ownerId, decks.size(), (System.nanoTime() - start) / 1_000_000);
        }
        return ResponseEntity.ok(decks);
    }

    @GetMapping("/{id}/parsed-content")
    @Operation(summary = "Get a deck's stored parsed content",
            description = "Returns the parser's /parse JSON (as a string) saved when the deck was created.")
    @ApiResponse(responseCode = "200", description = "Parsed content returned")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    @ApiResponse(responseCode = "409", description = "Deck has no stored parsed content")
    public ResponseEntity<ParsedContentResponse> getParsedContent(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        return ResponseEntity.ok(deckService.getParsedContent(id, userId));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Rename a deck")
    @ApiResponse(responseCode = "200", description = "Deck renamed")
    @ApiResponse(responseCode = "400", description = "Title blank or over 200 characters")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<DeckResponse> rename(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId,
            @Valid @RequestBody DeckRenameRequest request) {
        return ResponseEntity.ok(deckService.rename(id, userId, request));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a deck",
            description = "Also deletes its questions, quiz attempts, battles and battle participants.")
    @ApiResponse(responseCode = "204", description = "Deck deleted")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<Void> delete(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        deckService.delete(id, userId);
        return ResponseEntity.noContent().build();
    }
}

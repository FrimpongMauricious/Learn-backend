package com.learn.backend.controller;

import com.learn.backend.dto.request.BulkQuestionRequest;
import com.learn.backend.dto.response.QuestionResponse;
import com.learn.backend.service.QuestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/decks/{deckId}/questions")
@RequiredArgsConstructor
@Tag(name = "Questions", description = "Questions belonging to a deck")
public class QuestionController {

    private final QuestionService questionService;

    @PostMapping("/bulk")
    @Operation(summary = "Add a batch of AI-generated questions to a deck", description = "Owner only.")
    @ApiResponse(responseCode = "201", description = "Questions saved")
    @ApiResponse(responseCode = "400", description = "Validation failed, or userId missing / not a UUID")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<List<QuestionResponse>> saveBulk(
            @PathVariable UUID deckId,
            // TEMPORARY: userId query param stands in for real auth until JWT auth replaces it.
            @Parameter(description = "Id of the requesting user; must be the deck's owner. "
                    + "Temporary until JWT auth replaces it.", required = true) @RequestParam UUID userId,
            @Valid @RequestBody BulkQuestionRequest request) {
        List<QuestionResponse> response = questionService.saveBulk(deckId, userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping
    @Operation(summary = "Replace all of a deck's questions",
            description = "Deletes the deck's existing questions and saves the given ones in one transaction. "
                    + "Same body as /bulk. Existing quiz attempts are kept.")
    @ApiResponse(responseCode = "200", description = "Questions replaced; returns the new questions")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<List<QuestionResponse>> replaceAll(
            @PathVariable UUID deckId,
            // TEMPORARY: userId query param stands in for real auth until JWT auth replaces it.
            @Parameter(description = "Id of the requesting user; must be the deck's owner. "
                    + "Temporary until JWT auth replaces it.", required = true) @RequestParam UUID userId,
            @Valid @RequestBody BulkQuestionRequest request) {
        return ResponseEntity.ok(questionService.replaceAll(deckId, userId, request));
    }

    @GetMapping
    @Operation(summary = "List a deck's questions",
            description = "Owner only, since the response includes the correct answers.")
    @ApiResponse(responseCode = "200", description = "Questions returned")
    @ApiResponse(responseCode = "400", description = "userId missing or not a UUID")
    @ApiResponse(responseCode = "403", description = "User does not own the deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<List<QuestionResponse>> getByDeck(
            @PathVariable UUID deckId,
            // TEMPORARY: userId query param stands in for real auth until JWT auth replaces it.
            @Parameter(description = "Id of the requesting user; must be the deck's owner. "
                    + "Temporary until JWT auth replaces it.", required = true) @RequestParam UUID userId) {
        return ResponseEntity.ok(questionService.getByDeck(deckId, userId));
    }
}

package com.learn.backend.controller;

import com.learn.backend.dto.request.BattleAnswerRequest;
import com.learn.backend.dto.request.BattleCreateRequest;
import com.learn.backend.dto.request.BattleJoinRequest;
import com.learn.backend.dto.request.BattleSettingsRequest;
import com.learn.backend.dto.response.AnswerAcceptedResponse;
import com.learn.backend.dto.response.BattleInfoResponse;
import com.learn.backend.dto.response.BattleResultsResponse;
import com.learn.backend.service.BattleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/**
 * Battle Mode. The server runs the whole game; RTDB only broadcasts state to phones.
 * All endpoints return 503 "Battles are not configured" when Firebase isn't set up.
 */
@RestController
@RequestMapping("/api/battles")
@RequiredArgsConstructor
@Tag(name = "Battles", description = "Real-time multiplayer quiz battles. Returns 503 if Firebase isn't configured.")
public class BattleController {

    // TEMPORARY: userId query param stands in for real auth until JWT auth replaces it.
    private static final String USER_ID_DOC = "Id of the acting user. Temporary until JWT auth replaces it.";

    private final BattleService battleService;

    @PostMapping
    @Operation(summary = "Create a battle (host)",
            description = "Host must own the deck; the deck needs at least 3 questions. Picks questions at random "
                    + "with a balanced mix of difficulties and writes the lobby to RTDB.")
    @ApiResponse(responseCode = "201", description = "Battle created (WAITING)")
    @ApiResponse(responseCode = "400", description = "questionCount / secondsPerQuestion out of range")
    @ApiResponse(responseCode = "403", description = "User doesn't own the deck")
    @ApiResponse(responseCode = "404", description = "User or deck not found")
    @ApiResponse(responseCode = "409", description = "Deck has fewer than 3 questions")
    public ResponseEntity<BattleInfoResponse> create(
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId,
            @Valid @RequestBody BattleCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(battleService.create(userId, request));
    }

    @PatchMapping("/{id}/settings")
    @Operation(summary = "Change question count / time per question (host, before start)",
            description = "Re-picks the questions and updates RTDB meta so everyone in the lobby sees it.")
    @ApiResponse(responseCode = "200", description = "Settings updated")
    @ApiResponse(responseCode = "400", description = "Out of range, or more questions than the deck has")
    @ApiResponse(responseCode = "403", description = "Not the host")
    @ApiResponse(responseCode = "404", description = "Battle not found")
    @ApiResponse(responseCode = "409", description = "Battle already started")
    public ResponseEntity<BattleInfoResponse> updateSettings(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId,
            @Valid @RequestBody BattleSettingsRequest request) {
        return ResponseEntity.ok(battleService.updateSettings(id, userId, request));
    }

    @PostMapping("/join")
    @Operation(summary = "Join a battle by code",
            description = "Case-insensitive. Rejoining a battle you're already in just returns it.")
    @ApiResponse(responseCode = "200", description = "Joined (or already in)")
    @ApiResponse(responseCode = "404", description = "No battle with that code (or it's over)")
    @ApiResponse(responseCode = "409", description = "Already started, or full (6 players)")
    public ResponseEntity<BattleInfoResponse> join(
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId,
            @Valid @RequestBody BattleJoinRequest request) {
        return ResponseEntity.ok(battleService.join(userId, request.getCode()));
    }

    @PostMapping("/{id}/leave")
    @Operation(summary = "Leave a battle",
            description = "Before start: removes you; if you're the host, the battle is cancelled. "
                    + "During the game: you stay in the ranking and score 0 for the remaining questions.")
    @ApiResponse(responseCode = "204", description = "Left")
    @ApiResponse(responseCode = "403", description = "Not a participant")
    @ApiResponse(responseCode = "404", description = "Battle not found")
    @ApiResponse(responseCode = "409", description = "Battle already over")
    public ResponseEntity<Void> leave(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        battleService.leave(id, userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "Start the battle (host)", description = "Needs at least 2 players. Starts a 3 s countdown.")
    @ApiResponse(responseCode = "200", description = "Started (ACTIVE)")
    @ApiResponse(responseCode = "403", description = "Not the host")
    @ApiResponse(responseCode = "404", description = "Battle not found")
    @ApiResponse(responseCode = "409", description = "Fewer than 2 players, or not WAITING")
    public ResponseEntity<BattleInfoResponse> start(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        return ResponseEntity.ok(battleService.start(id, userId));
    }

    @PostMapping("/{id}/answer")
    @Operation(summary = "Answer the current question",
            description = "Timed on the server clock (300 ms grace after phaseEndsAt). The response does not say "
                    + "whether you were right: that's revealed when the question ends.")
    @ApiResponse(responseCode = "200", description = "Answer accepted")
    @ApiResponse(responseCode = "400", description = "option isn't one of the question's options")
    @ApiResponse(responseCode = "403", description = "Not a participant")
    @ApiResponse(responseCode = "404", description = "Battle not found")
    @ApiResponse(responseCode = "409", description = "Not accepting answers now, wrong question, already answered, "
            + "time is up, or you left")
    public ResponseEntity<AnswerAcceptedResponse> answer(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId,
            @Valid @RequestBody BattleAnswerRequest request) {
        return ResponseEntity.ok(battleService.answer(id, userId, request));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Current state snapshot (participants)",
            description = "Same shape as RTDB meta + players, plus serverTime. For recovering after a reconnect.")
    @ApiResponse(responseCode = "200", description = "Snapshot")
    @ApiResponse(responseCode = "403", description = "Not a participant")
    @ApiResponse(responseCode = "404", description = "Battle not found")
    public ResponseEntity<Map<String, Object>> state(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        return ResponseEntity.ok(battleService.state(id, userId));
    }

    @GetMapping("/{id}/results")
    @Operation(summary = "Final results and answer review (participants, after it finishes)")
    @ApiResponse(responseCode = "200", description = "Results")
    @ApiResponse(responseCode = "403", description = "Not a participant")
    @ApiResponse(responseCode = "404", description = "Battle not found")
    @ApiResponse(responseCode = "409", description = "Battle hasn't finished")
    public ResponseEntity<BattleResultsResponse> results(
            @PathVariable UUID id,
            @Parameter(description = USER_ID_DOC, required = true) @RequestParam UUID userId) {
        return ResponseEntity.ok(battleService.results(id, userId));
    }
}

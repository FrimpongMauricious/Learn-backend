package com.learn.backend.controller;

import com.learn.backend.dto.request.QuizAttemptRequest;
import com.learn.backend.dto.response.QuizAttemptResponse;
import com.learn.backend.security.AuthUser;
import com.learn.backend.service.QuizAttemptService;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/quiz-attempts")
@RequiredArgsConstructor
@Tag(name = "Quiz attempts", description = "Solo quiz results of the signed-in user")
public class QuizAttemptController {

    private final QuizAttemptService quizAttemptService;

    @PostMapping
    @Operation(summary = "Record a solo quiz attempt on one of my decks")
    @ApiResponse(responseCode = "201", description = "Attempt saved")
    @ApiResponse(responseCode = "400", description = "Validation failed, or score out of range")
    @ApiResponse(responseCode = "403", description = "Not my deck")
    @ApiResponse(responseCode = "404", description = "Deck not found")
    public ResponseEntity<QuizAttemptResponse> submit(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me,
                                                      @Valid @RequestBody QuizAttemptRequest request) {
        QuizAttemptResponse response = quizAttemptService.submit(me.id(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/mine")
    @Operation(summary = "My quiz attempts, newest first (solo and battle)")
    public ResponseEntity<List<QuizAttemptResponse>> mine(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me) {
        return ResponseEntity.ok(quizAttemptService.getByUser(me.id()));
    }
}

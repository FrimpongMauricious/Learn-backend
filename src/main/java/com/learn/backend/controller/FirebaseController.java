package com.learn.backend.controller;

import com.learn.backend.battle.BattleFeature;
import com.learn.backend.dto.response.FirebaseTokenResponse;
import com.learn.backend.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.UUID;

@RestController
@RequestMapping("/api/firebase")
@RequiredArgsConstructor
@Tag(name = "Firebase", description = "Sign-in for reading live battle state from the Realtime Database")
public class FirebaseController {

    private static final Logger log = LoggerFactory.getLogger(FirebaseController.class);

    private final BattleFeature feature;
    private final UserService userService;
    private final Clock clock;

    @GetMapping("/token")
    @Operation(summary = "Get a Firebase custom token",
            description = "The token's uid is the backend user id. Sign in with signInWithCustomToken, then read "
                    + "/battles/{battleId}. serverTime lets the app correct for clock skew.")
    @ApiResponse(responseCode = "200", description = "Token minted")
    @ApiResponse(responseCode = "404", description = "User not found")
    @ApiResponse(responseCode = "503", description = "Battles / Firebase not configured")
    public ResponseEntity<FirebaseTokenResponse> token(
            // TEMPORARY: userId query param stands in for real auth until JWT auth replaces it.
            @Parameter(description = "Id of the user to sign in. Temporary until JWT auth replaces it.",
                    required = true) @RequestParam UUID userId) {
        BattleFeature.TokenMinter minter = feature.requireTokenMinter();
        userService.getById(userId); // 404 if missing
        try {
            String token = minter.mint(userId.toString());
            return ResponseEntity.ok(new FirebaseTokenResponse(token, clock.millis()));
        } catch (Exception e) {
            log.error("Could not mint a Firebase custom token ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Could not create a Firebase token", e);
        }
    }
}

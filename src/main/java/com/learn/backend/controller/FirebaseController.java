package com.learn.backend.controller;

import com.learn.backend.battle.BattleFeature;
import com.learn.backend.dto.response.FirebaseTokenResponse;
import com.learn.backend.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.learn.backend.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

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
            description = "Minted for the authenticated user: the token's uid is their backend user id. Sign in with signInWithCustomToken, then read "
                    + "/battles/{battleId}. serverTime lets the app correct for clock skew.")
    @ApiResponse(responseCode = "200", description = "Token minted")
    @ApiResponse(responseCode = "404", description = "User not found")
    @ApiResponse(responseCode = "503", description = "Battles / Firebase not configured")
    public ResponseEntity<FirebaseTokenResponse> token(
            @Parameter(hidden = true) @AuthenticationPrincipal AuthUser me) {
        BattleFeature.TokenMinter minter = feature.requireTokenMinter();
        userService.getById(me.id()); // 404 if the account no longer exists
        try {
            String token = minter.mint(me.id().toString());
            return ResponseEntity.ok(new FirebaseTokenResponse(token, clock.millis()));
        } catch (Exception e) {
            log.error("Could not mint a Firebase custom token ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Could not create a Firebase token", e);
        }
    }
}

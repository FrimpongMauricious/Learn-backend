package com.learn.backend.controller;

import com.learn.backend.dto.request.LoginRequest;
import com.learn.backend.dto.request.RefreshTokenRequest;
import com.learn.backend.dto.request.UserRegisterRequest;
import com.learn.backend.dto.response.AuthResponse;
import com.learn.backend.dto.response.TokenPairResponse;
import com.learn.backend.security.AuthUser;
import com.learn.backend.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Register, log in, refresh and log out. Access tokens last 15 minutes, "
        + "refresh tokens 30 days and are rotated on every refresh.")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @SecurityRequirements
    @Operation(summary = "Create an account", description = "Rate limited: 10 attempts per IP per 15 minutes.")
    @ApiResponse(responseCode = "201", description = "Account created; returns tokens and the user")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "409", description = "Email or username already taken")
    @ApiResponse(responseCode = "429", description = "Too many attempts")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody UserRegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Log in", description = "Rate limited: 10 attempts per IP per 15 minutes.")
    @ApiResponse(responseCode = "200", description = "Logged in; returns tokens and the user")
    @ApiResponse(responseCode = "401", description = "Invalid credentials (same for unknown email and wrong password)")
    @ApiResponse(responseCode = "429", description = "Too many attempts")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Get a new token pair",
            description = "The refresh token is single-use: it is revoked and a new one returned. Reusing a revoked "
                    + "refresh token revokes all of the user's refresh tokens (they must log in again).")
    @ApiResponse(responseCode = "200", description = "New access and refresh tokens")
    @ApiResponse(responseCode = "401", description = "Refresh token invalid, expired or revoked")
    public ResponseEntity<TokenPairResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refresh(request.getRefreshToken()));
    }

    @PostMapping("/logout")
    @Operation(summary = "Log out", description = "Revokes the given refresh token if it is yours. The access token "
            + "stays valid until it expires (at most 15 minutes).")
    @ApiResponse(responseCode = "204", description = "Logged out")
    @ApiResponse(responseCode = "401", description = "No valid access token")
    public ResponseEntity<Void> logout(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me,
                                       @Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(me.id(), request.getRefreshToken());
        return ResponseEntity.noContent().build();
    }
}

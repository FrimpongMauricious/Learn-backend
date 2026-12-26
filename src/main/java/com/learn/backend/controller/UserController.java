package com.learn.backend.controller;

import com.learn.backend.dto.response.UserResponse;
import com.learn.backend.security.AuthUser;
import com.learn.backend.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "The signed-in user")
public class UserController {

    private final UserService userService;

    @GetMapping("/me")
    @Operation(summary = "The current user")
    public ResponseEntity<UserResponse> me(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me) {
        return ResponseEntity.ok(userService.getById(me.id()));
    }
}

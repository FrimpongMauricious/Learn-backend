package com.learn.backend.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Tag(name = "Health")
public class HealthController {

    @GetMapping("/api/health")
    @SecurityRequirements
    @Operation(summary = "Liveness check (no token needed)")
    public Map<String, String> health() {
        return Map.of("status", "UP");
    }
}

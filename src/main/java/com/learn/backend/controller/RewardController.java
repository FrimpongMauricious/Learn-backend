package com.learn.backend.controller;

import com.learn.backend.dto.response.QuotaResponse;
import com.learn.backend.quota.AdMobSsvVerifier;
import com.learn.backend.security.AuthUser;
import com.learn.backend.service.RewardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rewards")
@RequiredArgsConstructor
@Tag(name = "Rewards", description = "Extra generations from rewarded ads")
public class RewardController {

    private static final Logger log = LoggerFactory.getLogger(RewardController.class);

    private final RewardService rewardService;
    private final AdMobSsvVerifier ssvVerifier;

    @PostMapping("/claim")
    @Operation(summary = "Claim a reward (development only)",
            description = "Enabled only with ALLOW_CLIENT_REWARD=true. In production AdMob's callback grants rewards.")
    @ApiResponse(responseCode = "200", description = "Granted; returns the new quota")
    @ApiResponse(responseCode = "403",
            description = "CLIENT_REWARD_DISABLED, NOT_NEEDED (premium) or REWARD_LIMIT (today's cap reached)")
    public ResponseEntity<QuotaResponse> claim(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser me) {
        return ResponseEntity.ok(rewardService.claimClientReward(me.id()));
    }

    /** Public (no JWT): Google calls it. 200 for every validly signed callback, so Google doesn't retry. */
    @GetMapping("/admob-ssv")
    @Operation(summary = "AdMob server-side verification callback",
            description = "Called by Google, not the app. Verifies the signature, then adds a grant.")
    @ApiResponse(responseCode = "200", description = "Valid callback (granted, or a no-op: duplicate, premium, cap)")
    @ApiResponse(responseCode = "400", description = "Invalid signature or parameters, or unknown user")
    public ResponseEntity<Void> admobSsv(HttpServletRequest request) {
        AdMobSsvVerifier.VerifiedReward reward;
        try {
            reward = ssvVerifier.verify(request.getQueryString());
        } catch (AdMobSsvVerifier.InvalidSsvException e) {
            log.warn("Rejected AdMob SSV callback: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }
        RewardService.SsvOutcome outcome = rewardService.grantFromSsv(reward.userId(), reward.transactionId());
        log.info("AdMob SSV transaction {} for user {}: {}", reward.transactionId(), reward.userId(), outcome);
        return outcome == RewardService.SsvOutcome.UNKNOWN_USER
                ? ResponseEntity.badRequest().build()
                : ResponseEntity.ok().build();
    }
}

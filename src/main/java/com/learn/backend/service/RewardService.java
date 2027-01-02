package com.learn.backend.service;

import com.learn.backend.dto.response.QuotaResponse;
import com.learn.backend.entity.RewardGrant;
import com.learn.backend.entity.User;
import com.learn.backend.enums.RewardSource;
import com.learn.backend.exception.QuotaException;
import com.learn.backend.quota.QuotaDay;
import com.learn.backend.quota.QuotaSettings;
import com.learn.backend.repository.RewardGrantRepository;
import com.learn.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Extra generations earned by watching rewarded ads, at most MAX_REWARDED_PER_DAY per day. Not for premium users. */
@Service
@RequiredArgsConstructor
public class RewardService {

    /** What an AdMob SSV callback did. Every outcome but UNKNOWN_USER is answered with 200 (Google retries others). */
    public enum SsvOutcome { GRANTED, DUPLICATE, NOT_NEEDED, LIMIT_REACHED, UNKNOWN_USER }

    private final QuotaService quotaService;
    private final RewardGrantRepository rewardRepository;
    private final UserRepository userRepository;
    private final QuotaSettings settings;
    private final Clock clock;

    /**
     * POST /api/rewards/claim: the app's own word that an ad was shown. Development only (ALLOW_CLIENT_REWARD).
     * 403 CLIENT_REWARD_DISABLED, NOT_NEEDED (premium) or REWARD_LIMIT; otherwise one grant and the new quota.
     */
    @Transactional
    public QuotaResponse claimClientReward(UUID userId) {
        if (!settings.allowClientReward()) {
            throw new QuotaException(HttpStatus.FORBIDDEN, QuotaException.CLIENT_REWARD_DISABLED,
                    "Client-side reward claims are disabled; rewards are granted by AdMob server-side verification",
                    null);
        }
        User user = quotaService.lockUser(userId);
        Instant now = clock.instant();
        QuotaResponse quota = quotaService.compute(user, now);
        if (quota.premium()) {
            throw new QuotaException(HttpStatus.FORBIDDEN, QuotaException.NOT_NEEDED,
                    "Premium users have unlimited generations", quota);
        }
        if (quota.rewardedRemainingToday() <= 0) {
            throw new QuotaException(HttpStatus.FORBIDDEN, QuotaException.REWARD_LIMIT,
                    "No more rewarded generations today", quota);
        }
        save(userId, RewardSource.CLIENT, null, now);
        return quotaService.compute(user, now);
    }

    /**
     * A verified AdMob callback. A transaction id already seen is a no-op (DUPLICATE), as are premium users and
     * users at today's cap. The user's row lock also serializes retries of the same callback.
     */
    @Transactional
    public SsvOutcome grantFromSsv(UUID userId, String transactionId) {
        if (userRepository.findById(userId).isEmpty()) {
            return SsvOutcome.UNKNOWN_USER;
        }
        User user = quotaService.lockUser(userId);
        if (rewardRepository.existsByAdTransactionId(transactionId)) {
            return SsvOutcome.DUPLICATE;
        }
        Instant now = clock.instant();
        QuotaResponse quota = quotaService.compute(user, now);
        if (quota.premium()) {
            return SsvOutcome.NOT_NEEDED;
        }
        if (quota.rewardedRemainingToday() <= 0) {
            return SsvOutcome.LIMIT_REACHED;
        }
        save(userId, RewardSource.SSV, transactionId, now);
        return SsvOutcome.GRANTED;
    }

    private void save(UUID userId, RewardSource source, String transactionId, Instant now) {
        rewardRepository.saveAndFlush(RewardGrant.builder()
                .userId(userId)
                .day(QuotaDay.of(now))
                .source(source)
                .adTransactionId(transactionId)
                .createdAt(now)
                .build());
    }
}

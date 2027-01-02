package com.learn.backend.service;

import com.learn.backend.dto.response.QuotaResponse;
import com.learn.backend.entity.User;
import com.learn.backend.exception.ResourceNotFoundException;
import com.learn.backend.quota.QuotaDay;
import com.learn.backend.quota.QuotaSettings;
import com.learn.backend.repository.GenerationTicketRepository;
import com.learn.backend.repository.RewardGrantRepository;
import com.learn.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The free-plan quota maths. A day runs from 00:00 to 00:00 Africa/Accra, and a ticket counts toward the day it was
 * issued in (so one issued at 23:50 and consumed at 00:10 uses yesterday's slot, not today's).
 *
 * used = that day's tickets that are CONSUMED, or ISSUED and not expired; bonus = that day's reward grants;
 * remaining = max(0, dailyLimit + bonus - used), or null (unlimited) for premium users.
 */
@Service
@RequiredArgsConstructor
public class QuotaService {

    private final UserRepository userRepository;
    private final GenerationTicketRepository ticketRepository;
    private final RewardGrantRepository rewardRepository;
    private final QuotaSettings settings;
    private final Clock clock;

    @Transactional(readOnly = true)
    public QuotaResponse getQuota(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        return compute(user, clock.instant());
    }

    QuotaResponse compute(User user, Instant now) {
        LocalDate day = QuotaDay.of(now);
        boolean premium = user.hasEffectivePremium();
        long used = ticketRepository.countUsed(user.getId(), QuotaDay.start(day), QuotaDay.end(day), now);
        long bonus = rewardRepository.countByUserIdAndDay(user.getId(), day);
        int limit = settings.freeDailyGenerations();
        Long remaining = premium ? null : Math.max(0, limit + bonus - used);
        long rewardedRemaining = premium ? 0 : Math.max(0, settings.maxRewardedPerDay() - bonus);
        return new QuotaResponse(premium, limit, used, bonus, remaining, rewardedRemaining, QuotaDay.end(day));
    }

    /**
     * Locks the user's row until the transaction ends. Everything that takes a quota slot or adds a grant does this
     * first, so concurrent requests for the same user are counted one after the other.
     */
    User lockUser(UUID userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
    }
}

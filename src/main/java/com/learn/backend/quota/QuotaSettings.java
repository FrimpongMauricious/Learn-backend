package com.learn.backend.quota;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Free-plan limits, from application.properties (env overrides FREE_DAILY_GENERATIONS etc.). */
@Component
public class QuotaSettings {

    private final int freeDailyGenerations;
    private final int maxRewardedPerDay;
    private final Duration ticketTtl;
    private final boolean allowClientReward;

    public QuotaSettings(@Value("${quota.free-daily-generations:3}") int freeDailyGenerations,
                         @Value("${quota.max-rewarded-per-day:3}") int maxRewardedPerDay,
                         @Value("${quota.ticket-ttl-minutes:30}") int ticketTtlMinutes,
                         @Value("${rewards.allow-client:false}") boolean allowClientReward) {
        if (freeDailyGenerations < 0 || maxRewardedPerDay < 0 || ticketTtlMinutes <= 0) {
            throw new IllegalStateException("Quota settings must be non-negative and the ticket TTL positive: "
                    + "FREE_DAILY_GENERATIONS=" + freeDailyGenerations + ", MAX_REWARDED_PER_DAY="
                    + maxRewardedPerDay + ", TICKET_TTL_MINUTES=" + ticketTtlMinutes);
        }
        this.freeDailyGenerations = freeDailyGenerations;
        this.maxRewardedPerDay = maxRewardedPerDay;
        this.ticketTtl = Duration.ofMinutes(ticketTtlMinutes);
        this.allowClientReward = allowClientReward;
    }

    public int freeDailyGenerations() {
        return freeDailyGenerations;
    }

    public int maxRewardedPerDay() {
        return maxRewardedPerDay;
    }

    public Duration ticketTtl() {
        return ticketTtl;
    }

    /** POST /api/rewards/claim (the app's word that an ad was watched). Development only. */
    public boolean allowClientReward() {
        return allowClientReward;
    }
}

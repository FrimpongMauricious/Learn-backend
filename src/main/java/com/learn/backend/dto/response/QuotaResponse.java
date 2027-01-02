package com.learn.backend.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * The caller's generation quota for the current day (Africa/Accra).
 *
 * @param premium                effective premium (store purchase or granted)
 * @param dailyLimit             free generations per day (the setting; not applied to premium users)
 * @param used                   today's tickets that are CONSUMED, or ISSUED and not expired
 * @param bonus                  rewarded-ad grants today
 * @param remaining              max(0, dailyLimit + bonus - used); null (unlimited) for premium
 * @param rewardedRemainingToday rewarded ads that can still earn a generation today; 0 for premium
 * @param resetsAt               the next 00:00 Africa/Accra
 */
public record QuotaResponse(
        boolean premium,
        int dailyLimit,
        long used,
        long bonus,
        @JsonInclude(JsonInclude.Include.ALWAYS) Long remaining,
        long rewardedRemainingToday,
        Instant resetsAt) {
}

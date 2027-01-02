package com.learn.backend.quota;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** The quota day: it starts at 00:00 Africa/Accra (UTC+0, no daylight saving). */
public final class QuotaDay {

    public static final ZoneId ZONE = ZoneId.of("Africa/Accra");

    private QuotaDay() {
    }

    public static LocalDate of(Instant instant) {
        return LocalDate.ofInstant(instant, ZONE);
    }

    public static Instant start(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    /** When {@code day}'s quota resets: the start of the next day. */
    public static Instant end(LocalDate day) {
        return start(day.plusDays(1));
    }
}

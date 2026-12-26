package com.learn.backend.service;

import com.learn.backend.battle.BattleEngine;
import com.learn.backend.battle.BattleFeature;
import com.learn.backend.battle.BattlePayloads;
import com.learn.backend.battle.BattleRules;
import com.learn.backend.battle.rtdb.RtdbWriter;
import com.learn.backend.entity.Battle;
import com.learn.backend.enums.BattleStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.learn.backend.repository.BattleRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Startup recovery and periodic cleanup for battles.
 *
 * Game timers are in-memory, so a restart loses every running game: on startup, ACTIVE battles are marked
 * CANCELLED. (Running more than one backend instance would need a shared scheduler; see GameScheduler.)
 */
@Component
@Order(1) // after SchemaFixups, which makes CANCELLED a valid status
public class BattleMaintenance implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BattleMaintenance.class);

    private final BattleRepository battleRepository;
    private final BattleEngine engine;
    private final RtdbWriter rtdb;
    private final BattleFeature feature;
    private final TransactionTemplate tx;
    private final Clock clock;

    public BattleMaintenance(BattleRepository battleRepository, BattleEngine engine, RtdbWriter rtdb,
                             BattleFeature feature, TransactionTemplate tx, Clock clock) {
        this.battleRepository = battleRepository;
        this.engine = engine;
        this.rtdb = rtdb;
        this.feature = feature;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        Instant now = clock.instant();
        List<UUID> interrupted = tx.execute(status -> cancel(battleRepository.findByStatus(BattleStatus.ACTIVE), now));
        if (interrupted != null && !interrupted.isEmpty()) {
            log.warn("Cancelled {} battle(s) that were ACTIVE when the server stopped", interrupted.size());
            interrupted.forEach(this::announceCancelled);
        }
        if (!feature.isEnabled()) {
            return;
        }
        // Timers for RTDB cleanup were lost too; re-schedule for recently ended battles.
        List<Battle> recent = battleRepository.findByEndedAtAfter(now.minus(Duration.ofDays(1)));
        for (Battle b : recent) {
            long due = b.getEndedAt().toEpochMilli() + BattleRules.RTDB_CLEANUP_DELAY_MS - now.toEpochMilli();
            engine.scheduleRtdbCleanup(b.getId(), Math.max(0, due));
        }
    }

    /** Cancels WAITING battles nobody started within 30 minutes. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void cancelStaleLobbies() {
        Instant now = clock.instant();
        Instant cutoff = now.minusMillis(BattleRules.WAITING_TIMEOUT_MS);
        List<UUID> stale = tx.execute(status ->
                cancel(battleRepository.findByStatusAndCreatedAtBefore(BattleStatus.WAITING, cutoff), now));
        if (stale != null && !stale.isEmpty()) {
            log.info("Cancelled {} lobby(ies) left waiting for over 30 minutes", stale.size());
            stale.forEach(this::announceCancelled);
        }
    }

    private static List<UUID> cancel(List<Battle> battles, Instant now) {
        for (Battle b : battles) {
            b.setStatus(BattleStatus.CANCELLED);
            b.setEndedAt(now);
        }
        return battles.stream().map(Battle::getId).toList();
    }

    private void announceCancelled(UUID battleId) {
        if (!feature.isEnabled()) {
            return;
        }
        rtdb.update(BattlePayloads.battlePath(battleId), Map.of("meta/status", "cancelled"));
        engine.scheduleRtdbCleanup(battleId, BattleRules.RTDB_CLEANUP_DELAY_MS);
    }
}

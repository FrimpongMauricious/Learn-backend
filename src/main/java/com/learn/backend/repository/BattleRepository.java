package com.learn.backend.repository;

import com.learn.backend.entity.Battle;
import com.learn.backend.enums.BattleStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BattleRepository extends JpaRepository<Battle, UUID> {

    @Modifying
    @Query("delete from Battle b where b.deck.id = :deckId")
    int deleteByDeckId(@Param("deckId") UUID deckId);

    /** Row lock so concurrent joins/leaves/starts on one battle are serialised. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Battle b where b.id = :id")
    Optional<Battle> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByJoinCodeAndStatusIn(String joinCode, Collection<BattleStatus> statuses);

    Optional<Battle> findFirstByJoinCodeAndStatusInOrderByCreatedAtDesc(String joinCode,
                                                                        Collection<BattleStatus> statuses);

    boolean existsByDeckIdAndStatusIn(UUID deckId, Collection<BattleStatus> statuses);

    List<Battle> findByStatus(BattleStatus status);

    List<Battle> findByStatusAndCreatedAtBefore(BattleStatus status, Instant cutoff);

    List<Battle> findByEndedAtAfter(Instant since);
}

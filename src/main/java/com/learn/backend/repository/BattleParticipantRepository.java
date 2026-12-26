package com.learn.backend.repository;

import com.learn.backend.entity.BattleParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BattleParticipantRepository extends JpaRepository<BattleParticipant, UUID> {

    List<BattleParticipant> findByBattleId(UUID battleId);

    @Query("select bp from BattleParticipant bp join fetch bp.user where bp.battle.id = :battleId order by bp.seat")
    List<BattleParticipant> findWithUserByBattleId(@Param("battleId") UUID battleId);

    Optional<BattleParticipant> findByBattleIdAndUserId(UUID battleId, UUID userId);

    boolean existsByBattleIdAndUserId(UUID battleId, UUID userId);

    /** Deletes participants of every battle played on the given deck. */
    @Modifying
    @Query("delete from BattleParticipant bp where bp.battle.id in "
            + "(select b.id from Battle b where b.deck.id = :deckId)")
    int deleteByBattleDeckId(@Param("deckId") UUID deckId);
}

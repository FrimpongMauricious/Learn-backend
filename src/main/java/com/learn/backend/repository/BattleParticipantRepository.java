package com.learn.backend.repository;

import com.learn.backend.entity.BattleParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface BattleParticipantRepository extends JpaRepository<BattleParticipant, UUID> {

    List<BattleParticipant> findByBattleId(UUID battleId);

    /** Deletes participants of every battle played on the given deck. */
    @Modifying
    @Query("delete from BattleParticipant bp where bp.battle.id in "
            + "(select b.id from Battle b where b.deck.id = :deckId)")
    int deleteByBattleDeckId(@Param("deckId") UUID deckId);
}

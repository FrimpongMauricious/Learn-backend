package com.learn.backend.repository;

import com.learn.backend.entity.Battle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface BattleRepository extends JpaRepository<Battle, UUID> {

    @Modifying
    @Query("delete from Battle b where b.deck.id = :deckId")
    int deleteByDeckId(@Param("deckId") UUID deckId);
}

package com.learn.backend.repository;

import com.learn.backend.entity.QuizAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface QuizAttemptRepository extends JpaRepository<QuizAttempt, UUID> {

    List<QuizAttempt> findByUserIdOrderByCompletedAtDesc(UUID userId);

    @Modifying
    @Query("delete from QuizAttempt qa where qa.deck.id = :deckId")
    int deleteByDeckId(@Param("deckId") UUID deckId);
}

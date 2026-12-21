package com.learn.backend.repository;

import com.learn.backend.entity.Question;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface QuestionRepository extends JpaRepository<Question, UUID> {

    List<Question> findByDeckId(UUID deckId);

    long countByDeckId(UUID deckId);

    @Modifying
    @Query("delete from Question q where q.deck.id = :deckId")
    int deleteByDeckId(@Param("deckId") UUID deckId);
}

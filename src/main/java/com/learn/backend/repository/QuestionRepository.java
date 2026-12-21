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

    /** Question counts for every deck owned by the user, in one grouped query. Decks with no questions are absent. */
    @Query("select new com.learn.backend.repository.DeckQuestionCount(q.deck.id, count(q)) "
            + "from Question q where q.deck.owner.id = :ownerId group by q.deck.id")
    List<DeckQuestionCount> countByDeckOwnerId(@Param("ownerId") UUID ownerId);

    @Modifying
    @Query("delete from Question q where q.deck.id = :deckId")
    int deleteByDeckId(@Param("deckId") UUID deckId);
}

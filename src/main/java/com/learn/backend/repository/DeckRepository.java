package com.learn.backend.repository;

import com.learn.backend.entity.Deck;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeckRepository extends JpaRepository<Deck, UUID> {

    // Projection queries below never select parsed_content. (@Basic(fetch = LAZY) would not help:
    // Hibernate ignores it for basic columns unless bytecode enhancement is enabled, which it isn't.)
    String SUMMARY_SELECT = "select new com.learn.backend.repository.DeckSummary("
            + "d.id, d.title, d.subject, d.level, d.sourceFileRef, d.owner.id, "
            + "case when d.parsedContent is not null then true else false end, d.createdAt) from Deck d ";

    @Query(SUMMARY_SELECT + "where d.owner.id = :ownerId order by d.createdAt desc")
    List<DeckSummary> findSummariesByOwnerId(@Param("ownerId") UUID ownerId);

    @Query(SUMMARY_SELECT + "where d.id = :id")
    Optional<DeckSummary> findSummaryById(@Param("id") UUID id);

    @Query("select d.owner.id from Deck d where d.id = :id")
    Optional<UUID> findOwnerIdById(@Param("id") UUID id);
}

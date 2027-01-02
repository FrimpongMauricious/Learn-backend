package com.learn.backend.repository;

import com.learn.backend.entity.GenerationTicket;
import com.learn.backend.enums.TicketStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface GenerationTicketRepository extends JpaRepository<GenerationTicket, UUID> {

    /** Loads the ticket with a row lock, so a release and a consume of the same ticket can't both succeed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from GenerationTicket t where t.id = :id")
    Optional<GenerationTicket> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Tickets holding a slot on the day [dayStart, dayEnd): created that day and either CONSUMED, or ISSUED and not
     * expired at {@code now} (so an expired ticket gives its slot back even before the cleanup job marks it).
     */
    @Query("select count(t) from GenerationTicket t where t.userId = :userId "
            + "and t.createdAt >= :dayStart and t.createdAt < :dayEnd "
            + "and (t.status = com.learn.backend.enums.TicketStatus.CONSUMED "
            + "or (t.status = com.learn.backend.enums.TicketStatus.ISSUED and t.expiresAt > :now))")
    long countUsed(@Param("userId") UUID userId, @Param("dayStart") Instant dayStart,
                   @Param("dayEnd") Instant dayEnd, @Param("now") Instant now);

    /** Marks ISSUED tickets whose expiry has passed as EXPIRED. Returns the number changed. */
    @Modifying
    @Query("update GenerationTicket t set t.status = :expired where t.status = :issued and t.expiresAt <= :now")
    int expireIssuedBefore(@Param("now") Instant now, @Param("issued") TicketStatus issued,
                           @Param("expired") TicketStatus expired);
}

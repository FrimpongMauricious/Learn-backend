package com.learn.backend.entity;

import com.learn.backend.enums.BattleStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "battles", indexes = @Index(name = "idx_battles_join_code", columnList = "join_code"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Battle {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deck_id", nullable = false)
    private Deck deck;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "host_id", nullable = false)
    private User host;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private BattleStatus status = BattleStatus.WAITING;

    /**
     * 5-character code players type to join. Unique among non-finished (WAITING/ACTIVE) battles, enforced by the
     * service when generating it; finished battles may reuse old codes.
     */
    @Column(name = "join_code", length = 5)
    private String joinCode;

    @Column(name = "question_count")
    private Integer questionCount;

    @Column(name = "seconds_per_question")
    private Integer secondsPerQuestion;

    /** JSON array of the chosen question ids, in play order. */
    @Column(name = "question_ids_json", columnDefinition = "TEXT")
    private String questionIdsJson;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant startedAt;

    /** When the battle finished or was cancelled. */
    private Instant endedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}

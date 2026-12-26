package com.learn.backend.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "battle_participants",
        uniqueConstraints = @UniqueConstraint(name = "uk_battle_participant_battle_user",
                columnNames = {"battle_id", "user_id"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BattleParticipant {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "battle_id", nullable = false)
    private Battle battle;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Lobby seat 0-5 (host is 0); stable while the battle exists. */
    private Integer seat;

    @Column(nullable = false)
    private int finalScore;

    /** 0 until the battle finishes. */
    @Column(nullable = false)
    private int rank;

    private Instant joinedAt;

    private Integer correctCount;

    private Integer bestStreak;

    /** Average answer time over answered questions; null if they answered none. */
    private Integer avgAnswerMs;

    /** Set if they left an ACTIVE battle. */
    private Instant leftAt;

    /** Per-question answers with the question text and correct answer, for "Review answers". */
    @Column(name = "answers_json", columnDefinition = "TEXT")
    private String answersJson;
}

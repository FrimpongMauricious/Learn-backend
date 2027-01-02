package com.learn.backend.entity;

import com.learn.backend.enums.RewardSource;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One extra generation earned by watching a rewarded ad, for one quota day (Africa/Accra). */
@Entity
@Table(name = "reward_grants", indexes = {
        @Index(name = "idx_reward_grants_user_day", columnList = "user_id, day")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RewardGrant {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private LocalDate day;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RewardSource source;

    /** AdMob's transaction_id for SSV grants; unique so a retried callback can't grant twice. */
    @Column(name = "ad_transaction_id", unique = true)
    private String adTransactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}

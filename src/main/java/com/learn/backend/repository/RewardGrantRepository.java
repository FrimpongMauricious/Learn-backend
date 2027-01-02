package com.learn.backend.repository;

import com.learn.backend.entity.RewardGrant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.UUID;

public interface RewardGrantRepository extends JpaRepository<RewardGrant, UUID> {

    long countByUserIdAndDay(UUID userId, LocalDate day);

    boolean existsByAdTransactionId(String adTransactionId);
}

package com.learn.backend.repository;

import com.learn.backend.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByUsername(String username);

    /**
     * Loads the user with a row lock (SELECT ... FOR UPDATE) held until the transaction ends. The quota code takes
     * it before counting, so two requests for the same user's last slot run one after the other, also across
     * backend instances.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    /** Sets premium_granted for the email (case-insensitive) if not already set. Returns the rows changed. */
    @Modifying
    @Query("update User u set u.premiumGranted = true where lower(u.email) = lower(:email) and u.premiumGranted = false")
    int grantPremiumByEmail(@Param("email") String email);
}

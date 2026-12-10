package com.fashionapp.domain.user;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByProviderAndProviderId(User.AuthProvider provider, String providerId);

    Optional<User> findByLoginId(String loginId);

    boolean existsByLoginId(String loginId);

    /** FR-38: the local account a verified email is linked to (email is stored lower-case). */
    default Optional<User> findLocalByVerifiedEmail(String email) {
        return findByProviderAndVerifiedEmail(User.AuthProvider.local, email);
    }

    @Query("SELECT u FROM User u WHERE u.provider = :provider "
            + "AND u.emailVerifiedAt IS NOT NULL AND lower(u.email) = lower(:email)")
    Optional<User> findByProviderAndVerifiedEmail(@Param("provider") User.AuthProvider provider, @Param("email") String email);

    /** FR-32: locks the user row for the rest of the transaction so per-user one-time work runs once at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") UUID userId);

    /** FR-29: records the day a revived piece was shown, touching only that column. */
    @Transactional
    @Modifying
    @Query("UPDATE User u SET u.lastRevivedOn = :day WHERE u.id = :userId")
    int markRevived(@Param("userId") UUID userId, @Param("day") LocalDate day);
}

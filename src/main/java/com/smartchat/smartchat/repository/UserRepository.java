package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    Optional<User> findByUsername(String username);
    Optional<User> findByGoogleSubject(String googleSubject);

    /** The AI assistant's account (seeded by the migrations). */
    Optional<User> findFirstByBotTrueOrderByIdAsc();

    /** Locks the user's row while a payment extends their Premium, so two payments can't overwrite each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findForUpdateById(@Param("id") Long id);

    /** Keeps the stored tier in line once Premium runs out (reads already check premiumUntil). */
    default int downgradeExpiredPremium(LocalDateTime now) {
        return setTierWhereExpired(User.UserTier.FREE, User.UserTier.PREMIUM, now);
    }

    @Modifying
    @Query("UPDATE User u SET u.tier = :newTier WHERE u.tier = :oldTier "
            + "AND (u.premiumUntil IS NULL OR u.premiumUntil <= :now)")
    int setTierWhereExpired(@Param("newTier") User.UserTier newTier,
                            @Param("oldTier") User.UserTier oldTier,
                            @Param("now") LocalDateTime now);
    boolean existsByEmail(String email);
    boolean existsByUsername(String username);
    List<User> findByEmailIn(Collection<String> emails);

    List<User> findTop11ByUsernameContainingIgnoreCaseOrderByUsernameAsc(String fragment);
}
package com.careerforge.backend.Repository;

import com.careerforge.backend.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, String> {
    void deleteByUserId(Long userId);
    int deleteByExpiresAtBefore(Instant instant);
    Optional<PasswordResetToken> findTopByUserIdOrderByCreatedAtDesc(Long userId);
}

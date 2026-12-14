package com.careerforge.backend.service;

import com.careerforge.backend.Repository.PasswordResetTokenRepository;
import com.careerforge.backend.Repository.UserRepository;
import com.careerforge.backend.entity.PasswordResetToken;
import com.careerforge.backend.entity.User;
import com.careerforge.backend.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class PasswordResetService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(30);
    private static final Duration RESEND_COOLDOWN = Duration.ofMinutes(1);

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JavaMailSender mailSender;
    private final String mailHost;
    private final String mailFrom;
    private final String frontendUrl;

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                PasswordEncoder passwordEncoder,
                                JavaMailSender mailSender,
                                @Value("${spring.mail.host:}") String mailHost,
                                @Value("${app.mail.from:}") String mailFrom,
                                @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailSender = mailSender;
        this.mailHost = mailHost;
        this.mailFrom = mailFrom;
        this.frontendUrl = frontendUrl;
    }

    @Transactional
    public void requestReset(String email) {
        if (mailHost.isBlank() || mailFrom.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Password reset email is not configured. Set MAIL_HOST and MAIL_FROM in the backend environment.");
        }

        User user = userRepository.findByEmailIgnoreCase(email.trim()).orElse(null);
        if (user == null || !user.isEnabled()) return;

        Instant now = Instant.now();
        if (tokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId())
                .filter(previous -> previous.getCreatedAt().isAfter(now.minus(RESEND_COOLDOWN)))
                .isPresent()) {
            return;
        }

        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        tokenRepository.deleteByUserId(user.getId());
        tokenRepository.save(new PasswordResetToken(
                hash(token), user.getId(), now.plus(TOKEN_LIFETIME), now));

        String resetUrl = frontendUrl.replaceAll("/+$", "") + "/?resetToken=" + token;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(user.getEmail());
        message.setSubject("Reset your CareerForge password");
        message.setText("A password reset was requested for your CareerForge account.\n\n"
                + "Use this link within 30 minutes to set a new password:\n" + resetUrl
                + "\n\nIf you did not request this, you can ignore this email.");
        try {
            mailSender.send(message);
        } catch (MailException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The password reset email could not be sent. Please try again later.");
        }
    }

    @Transactional
    public void confirmReset(String rawToken, String newPassword) {
        PasswordResetToken token = tokenRepository.findById(hash(rawToken))
                .filter(saved -> saved.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(this::invalidToken);
        User user = userRepository.findById(token.getUserId())
                .filter(User::isEnabled)
                .orElseThrow(this::invalidToken);

        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "The new password must be different from the current password.");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setPasswordChangedAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        userRepository.save(user);
        tokenRepository.deleteByUserId(user.getId());
    }

    private ApiException invalidToken() {
        return new ApiException(HttpStatus.BAD_REQUEST,
                "This password reset link is invalid or expired. Request a new one.");
    }

    private String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}

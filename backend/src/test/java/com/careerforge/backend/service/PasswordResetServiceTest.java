package com.careerforge.backend.service;

import com.careerforge.backend.Repository.PasswordResetTokenRepository;
import com.careerforge.backend.Repository.UserRepository;
import com.careerforge.backend.entity.PasswordResetToken;
import com.careerforge.backend.entity.Role;
import com.careerforge.backend.entity.User;
import com.careerforge.backend.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {
    @Mock private UserRepository userRepository;
    @Mock private PasswordResetTokenRepository tokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JavaMailSender mailSender;

    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(userRepository, tokenRepository, passwordEncoder, mailSender,
                "smtp.example.com", "noreply@example.com", "http://localhost:5173");
    }

    @Test
    void resetChangesPasswordAndInvalidatesResetLinks() {
        Instant now = Instant.now();
        PasswordResetToken token = new PasswordResetToken("stored-hash", 12L, now.plusSeconds(60), now);
        User user = new User("Test Student", "student@example.com", "old-hash", Role.STUDENT);
        when(tokenRepository.findById(anyString())).thenReturn(Optional.of(token));
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("new-pass123", "old-hash")).thenReturn(false);
        when(passwordEncoder.encode("new-pass123")).thenReturn("new-hash");

        service.confirmReset("raw-token", "new-pass123");

        assertEquals("new-hash", user.getPasswordHash());
        assertNotNull(user.getPasswordChangedAt());
        verify(tokenRepository).deleteByUserId(12L);
    }

    @Test
    void expiredResetLinkIsRejected() {
        Instant now = Instant.now();
        when(tokenRepository.findById(anyString())).thenReturn(Optional.of(
                new PasswordResetToken("stored-hash", 12L, now.minusSeconds(1), now.minusSeconds(61))));

        assertThrows(ApiException.class, () -> service.confirmReset("raw-token", "new-pass123"));
        verify(userRepository, never()).findById(12L);
    }

    @Test
    void unknownEmailDoesNotCreateResetToken() {
        when(userRepository.findByEmailIgnoreCase("unknown@example.com")).thenReturn(Optional.empty());

        service.requestReset("unknown@example.com");

        verify(tokenRepository, never()).save(org.mockito.ArgumentMatchers.any(PasswordResetToken.class));
    }
}

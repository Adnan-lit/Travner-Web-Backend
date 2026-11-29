package org.adnan.travner.service;

import org.adnan.travner.entry.AccountToken;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.AccountTokenRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.util.TokenHasher;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountRecoveryServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private AccountTokenRepository tokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthService authService;
    @Mock
    private EmailService emailService;

    @InjectMocks
    private AccountRecoveryService service;

    private UserEntry user;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "frontendUrl", "https://travner.example");
        user = UserEntry.builder()
                .id(new ObjectId())
                .userName("alice")
                .email("alice@example.com")
                .firstName("Alice")
                .password("old-hash")
                .active(true)
                .build();
    }

    @Test
    void passwordResetForUnknownEmailIsSilent() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(null);

        service.requestPasswordReset("Nobody@Example.com");

        verifyNoInteractions(tokenRepository, emailService);
    }

    @Test
    void passwordResetForInactiveUserIsSilent() {
        user.setActive(false);
        when(userRepository.findByEmail("alice@example.com")).thenReturn(user);

        service.requestPasswordReset("alice@example.com");

        verifyNoInteractions(tokenRepository, emailService);
    }

    @Test
    void passwordResetStoresOnlyTheHashAndMailsTheRawToken() {
        when(userRepository.findByEmail("alice@example.com")).thenReturn(user);

        service.requestPasswordReset("alice@example.com");

        String userId = user.getId().toHexString();
        verify(tokenRepository).deleteByUserIdAndPurpose(userId, AccountToken.Purpose.PASSWORD_RESET);
        ArgumentCaptor<AccountToken> saved = ArgumentCaptor.forClass(AccountToken.class);
        verify(tokenRepository).save(saved.capture());
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq("alice@example.com"), eq("Alice"), link.capture());

        assertThat(link.getValue()).startsWith("https://travner.example/reset-password?token=");
        String rawToken = UriComponentsBuilder.fromUriString(link.getValue()).build()
                .getQueryParams().getFirst("token");
        AccountToken token = saved.getValue();
        assertThat(token.getTokenHash()).isEqualTo(TokenHasher.sha256(rawToken)).isNotEqualTo(rawToken);
        assertThat(token.getUserId()).isEqualTo(userId);
        assertThat(token.getExpiresAt()).isBetween(Instant.now().plusSeconds(29 * 60), Instant.now().plusSeconds(31 * 60));
    }

    @Test
    void resetPasswordUpdatesHashVerifiesEmailAndRevokesSessions() {
        stubToken("raw", AccountToken.Purpose.PASSWORD_RESET, Instant.now().plusSeconds(600));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("new-password")).thenReturn("new-hash");

        service.resetPassword("raw", "new-password");

        assertThat(user.getPassword()).isEqualTo("new-hash");
        assertThat(user.isEmailVerified()).isTrue();
        verify(userRepository).save(user);
        verify(authService).revokeAllForUser(user.getId().toHexString());
    }

    @Test
    void resetPasswordRejectsExpiredToken() {
        stubToken("raw", AccountToken.Purpose.PASSWORD_RESET, Instant.now().minusSeconds(1));

        assertThatThrownBy(() -> service.resetPassword("raw", "new-password"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(AccountRecoveryService.INVALID_LINK);
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPasswordRejectsAVerificationToken() {
        stubToken("raw", AccountToken.Purpose.EMAIL_VERIFICATION, Instant.now().plusSeconds(600));

        assertThatThrownBy(() -> service.resetPassword("raw", "new-password"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(authService, never()).revokeAllForUser(anyString());
    }

    @Test
    void resetPasswordRejectsUnknownOrReusedToken() {
        when(tokenRepository.deleteByTokenHash(TokenHasher.sha256("used"))).thenReturn(null);

        assertThatThrownBy(() -> service.resetPassword("used", "new-password"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void weakPasswordIsRejectedWithoutBurningTheToken() {
        assertThatThrownBy(() -> service.resetPassword("raw", "short"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(tokenRepository);
    }

    @Test
    void verifyEmailMarksTheUserVerified() {
        stubToken("raw", AccountToken.Purpose.EMAIL_VERIFICATION, Instant.now().plusSeconds(600));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        service.verifyEmail("raw");

        assertThat(user.isEmailVerified()).isTrue();
        verify(userRepository).save(user);
    }

    @Test
    void sendVerificationSkipsAlreadyVerifiedUsers() {
        user.setEmailVerified(true);

        service.sendVerification(user);

        verifyNoInteractions(tokenRepository, emailService);
    }

    @Test
    void sendVerificationMailsALinkToTheVerifyPage() {
        service.sendVerification(user);

        verify(tokenRepository).deleteByUserIdAndPurpose(user.getId().toHexString(), AccountToken.Purpose.EMAIL_VERIFICATION);
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationEmail(eq("alice@example.com"), eq("Alice"), link.capture());
        assertThat(link.getValue()).startsWith("https://travner.example/verify-email?token=");
    }

    private void stubToken(String raw, AccountToken.Purpose purpose, Instant expiresAt) {
        when(tokenRepository.deleteByTokenHash(TokenHasher.sha256(raw))).thenReturn(AccountToken.builder()
                .tokenHash(TokenHasher.sha256(raw))
                .userId(user.getId().toHexString())
                .purpose(purpose)
                .expiresAt(expiresAt)
                .build());
    }
}

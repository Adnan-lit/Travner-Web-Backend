package org.adnan.travner.service;

import lombok.RequiredArgsConstructor;
import org.adnan.travner.entry.AccountToken;
import org.adnan.travner.entry.UserEntry;
import org.adnan.travner.repository.AccountTokenRepository;
import org.adnan.travner.repository.UserRepository;
import org.adnan.travner.util.IdentityNormalizer;
import org.adnan.travner.util.TokenHasher;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.Instant;

/**
 * Email verification and password reset via single-use links. Tokens are
 * stored hashed, consumed atomically, and a new link invalidates older ones.
 */
@Service
@RequiredArgsConstructor
public class AccountRecoveryService {

    static final Duration VERIFICATION_TTL = Duration.ofHours(24);
    static final Duration RESET_TTL = Duration.ofMinutes(30);
    /** Matches the signup rule on {@link UserEntry#getPassword()}. */
    static final int MIN_PASSWORD_LENGTH = 6;
    static final int MAX_PASSWORD_LENGTH = 128;
    static final String INVALID_LINK = "This link is invalid or has expired";

    private final UserRepository userRepository;
    private final AccountTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final EmailService emailService;

    @Value("${app.frontend-url:http://localhost:4200}")
    private String frontendUrl;

    /** Mails a verification link unless the address is already verified. */
    public void sendVerification(UserEntry user) {
        if (user == null || user.getId() == null || user.isEmailVerified()
                || user.getEmail() == null || user.getEmail().isBlank()) {
            return;
        }
        String rawToken = issue(user, AccountToken.Purpose.EMAIL_VERIFICATION, VERIFICATION_TTL);
        emailService.sendVerificationEmail(user.getEmail(), user.getFirstName(), link("/verify-email", rawToken));
    }

    public void sendVerification(String userId) {
        sendVerification(findUser(userId));
    }

    public void verifyEmail(String rawToken) {
        AccountToken token = consume(rawToken, AccountToken.Purpose.EMAIL_VERIFICATION);
        UserEntry user = findUser(token.getUserId());
        if (user == null) {
            throw new IllegalArgumentException(INVALID_LINK);
        }
        if (!user.isEmailVerified()) {
            user.setEmailVerified(true);
            userRepository.save(user);
        }
    }

    /** Silent for unknown or inactive addresses so callers can't probe for accounts. */
    public void requestPasswordReset(String email) {
        String normalized = IdentityNormalizer.normalizeEmail(email);
        if (normalized == null || normalized.isBlank()) {
            return;
        }
        UserEntry user = userRepository.findByEmail(normalized);
        if (user == null || !user.isActive()) {
            return;
        }
        String rawToken = issue(user, AccountToken.Purpose.PASSWORD_RESET, RESET_TTL);
        emailService.sendPasswordResetEmail(user.getEmail(), user.getFirstName(), link("/reset-password", rawToken));
    }

    /** Sets a new password and signs the user out everywhere. */
    public void resetPassword(String rawToken, String newPassword) {
        // Validate first so a rejected password doesn't burn the link.
        if (newPassword == null || newPassword.length() < MIN_PASSWORD_LENGTH
                || newPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be between " + MIN_PASSWORD_LENGTH
                    + " and " + MAX_PASSWORD_LENGTH + " characters");
        }
        AccountToken token = consume(rawToken, AccountToken.Purpose.PASSWORD_RESET);
        UserEntry user = findUser(token.getUserId());
        if (user == null || !user.isActive()) {
            throw new IllegalArgumentException(INVALID_LINK);
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        // Following the mailed link proves control of the address.
        user.setEmailVerified(true);
        userRepository.save(user);
        authService.revokeAllForUser(token.getUserId());
    }

    private String issue(UserEntry user, AccountToken.Purpose purpose, Duration ttl) {
        String userId = user.getId().toHexString();
        tokenRepository.deleteByUserIdAndPurpose(userId, purpose);
        String rawToken = TokenHasher.newToken();
        Instant now = Instant.now();
        tokenRepository.save(AccountToken.builder()
                .tokenHash(TokenHasher.sha256(rawToken))
                .userId(userId)
                .purpose(purpose)
                .createdAt(now)
                .expiresAt(now.plus(ttl))
                .build());
        return rawToken;
    }

    /** Atomically removes the token (find-and-delete) so it can be used once. */
    private AccountToken consume(String rawToken, AccountToken.Purpose purpose) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException(INVALID_LINK);
        }
        AccountToken token = tokenRepository.deleteByTokenHash(TokenHasher.sha256(rawToken));
        if (token == null || token.getPurpose() != purpose
                || token.getExpiresAt() == null || token.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException(INVALID_LINK);
        }
        return token;
    }

    private UserEntry findUser(String userId) {
        if (userId == null || !ObjectId.isValid(userId)) {
            return null;
        }
        return userRepository.findById(new ObjectId(userId)).orElse(null);
    }

    private String link(String path, String rawToken) {
        return UriComponentsBuilder.fromUriString(frontendUrl)
                .path(path)
                .queryParam("token", rawToken)
                .build()
                .toUriString();
    }
}

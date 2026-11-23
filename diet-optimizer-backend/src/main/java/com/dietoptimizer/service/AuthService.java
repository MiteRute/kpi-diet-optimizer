package com.dietoptimizer.service;

import com.dietoptimizer.config.ApiException;
import com.dietoptimizer.dto.auth.*;
import com.dietoptimizer.model.EmailVerificationCode;
import com.dietoptimizer.model.User;
import com.dietoptimizer.model.enums.Role;
import com.dietoptimizer.repository.EmailVerificationCodeRepository;
import com.dietoptimizer.repository.UserRepository;
import com.dietoptimizer.security.GoogleTokenVerifier;
import com.dietoptimizer.security.GoogleTokenVerifier.GoogleUserClaims;
import com.dietoptimizer.security.JwtService;
import com.dietoptimizer.security.TokenHashUtil;
import com.dietoptimizer.service.RefreshTokenService.RotatedSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AuthService {

    public static final int CODE_TTL_MINUTES = 10;
    public static final int MAX_VERIFICATION_ATTEMPTS = 5;
    public static final int RESEND_COOLDOWN_SECONDS = 60;
    public static final int VERIFICATION_LOCKOUT_SECONDS = 180;
    public static final String ERROR_CODE_EMAIL_NOT_VERIFIED = "EMAIL_NOT_VERIFIED";
    public static final String ERROR_CODE_VERIFICATION_LOCKED = "VERIFICATION_LOCKED";

    private final UserRepository userRepository;
    private final EmailVerificationCodeRepository verificationCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final EmailService emailService;
    private final GoogleTokenVerifier googleTokenVerifier;

    @Transactional(noRollbackFor = {ApiException.class, ResponseStatusException.class})
    public RegisterResponse register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        Optional<User> existingOpt = userRepository.findByEmailIgnoreCase(normalizedEmail);

        if (existingOpt.isPresent()) {
            User existing = existingOpt.get();
            if (Boolean.TRUE.equals(existing.getEmailVerified())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Користувач із такою електронною поштою вже зареєстрований"
                );
            }
            checkNotLocked(existing);
            existing.setPasswordHash(passwordEncoder.encode(request.password()));
            existing = userRepository.save(existing);

            CodeDispatchResult dispatch = sendCodeRespectingCooldown(existing);
            return new RegisterResponse(true, existing.getEmail(), dispatch.resendCooldownSeconds(), dispatch.codeSent());
        }

        // Do NOT create a dummy nutrition profile for newly registered users —
        // they will configure their own profile on Step 1 of 2 after email verification.
        User user = User.builder()
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .role(Role.USER)
                .emailVerified(false)
                .build();
        user = userRepository.save(user);

        issueAndSendVerificationCode(user);
        return new RegisterResponse(true, user.getEmail(), RESEND_COOLDOWN_SECONDS, true);
    }

    @Transactional(noRollbackFor = {ApiException.class, ResponseStatusException.class})
    public AuthResponse verifyEmail(VerifyEmailRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Невірний або застарілий код підтвердження"
                ));

        if (Boolean.TRUE.equals(user.getEmailVerified())) {
            String accessToken = jwtService.generateToken(user);
            String refreshToken = refreshTokenService.issueRefreshToken(user);
            return AuthResponse.of(accessToken, refreshToken, user);
        }

        checkNotLocked(user);

        EmailVerificationCode verificationCode = verificationCodeRepository
                .findTopByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Код підтвердження не знайдено. Надішліть новий код"
                ));

        if (verificationCode.getExpiresAt().isBefore(Instant.now())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Термін дії коду минув. Надішліть новий код"
            );
        }

        int currentAttempts = verificationCode.getAttemptsCount() != null ? verificationCode.getAttemptsCount() : 0;
        if (currentAttempts >= MAX_VERIFICATION_ATTEMPTS) {
            throw lockUserAndInvalidateCode(user);
        }

        String candidateHash = TokenHashUtil.sha256Hex(request.code().trim());
        if (!TokenHashUtil.constantTimeEquals(candidateHash, verificationCode.getCodeHash())) {
            int nextAttempts = currentAttempts + 1;
            if (nextAttempts >= MAX_VERIFICATION_ATTEMPTS) {
                throw lockUserAndInvalidateCode(user);
            }
            verificationCode.setAttemptsCount(nextAttempts);
            verificationCodeRepository.save(verificationCode);

            int remaining = MAX_VERIFICATION_ATTEMPTS - nextAttempts;
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Невірний код підтвердження. Залишилося спроб: " + remaining
            );
        }

        user.setEmailVerified(true);
        user.setVerificationLockedUntil(null);
        userRepository.save(user);
        verificationCodeRepository.deleteByUserId(user.getId());

        String accessToken = jwtService.generateToken(user);
        String refreshToken = refreshTokenService.issueRefreshToken(user);
        return AuthResponse.of(accessToken, refreshToken, user);
    }

    @Transactional(noRollbackFor = {ApiException.class, ResponseStatusException.class})
    public RegisterResponse resendCode(ResendCodeRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Користувача з такою електронною поштою не знайдено"
                ));

        if (Boolean.TRUE.equals(user.getEmailVerified())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Електронну пошту вже підтверджено"
            );
        }

        checkNotLocked(user);

        Optional<EmailVerificationCode> latestOpt = verificationCodeRepository
                .findTopByUserIdOrderByCreatedAtDesc(user.getId());
        if (latestOpt.isPresent()) {
            long elapsedSec = Duration.between(latestOpt.get().getCreatedAt(), Instant.now()).getSeconds();
            if (elapsedSec < RESEND_COOLDOWN_SECONDS) {
                int remainingSec = (int) Math.max(1L, RESEND_COOLDOWN_SECONDS - Math.max(0L, elapsedSec));
                throw new ApiException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "RESEND_COOLDOWN",
                        "Повторно надіслати код можна через " + remainingSec + " с",
                        Map.of("resendCooldownSeconds", remainingSec)
                );
            }
        }

        issueAndSendVerificationCode(user);
        return new RegisterResponse(true, user.getEmail(), RESEND_COOLDOWN_SECONDS, true);
    }

    @Transactional(noRollbackFor = {ApiException.class, ResponseStatusException.class})
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Невірна електронна пошта або пароль"
                ));

        if (!user.hasPassword()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Цей акаунт зареєстровано через Google. Скористайтеся кнопкою «Увійти через Google»."
            );
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Невірна електронна пошта або пароль"
            );
        }

        if (!Boolean.TRUE.equals(user.getEmailVerified())) {
            checkNotLocked(user);
            CodeDispatchResult dispatch = sendCodeRespectingCooldown(user);
            String message = dispatch.codeSent()
                    ? "Код підтвердження надіслано на " + user.getEmail()
                    : "Код підтвердження вже було надіслано раніше";
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    ERROR_CODE_EMAIL_NOT_VERIFIED,
                    message,
                    Map.of(
                            "resendCooldownSeconds", dispatch.resendCooldownSeconds(),
                            "codeSent", dispatch.codeSent()
                    )
            );
        }

        String accessToken = jwtService.generateToken(user);
        String refreshToken = refreshTokenService.issueRefreshToken(user);
        return AuthResponse.of(accessToken, refreshToken, user);
    }

    @Transactional
    public AuthResponse loginWithGoogle(GoogleAuthRequest request) {
        GoogleUserClaims claims = googleTokenVerifier.verify(request.idToken());
        String normalizedEmail = normalizeEmail(claims.email());

        User user = userRepository.findByGoogleSub(claims.sub()).orElse(null);
        if (user == null) {
            Optional<User> existingByEmail = userRepository.findByEmailIgnoreCase(normalizedEmail);
            if (existingByEmail.isPresent()) {
                user = existingByEmail.get();
                user.setGoogleSub(claims.sub());
                user.setEmailVerified(true);
                user.setVerificationLockedUntil(null);
                user = userRepository.save(user);
                verificationCodeRepository.deleteByUserId(user.getId());
            } else {
                // Brand-new Google user: no password, verified email, NO dummy NutritionProfile
                user = User.builder()
                        .email(normalizedEmail)
                        .googleSub(claims.sub())
                        .passwordHash(null)
                        .role(Role.USER)
                        .emailVerified(true)
                        .build();
                user = userRepository.save(user);
            }
        } else if (!Boolean.TRUE.equals(user.getEmailVerified())) {
            user.setEmailVerified(true);
            user.setVerificationLockedUntil(null);
            user = userRepository.save(user);
        }

        String accessToken = jwtService.generateToken(user);
        String refreshToken = refreshTokenService.issueRefreshToken(user);
        return AuthResponse.of(accessToken, refreshToken, user);
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        RotatedSession rotated = refreshTokenService.rotateRefreshToken(request.refreshToken());
        String newAccessToken = jwtService.generateToken(rotated.user());
        return AuthResponse.of(newAccessToken, rotated.refreshToken(), rotated.user());
    }

    @Transactional
    public void logout(LogoutRequest request, Long currentUserId) {
        if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
            refreshTokenService.revokeByRawToken(request.refreshToken());
        } else if (currentUserId != null) {
            refreshTokenService.revokeAllForUser(currentUserId);
        }
    }

    private void checkNotLocked(User user) {
        Instant lockedUntil = user.getVerificationLockedUntil();
        if (lockedUntil == null) {
            return;
        }
        long remainingMs = Duration.between(Instant.now(), lockedUntil).toMillis();
        if (remainingMs > 0) {
            long retryAfterSec = Math.max(1L, (remainingMs + 999L) / 1000L);
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ERROR_CODE_VERIFICATION_LOCKED,
                    "Забагато невірних спроб. Спробуйте через " + formatMmSs(retryAfterSec),
                    Map.of("retryAfterSeconds", retryAfterSec)
            );
        }
        user.setVerificationLockedUntil(null);
        userRepository.save(user);
    }

    private ApiException lockUserAndInvalidateCode(User user) {
        user.setVerificationLockedUntil(Instant.now().plusSeconds(VERIFICATION_LOCKOUT_SECONDS));
        userRepository.save(user);
        verificationCodeRepository.deleteByUserId(user.getId());
        return new ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                ERROR_CODE_VERIFICATION_LOCKED,
                "Забагато невірних спроб. Спробуйте через " + formatMmSs(VERIFICATION_LOCKOUT_SECONDS),
                Map.of("retryAfterSeconds", VERIFICATION_LOCKOUT_SECONDS)
        );
    }

    private CodeDispatchResult sendCodeRespectingCooldown(User user) {
        Instant now = Instant.now();
        Optional<EmailVerificationCode> latestOpt = verificationCodeRepository
                .findTopByUserIdOrderByCreatedAtDesc(user.getId());

        if (latestOpt.isPresent()) {
            EmailVerificationCode latest = latestOpt.get();
            boolean notExpired = latest.getExpiresAt().isAfter(now);
            long elapsedSec = Duration.between(latest.getCreatedAt(), now).getSeconds();
            if (notExpired && elapsedSec < RESEND_COOLDOWN_SECONDS) {
                int remainingSec = (int) Math.max(1L, RESEND_COOLDOWN_SECONDS - Math.max(0L, elapsedSec));
                return new CodeDispatchResult(remainingSec, false);
            }
        }

        issueAndSendVerificationCode(user);
        return new CodeDispatchResult(RESEND_COOLDOWN_SECONDS, true);
    }

    private void issueAndSendVerificationCode(User user) {
        verificationCodeRepository.deleteByUserId(user.getId());
        verificationCodeRepository.flush();

        String rawCode = TokenHashUtil.generate6DigitCode();
        Instant now = Instant.now();
        EmailVerificationCode entity = EmailVerificationCode.builder()
                .user(user)
                .codeHash(TokenHashUtil.sha256Hex(rawCode))
                .expiresAt(now.plus(CODE_TTL_MINUTES, ChronoUnit.MINUTES))
                .attemptsCount(0)
                .createdAt(now)
                .build();
        verificationCodeRepository.save(entity);

        emailService.sendVerificationCode(user.getEmail(), rawCode);
    }

    private static String formatMmSs(long totalSeconds) {
        long mins = totalSeconds / 60;
        long secs = totalSeconds % 60;
        return String.format("%02d:%02d", mins, secs);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private record CodeDispatchResult(int resendCooldownSeconds, boolean codeSent) {}
}

package com.dietoptimizer.service;

import com.dietoptimizer.config.ApiException;
import com.dietoptimizer.dto.auth.*;
import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.profile.ProfileResponse;
import com.dietoptimizer.dto.user.DeleteAccountRequest;
import com.dietoptimizer.dto.user.UserDataExportResponse;
import com.dietoptimizer.model.*;
import com.dietoptimizer.model.enums.Role;
import com.dietoptimizer.repository.*;
import com.dietoptimizer.security.GoogleTokenVerifier;
import com.dietoptimizer.security.GoogleTokenVerifier.GoogleUserClaims;
import com.dietoptimizer.security.JwtService;
import com.dietoptimizer.security.TokenHashUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthAndPrivacyServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private NutritionProfileRepository profileRepository;
    @Mock private EmailVerificationCodeRepository verificationCodeRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;
    @Mock private PantryItemRepository pantryItemRepository;
    @Mock private MealPlanRepository mealPlanRepository;
    @Mock private EmailService emailService;
    @Mock private GoogleTokenVerifier googleTokenVerifier;
    @Mock private ProfileService profileService;
    @Mock private PantryService pantryService;
    @Mock private MealPlanService mealPlanService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private RefreshTokenService refreshTokenService;
    private AuthService authService;
    private UserAccountService userAccountService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtService = new JwtService("test-secret-key-at-least-32-bytes-long-2026!", 1800000L);
        refreshTokenService = new RefreshTokenService(refreshTokenRepository, 30L);
        authService = new AuthService(
                userRepository,
                verificationCodeRepository,
                passwordEncoder,
                jwtService,
                refreshTokenService,
                emailService,
                googleTokenVerifier
        );
        userAccountService = new UserAccountService(
                userRepository,
                profileRepository,
                pantryItemRepository,
                mealPlanRepository,
                refreshTokenRepository,
                verificationCodeRepository,
                profileService,
                pantryService,
                mealPlanService,
                passwordEncoder
        );
    }

    @Test
    @DisplayName("Register creates NO dummy profile, verifies 6-digit code, and issues access + refresh tokens")
    void shouldRegisterWithoutDummyProfileAndVerifyEmailWith6DigitCode() {
        when(userRepository.findByEmailIgnoreCase("new@kpi.ua")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(42L);
            return u;
        });

        List<EmailVerificationCode> savedCodes = new ArrayList<>();
        when(verificationCodeRepository.save(any(EmailVerificationCode.class))).thenAnswer(inv -> {
            EmailVerificationCode c = inv.getArgument(0);
            savedCodes.add(c);
            return c;
        });

        RegisterResponse regResp = authService.register(new RegisterRequest("New@kpi.ua", "Pass1234"));

        assertThat(regResp.requiresVerification()).isTrue();
        assertThat(regResp.email()).isEqualTo("new@kpi.ua");
        assertThat(regResp.resendCooldownSeconds()).isEqualTo(60);
        assertThat(regResp.codeSent()).isTrue();

        // Must NOT auto-create a dummy nutrition profile on registration
        verify(profileRepository, never()).save(any());

        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationCode(eq("new@kpi.ua"), codeCaptor.capture());
        String sentCode = codeCaptor.getValue();
        assertThat(sentCode).matches("\\d{6}");
        assertThat(savedCodes).hasSize(1);
        assertThat(savedCodes.getFirst().getCodeHash()).isEqualTo(TokenHashUtil.sha256Hex(sentCode));

        User unverifiedUser = savedCodes.getFirst().getUser();
        assertThat(unverifiedUser.getEmailVerified()).isFalse();

        // Verify with the sent 6-digit code
        when(userRepository.findByEmailIgnoreCase("new@kpi.ua")).thenReturn(Optional.of(unverifiedUser));
        when(verificationCodeRepository.findTopByUserIdOrderByCreatedAtDesc(42L))
                .thenReturn(Optional.of(savedCodes.getFirst()));

        AuthResponse authResp = authService.verifyEmail(new VerifyEmailRequest("new@kpi.ua", sentCode));

        assertThat(unverifiedUser.getEmailVerified()).isTrue();
        assertThat(unverifiedUser.getVerificationLockedUntil()).isNull();
        assertThat(authResp.accessToken()).isNotBlank();
        assertThat(authResp.token()).isEqualTo(authResp.accessToken());
        assertThat(authResp.refreshToken()).isNotBlank();
        assertThat(authResp.user().emailVerified()).isTrue();
        assertThat(jwtService.isValid(authResp.accessToken())).isTrue();
        verify(refreshTokenRepository).save(any(RefreshToken.class));
        verify(verificationCodeRepository, atLeast(2)).deleteByUserId(42L);
    }

    @Test
    @DisplayName("Respects unified 60s cooldown on repeated register and unverified login without spamming codes")
    void shouldRespectCooldownOnRepeatedRegisterAndUnverifiedLogin() {
        User unverified = User.builder()
                .id(55L)
                .email("cool@kpi.ua")
                .passwordHash(passwordEncoder.encode("Pass1234"))
                .role(Role.USER)
                .emailVerified(false)
                .build();

        EmailVerificationCode freshCode = EmailVerificationCode.builder()
                .id(1L)
                .user(unverified)
                .codeHash(TokenHashUtil.sha256Hex("111222"))
                .createdAt(Instant.now().minusSeconds(15))
                .expiresAt(Instant.now().plus(10, ChronoUnit.MINUTES))
                .attemptsCount(0)
                .build();

        when(userRepository.findByEmailIgnoreCase("cool@kpi.ua")).thenReturn(Optional.of(unverified));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(verificationCodeRepository.findTopByUserIdOrderByCreatedAtDesc(55L)).thenReturn(Optional.of(freshCode));

        // 1) Repeated register within 60s -> codeSent=false, remaining cooldown <= 46s, NO new email sent
        RegisterResponse repeatedReg = authService.register(new RegisterRequest("cool@kpi.ua", "Pass1234"));
        assertThat(repeatedReg.requiresVerification()).isTrue();
        assertThat(repeatedReg.codeSent()).isFalse();
        assertThat(repeatedReg.resendCooldownSeconds()).isBetween(1, 50);
        verify(emailService, never()).sendVerificationCode(anyString(), anyString());

        // 2) Login within 60s -> 403 EMAIL_NOT_VERIFIED with codeSent=false, NO new email sent
        assertThatThrownBy(() -> authService.login(new LoginRequest("cool@kpi.ua", "Pass1234")))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(apiEx.getCode()).isEqualTo(AuthService.ERROR_CODE_EMAIL_NOT_VERIFIED);
                    assertThat(apiEx.getExtra().get("codeSent")).isEqualTo(false);
                    assertThat((Integer) apiEx.getExtra().get("resendCooldownSeconds")).isBetween(1, 50);
                });
        verify(emailService, never()).sendVerificationCode(anyString(), anyString());

        // 3) Login after 60s cooldown elapsed -> sends a fresh code and returns 403 with codeSent=true, cooldown=60
        freshCode.setCreatedAt(Instant.now().minusSeconds(75));
        assertThatThrownBy(() -> authService.login(new LoginRequest("cool@kpi.ua", "Pass1234")))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(apiEx.getCode()).isEqualTo(AuthService.ERROR_CODE_EMAIL_NOT_VERIFIED);
                    assertThat(apiEx.getExtra().get("codeSent")).isEqualTo(true);
                    assertThat(apiEx.getExtra().get("resendCooldownSeconds")).isEqualTo(60);
                });
        verify(emailService, times(1)).sendVerificationCode(eq("cool@kpi.ua"), anyString());
    }

    @Test
    @DisplayName("Locks verification for 180s after 5 wrong attempts and rejects verify/login/resend during lockout")
    void shouldLockUserFor180SecondsAfter5WrongAttempts() {
        User user = User.builder()
                .id(7L).email("u@kpi.ua").passwordHash(passwordEncoder.encode("Pass1234"))
                .role(Role.USER).emailVerified(false).build();
        EmailVerificationCode code = EmailVerificationCode.builder()
                .id(1L).user(user).codeHash(TokenHashUtil.sha256Hex("654321"))
                .expiresAt(Instant.now().plus(10, ChronoUnit.MINUTES))
                .attemptsCount(0)
                .createdAt(Instant.now())
                .build();

        when(userRepository.findByEmailIgnoreCase("u@kpi.ua")).thenReturn(Optional.of(user));
        when(verificationCodeRepository.findTopByUserIdOrderByCreatedAtDesc(7L)).thenReturn(Optional.of(code));

        // Attempts 1..4 fail with 400 and increment attemptsCount
        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThatThrownBy(() -> authService.verifyEmail(new VerifyEmailRequest("u@kpi.ua", "000000")))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("Невірний код");
            assertThat(code.getAttemptsCount()).isEqualTo(attempt);
            assertThat(user.getVerificationLockedUntil()).isNull();
        }

        // 5th wrong attempt triggers 429 VERIFICATION_LOCKED (180s) and invalidates code
        assertThatThrownBy(() -> authService.verifyEmail(new VerifyEmailRequest("u@kpi.ua", "000000")))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(apiEx.getCode()).isEqualTo(AuthService.ERROR_CODE_VERIFICATION_LOCKED);
                    assertThat(apiEx.getExtra().get("retryAfterSeconds")).isEqualTo(180);
                });
        assertThat(user.getVerificationLockedUntil()).isNotNull();
        assertThat(user.getVerificationLockedUntil()).isAfter(Instant.now().plusSeconds(170));
        verify(verificationCodeRepository).deleteByUserId(7L);

        // Subsequent verify / login / resend while locked all return 429 VERIFICATION_LOCKED
        assertThatThrownBy(() -> authService.verifyEmail(new VerifyEmailRequest("u@kpi.ua", "654321")))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getCode()).isEqualTo(AuthService.ERROR_CODE_VERIFICATION_LOCKED));

        assertThatThrownBy(() -> authService.login(new LoginRequest("u@kpi.ua", "Pass1234")))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getCode()).isEqualTo(AuthService.ERROR_CODE_VERIFICATION_LOCKED));

        assertThatThrownBy(() -> authService.resendCode(new ResendCodeRequest("u@kpi.ua")))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getCode()).isEqualTo(AuthService.ERROR_CODE_VERIFICATION_LOCKED));
    }

    @Test
    @DisplayName("Rotates valid refresh token, revokes old token, and rejects reused revoked token with 401")
    void shouldRotateRefreshTokenAndRejectRevokedToken() {
        User user = User.builder()
                .id(10L).email("rot@kpi.ua").passwordHash("hash").role(Role.USER).emailVerified(true).build();
        Map<String, RefreshToken> store = new HashMap<>();

        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken rt = inv.getArgument(0);
            store.put(rt.getTokenHash(), rt);
            return rt;
        });
        when(refreshTokenRepository.findByTokenHash(anyString())).thenAnswer(inv ->
                Optional.ofNullable(store.get(inv.getArgument(0)))
        );

        String initialRefresh = refreshTokenService.issueRefreshToken(user);
        AuthResponse rotated = authService.refresh(new RefreshTokenRequest(initialRefresh));

        assertThat(rotated.accessToken()).isNotBlank();
        assertThat(rotated.refreshToken()).isNotBlank().isNotEqualTo(initialRefresh);
        assertThat(store.get(TokenHashUtil.sha256Hex(initialRefresh)).getRevoked()).isTrue();

        // Reusing revoked token must fail with 401
        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest(initialRefresh)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    @DisplayName("DELETE /api/users/me rejects wrong password with 400 and cascades deletion on valid password")
    void shouldValidatePasswordAndCascadeDeleteAccount() {
        User user = User.builder()
                .id(99L).email("del@kpi.ua").passwordHash(passwordEncoder.encode("Correct123"))
                .role(Role.USER).emailVerified(true).build();
        NutritionProfile profile = NutritionProfile.builder().id(5L).user(user).build();
        MealPlan plan = MealPlan.builder().id(12L).user(user).build();

        when(userRepository.findById(99L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userAccountService.deleteMyAccount(99L, new DeleteAccountRequest("WrongPass", null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).isEqualTo("Невірний поточний пароль");
                });
        verify(userRepository, never()).delete(any());

        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(99L)).thenReturn(List.of(plan));
        when(profileRepository.findByUserId(99L)).thenReturn(Optional.of(profile));

        userAccountService.deleteMyAccount(99L, new DeleteAccountRequest("Correct123", null));

        verify(mealPlanRepository).deleteAll(List.of(plan));
        verify(pantryItemRepository).deleteByUserId(99L);
        verify(profileRepository).delete(profile);
        verify(refreshTokenRepository).deleteByUserId(99L);
        verify(verificationCodeRepository).deleteByUserId(99L);
        verify(userRepository).delete(user);
    }

    @Test
    @DisplayName("Google Sign-In creates new verified passwordless user without dummy profile and blocks password login")
    void shouldCreateNewGoogleUserWithoutProfileAndGuardPasswordLogin() {
        when(googleTokenVerifier.verify("valid-google-id-token"))
                .thenReturn(new GoogleUserClaims("google-sub-123", "google.user@gmail.com"));
        when(userRepository.findByGoogleSub("google-sub-123")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase("google.user@gmail.com")).thenReturn(Optional.empty());

        List<User> savedUsers = new ArrayList<>();
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(301L);
            savedUsers.add(u);
            return u;
        });

        AuthResponse resp = authService.loginWithGoogle(new GoogleAuthRequest("valid-google-id-token"));

        assertThat(resp.accessToken()).isNotBlank();
        assertThat(resp.refreshToken()).isNotBlank();
        assertThat(resp.email()).isEqualTo("google.user@gmail.com");
        assertThat(resp.hasPassword()).isFalse();
        assertThat(resp.user().emailVerified()).isTrue();
        assertThat(resp.user().hasPassword()).isFalse();

        assertThat(savedUsers).hasSize(1);
        User created = savedUsers.getFirst();
        assertThat(created.getPasswordHash()).isNull();
        assertThat(created.getGoogleSub()).isEqualTo("google-sub-123");
        assertThat(created.getEmailVerified()).isTrue();
        verify(profileRepository, never()).save(any());

        // Password login for Google-only account must return 400 without NPE
        when(userRepository.findByEmailIgnoreCase("google.user@gmail.com")).thenReturn(Optional.of(created));
        assertThatThrownBy(() -> authService.login(new LoginRequest("google.user@gmail.com", "AnyPass123")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("Google");
                });
    }

    @Test
    @DisplayName("Google Sign-In links googleSub to existing email account, verifies email, and clears lockout/OTP")
    void shouldLinkGoogleSubToExistingEmailAccount() {
        User existing = User.builder()
                .id(302L)
                .email("linked@kpi.ua")
                .passwordHash(passwordEncoder.encode("Secret123"))
                .role(Role.USER)
                .emailVerified(false)
                .verificationLockedUntil(Instant.now().plusSeconds(120))
                .build();

        when(googleTokenVerifier.verify("link-token"))
                .thenReturn(new GoogleUserClaims("google-sub-999", "linked@kpi.ua"));
        when(userRepository.findByGoogleSub("google-sub-999")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase("linked@kpi.ua")).thenReturn(Optional.of(existing));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthResponse resp = authService.loginWithGoogle(new GoogleAuthRequest("link-token"));

        assertThat(existing.getGoogleSub()).isEqualTo("google-sub-999");
        assertThat(existing.getEmailVerified()).isTrue();
        assertThat(existing.getVerificationLockedUntil()).isNull();
        assertThat(resp.hasPassword()).isTrue();
        assertThat(resp.user().hasPassword()).isTrue();
        verify(verificationCodeRepository).deleteByUserId(302L);
    }

    @Test
    @DisplayName("DELETE /api/users/me for Google-only account validates ВИДАЛИТИ word instead of password")
    void shouldDeleteGoogleOnlyAccountWithConfirmationWord() {
        User googleUser = User.builder()
                .id(303L)
                .email("gdel@gmail.com")
                .googleSub("sub-303")
                .passwordHash(null)
                .role(Role.USER)
                .emailVerified(true)
                .build();

        when(userRepository.findById(303L)).thenReturn(Optional.of(googleUser));

        // Wrong word -> 400
        assertThatThrownBy(() -> userAccountService.deleteMyAccount(303L, new DeleteAccountRequest(null, "DELETE")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("ВИДАЛИТИ");
                });
        verify(userRepository, never()).delete(any());

        // Valid confirmation word (case-insensitive, trimmed) -> deletes user & all data
        when(mealPlanRepository.findByUserIdOrderByCreatedAtDesc(303L)).thenReturn(List.of());
        when(profileRepository.findByUserId(303L)).thenReturn(Optional.empty());

        userAccountService.deleteMyAccount(303L, new DeleteAccountRequest(null, "  видалити  "));

        verify(pantryItemRepository).deleteByUserId(303L);
        verify(refreshTokenRepository).deleteByUserId(303L);
        verify(verificationCodeRepository).deleteByUserId(303L);
        verify(userRepository).delete(googleUser);
    }

    @Test
    @DisplayName("GET /api/users/me/export exports all personal data and strictly omits passwordHash")
    void shouldExportAllUserDataWithoutPasswordHash() throws Exception {
        String secretHash = "$2a$10$SUPER_SECRET_PASSWORD_HASH_NEVER_EXPORT";
        User user = User.builder()
                .id(77L).email("exp@kpi.ua").passwordHash(secretHash)
                .role(Role.USER).emailVerified(true).createdAt(LocalDateTime.of(2026, 11, 1, 10, 0)).build();
        NutritionProfile profileEntity = NutritionProfile.builder().id(3L).user(user).build();
        ProfileResponse profileResp = new ProfileResponse(
                3L, 77L, 2000, 110, 160, 55, 80, 180, 260,
                new BigDecimal("1800.00"), 30, 3, Set.of(), Set.of(6L), 3, 3, 3, 3
        );
        List<PantryItemResponse> pantry = List.of(new PantryItemResponse(1L, 14L, "Вівсяні пластівці", 800, 400, null, null, false));

        when(userRepository.findById(77L)).thenReturn(Optional.of(user));
        when(profileRepository.findByUserId(77L)).thenReturn(Optional.of(profileEntity));
        when(profileService.getProfile(77L)).thenReturn(profileResp);
        when(pantryService.getPantry(77L)).thenReturn(pantry);
        when(mealPlanService.getAllPlansForExport(77L)).thenReturn(List.of());

        UserDataExportResponse exported = userAccountService.exportMyData(77L);

        assertThat(exported.exportedAt()).isNotNull();
        assertThat(exported.account().email()).isEqualTo("exp@kpi.ua");
        assertThat(exported.account().emailVerified()).isTrue();
        assertThat(exported.profile()).isEqualTo(profileResp);
        assertThat(exported.pantryItems()).hasSize(1);

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        String json = mapper.writeValueAsString(exported);
        assertThat(json).contains("exp@kpi.ua");
        assertThat(json).doesNotContain("passwordHash");
        assertThat(json).doesNotContain(secretHash);
    }
}

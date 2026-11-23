package com.dietoptimizer.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Component
public class GoogleIdTokenVerifier implements GoogleTokenVerifier {

    private static final String GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> VALID_ISSUERS = Set.of(
            "https://accounts.google.com",
            "accounts.google.com"
    );

    private final String webClientId;
    private volatile JwtDecoder jwtDecoder;

    public GoogleIdTokenVerifier(
            @Value("${app.google.web-client-id:}") String webClientId
    ) {
        this.webClientId = webClientId == null ? "" : webClientId.trim();
    }

    @Override
    public GoogleUserClaims verify(String idToken) {
        if (webClientId.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Вхід через Google тимчасово недоступний (не налаштовано GOOGLE_WEB_CLIENT_ID)"
            );
        }
        if (idToken == null || idToken.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Недійсний токен Google");
        }

        Jwt jwt;
        try {
            jwt = getOrCreateDecoder().decode(idToken.trim());
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Google ID token verification failed: {}", e.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Недійсний або прострочений токен Google. Спробуйте увійти ще раз"
            );
        }

        String issuer = jwt.getIssuer() != null ? jwt.getIssuer().toString() : jwt.getClaimAsString("iss");
        if (issuer == null || !VALID_ISSUERS.contains(issuer)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Недійсний видавець токена Google");
        }

        List<String> audience = jwt.getAudience();
        if (audience == null || !audience.contains(webClientId)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Токен Google видано для іншого застосунку");
        }

        Boolean emailVerified = jwt.getClaimAsBoolean("email_verified");
        if (!Boolean.TRUE.equals(emailVerified)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Електронна пошта Google не підтверджена");
        }

        String sub = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        if (sub == null || sub.isBlank() || email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Токен Google не містить обов'язкових даних");
        }

        return new GoogleUserClaims(sub.trim(), email.trim().toLowerCase(Locale.ROOT));
    }

    private JwtDecoder getOrCreateDecoder() {
        JwtDecoder local = this.jwtDecoder;
        if (local == null) {
            synchronized (this) {
                local = this.jwtDecoder;
                if (local == null) {
                    local = NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWKS_URI).build();
                    this.jwtDecoder = local;
                }
            }
        }
        return local;
    }
}

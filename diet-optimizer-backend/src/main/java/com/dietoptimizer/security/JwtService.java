package com.dietoptimizer.security;

import com.dietoptimizer.model.User;
import com.dietoptimizer.model.enums.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {

    private final SecretKey signingKey;
    private final long expirationMs;

    static final int MIN_SECRET_BYTES = 32;
    static final String MISSING_SECRET_MESSAGE =
            "APP_JWT_SECRET не задано: додайте його в .env (див. .env.example, згенерувати: openssl rand -base64 48)";
    static final String SHORT_SECRET_MESSAGE =
            "APP_JWT_SECRET закороткий: потрібно щонайменше 32 байти (згенерувати: openssl rand -base64 48)";

    /**
     * Ключ підпису береться лише з APP_JWT_SECRET (app.jwt.secret), значення за замовчуванням немає: без змінної
     * або з ключем коротшим за 32 байти backend не стартує і пише зрозуміле повідомлення (значення не друкується).
     */
    @Autowired
    public JwtService(Environment environment, @Value("${app.jwt.expiration-ms}") long expirationMs) {
        this(readSecret(environment), expirationMs);
    }

    public JwtService(String secret, long expirationMs) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(MISSING_SECRET_MESSAGE);
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(SHORT_SECRET_MESSAGE);
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
    }

    /** app.jwt.secret = ${APP_JWT_SECRET}: без змінної заповнювач не розв'язується, це те саме, що «не задано». */
    private static String readSecret(Environment environment) {
        try {
            return environment.getProperty("app.jwt.secret");
        } catch (IllegalArgumentException unresolved) {
            return null;
        }
    }

    public String generateToken(User user) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
                .subject(user.getEmail())
                .claim("uid", user.getId())
                .claim("role", user.getRole().name())
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    public UserPrincipal parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Long userId = claims.get("uid", Number.class).longValue();
        String email = claims.getSubject();
        Role role = Role.valueOf(claims.get("role", String.class));
        return new UserPrincipal(userId, email, role);
    }

    public boolean isValid(String token) {
        try {
            parseToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }
}

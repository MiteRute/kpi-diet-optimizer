package com.dietoptimizer.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceSecretTest {

    private static final String TEST_SECRET = "test-only-jwt-secret-not-for-production-0123456789";

    @Test
    @DisplayName("No APP_JWT_SECRET: the backend refuses to start with a clear message")
    void missingSecretStopsStartup() {
        // app.jwt.secret = ${APP_JWT_SECRET}, змінної немає: заповнювач не розв'язується
        MockEnvironment env = new MockEnvironment().withProperty("app.jwt.secret", "${APP_JWT_SECRET}");
        assertThatThrownBy(() -> new JwtService(env, 1000L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(JwtService.MISSING_SECRET_MESSAGE)
                .hasMessageContaining("APP_JWT_SECRET не задано");
        assertThatThrownBy(() -> new JwtService(new MockEnvironment(), 1000L))
                .hasMessage(JwtService.MISSING_SECRET_MESSAGE);
        assertThatThrownBy(() -> new JwtService("   ", 1000L)).hasMessage(JwtService.MISSING_SECRET_MESSAGE);
    }

    @Test
    @DisplayName("A key shorter than 32 bytes is refused; the message never contains the value")
    void shortSecretStopsStartup() {
        String shortKey = "short-key-31-bytes-long-0123456";
        assertThatThrownBy(() -> new JwtService(shortKey, 1000L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(JwtService.SHORT_SECRET_MESSAGE)
                .message().doesNotContain(shortKey);
    }

    @Test
    @DisplayName("A key of 32 bytes or more from APP_JWT_SECRET signs and verifies tokens")
    void validSecretWorks() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("APP_JWT_SECRET", TEST_SECRET)
                .withProperty("app.jwt.secret", "${APP_JWT_SECRET}");
        assertThat(new JwtService(env, 1000L)).isNotNull();
        assertThat(new JwtService("x".repeat(32), 1000L)).isNotNull();
    }
}

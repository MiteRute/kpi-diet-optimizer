package com.dietoptimizer.dto.auth;

import jakarta.validation.constraints.NotBlank;

public record RefreshTokenRequest(
        @NotBlank(message = "Токен оновлення обов'язковий")
        String refreshToken
) {}

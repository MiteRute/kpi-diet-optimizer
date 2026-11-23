package com.dietoptimizer.dto.auth;

import jakarta.validation.constraints.NotBlank;

public record GoogleAuthRequest(
        @NotBlank(message = "Google ID-токен обов'язковий")
        String idToken
) {}

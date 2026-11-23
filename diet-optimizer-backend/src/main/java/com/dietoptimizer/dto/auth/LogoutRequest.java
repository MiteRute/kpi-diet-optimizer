package com.dietoptimizer.dto.auth;

public record LogoutRequest(
        String refreshToken
) {}

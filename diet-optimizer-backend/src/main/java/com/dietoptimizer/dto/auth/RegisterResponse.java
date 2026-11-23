package com.dietoptimizer.dto.auth;

public record RegisterResponse(
        boolean requiresVerification,
        String email,
        int resendCooldownSeconds,
        boolean codeSent
) {}

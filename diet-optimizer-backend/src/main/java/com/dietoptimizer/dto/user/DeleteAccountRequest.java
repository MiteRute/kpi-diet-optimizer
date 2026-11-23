package com.dietoptimizer.dto.user;

public record DeleteAccountRequest(
        String password,
        String confirmationText
) {}

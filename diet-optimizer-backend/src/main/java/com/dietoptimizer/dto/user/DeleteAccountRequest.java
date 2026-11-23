package com.dietoptimizer.dto.user;

import jakarta.validation.constraints.NotBlank;

public record DeleteAccountRequest(
        @NotBlank(message = "Введіть поточний пароль для підтвердження")
        String password
) {}

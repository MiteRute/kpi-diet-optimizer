package com.dietoptimizer.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record ResendCodeRequest(
        @NotBlank(message = "Вкажіть електронну пошту")
        @Email(message = "Некоректний формат електронної пошти")
        String email
) {}

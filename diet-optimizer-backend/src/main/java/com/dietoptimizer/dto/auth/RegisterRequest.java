package com.dietoptimizer.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Вкажіть електронну пошту")
        @Email(message = "Некоректний формат електронної пошти")
        String email,

        @NotBlank(message = "Вкажіть пароль")
        @Size(min = 8, max = 100, message = "Пароль має містити щонайменше 8 символів")
        @Pattern(
                regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$",
                message = "Пароль має містити щонайменше одну літеру та одну цифру"
        )
        String password
) {}

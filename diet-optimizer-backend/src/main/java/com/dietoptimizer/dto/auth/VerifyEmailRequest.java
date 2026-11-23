package com.dietoptimizer.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyEmailRequest(
        @NotBlank(message = "Вкажіть електронну пошту")
        @Email(message = "Некоректний формат електронної пошти")
        String email,

        @NotBlank(message = "Введіть 6-значний код підтвердження")
        @Pattern(regexp = "\\d{6}", message = "Код підтвердження має складатися з 6 цифр")
        String code
) {}

package com.dietoptimizer.dto.plan;

import jakarta.validation.constraints.NotNull;

public record SwapRecipeRequest(
        @NotNull(message = "Поле newRecipeId є обов'язковим")
        Long newRecipeId
) {}

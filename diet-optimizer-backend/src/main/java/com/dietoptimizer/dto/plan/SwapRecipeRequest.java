package com.dietoptimizer.dto.plan;

import jakarta.validation.constraints.NotNull;

public record SwapRecipeRequest(
        @NotNull(message = "newRecipeId is required")
        Long newRecipeId
) {}

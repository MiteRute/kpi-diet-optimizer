package com.dietoptimizer.dto.plan;

public record PlanWarningDto(
        String code,
        String message,
        Integer dayOfWeek,
        Long recipeId,
        Long productId
) {}

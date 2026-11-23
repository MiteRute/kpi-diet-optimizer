package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;

public record MealPlanDayResponse(
        Integer dayOfWeek,
        BigDecimal calories,
        BigDecimal protein,
        BigDecimal fat,
        BigDecimal carbs,
        BigDecimal fiberG
) {}

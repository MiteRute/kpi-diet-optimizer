package com.dietoptimizer.dto.plan;

import com.dietoptimizer.model.enums.PlanStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record MealPlanSummaryResponse(
        Long id,
        LocalDate startDate,
        PlanStatus status,
        BigDecimal totalCostUah,
        BigDecimal avgCalories,
        BigDecimal avgProtein,
        BigDecimal avgFat,
        BigDecimal avgCarbs,
        Integer totalCookTimeMin,
        LocalDateTime createdAt
) {}

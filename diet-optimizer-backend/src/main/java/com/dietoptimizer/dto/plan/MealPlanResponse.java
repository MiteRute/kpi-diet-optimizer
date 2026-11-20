package com.dietoptimizer.dto.plan;

import com.dietoptimizer.model.enums.PlanStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record MealPlanResponse(
        Long id,
        LocalDate startDate,
        PlanStatus status,
        BigDecimal totalCostUah,
        BigDecimal avgCalories,
        BigDecimal avgProtein,
        BigDecimal avgFat,
        BigDecimal avgCarbs,
        Integer totalCookTimeMin,
        List<PlanWarningDto> warnings,
        InfeasibilityReportDto infeasibilityReport,
        List<MealPlanItemResponse> items,
        List<ShoppingCartItemResponse> shoppingCart,
        LocalDateTime createdAt
) {}

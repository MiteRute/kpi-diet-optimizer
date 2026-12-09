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
        BigDecimal budgetLimitUah,
        BigDecimal avgCalories,
        BigDecimal avgProtein,
        BigDecimal avgFat,
        BigDecimal avgCarbs,
        BigDecimal avgDailyFiberG,
        BigDecimal avgDailyTefKcal,
        BigDecimal avgDailyEffectiveKcal,
        Integer totalCookTimeMin,
        List<PlanWarningDto> warnings,
        InfeasibilityReportDto infeasibilityReport,
        List<MealPlanItemResponse> items,
        List<MealPlanDayResponse> days,
        List<ShoppingCartItemResponse> shoppingCart,
        LocalDateTime createdAt,
        /** Коли кошик позначено як куплений (null: не куплено). */
        LocalDateTime purchasedAt,
        /** «Сільпо, Одеса, вул. Євгена Танцюри, 51»: рядок «Ціни: …» у кошику; null: ціни каталогу. */
        String priceSource,
        /** Найдешевший тиждень, свідомо взятий понад бюджет. */
        boolean acceptedOverBudget
) {}

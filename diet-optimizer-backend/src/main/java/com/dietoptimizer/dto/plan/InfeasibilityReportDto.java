package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.util.List;

/**
 * Чому план не складено.
 *
 * @param timedOut true — решатель не встиг знайти план за відведений час (CP-SAT UNKNOWN), але нерозв'язність
 *                 не доведена: клієнт показує «Не встигли знайти план, спробуйте ще раз», а не діагностику бюджету
 */
public record InfeasibilityReportDto(
        String primaryReason,
        BigDecimal estimatedMinBudgetUah,
        BigDecimal userMaxBudgetUah,
        List<String> secondaryFactors,
        List<String> suggestions,
        boolean timedOut
) {
    public InfeasibilityReportDto(String primaryReason, BigDecimal estimatedMinBudgetUah, BigDecimal userMaxBudgetUah,
                                  List<String> secondaryFactors, List<String> suggestions) {
        this(primaryReason, estimatedMinBudgetUah, userMaxBudgetUah, secondaryFactors, suggestions, false);
    }
}

package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Чому план не складено.
 *
 * @param timedOut            true: решатель не встиг знайти жодного плану за відведений час (CP-SAT UNKNOWN без
 *                            розв'язку), нерозв'язність не доведена: клієнт пропонує «Спробувати ще раз»
 * @param budgetTooSmall      true: знайдено найдешевший тиждень (без КБЖВ і різноманітності), але він дорожчий
 *                            за бюджет; клієнт показує «Бюджет замалий» і дві дії замість повтору
 * @param cheapestWeekCostUah вартість цього найдешевшого тижня
 * @param suggestedBudgetUah  бюджет для «Збільшити бюджет до N ₴ і скласти»: мінімум × 1,15, вгору до 100 ₴
 * @param cheapestPlanId      збережений найдешевший тиждень (прихований план), його бере
 *                            {@code POST /api/plans/{id}/accept-cheapest}
 */
public record InfeasibilityReportDto(
        String primaryReason,
        BigDecimal estimatedMinBudgetUah,
        BigDecimal userMaxBudgetUah,
        List<String> secondaryFactors,
        List<String> suggestions,
        boolean timedOut,
        boolean budgetTooSmall,
        BigDecimal cheapestWeekCostUah,
        BigDecimal suggestedBudgetUah,
        Long cheapestPlanId
) {
    private static final BigDecimal SUGGESTED_BUDGET_FACTOR = new BigDecimal("1.15");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public InfeasibilityReportDto(String primaryReason, BigDecimal estimatedMinBudgetUah, BigDecimal userMaxBudgetUah,
                                  List<String> secondaryFactors, List<String> suggestions) {
        this(primaryReason, estimatedMinBudgetUah, userMaxBudgetUah, secondaryFactors, suggestions, false);
    }

    public InfeasibilityReportDto(String primaryReason, BigDecimal estimatedMinBudgetUah, BigDecimal userMaxBudgetUah,
                                  List<String> secondaryFactors, List<String> suggestions, boolean timedOut) {
        this(primaryReason, estimatedMinBudgetUah, userMaxBudgetUah, secondaryFactors, suggestions, timedOut,
                false, null, null, null);
    }

    /** Звіт із найдешевшим тижнем дорожчим за бюджет: «Бюджет замалий». */
    public InfeasibilityReportDto withCheapestWeek(BigDecimal costUah) {
        return new InfeasibilityReportDto(primaryReason, estimatedMinBudgetUah, userMaxBudgetUah, secondaryFactors,
                suggestions, false, true, costUah, suggestedBudget(costUah), cheapestPlanId);
    }

    public InfeasibilityReportDto withCheapestPlanId(Long planId) {
        return new InfeasibilityReportDto(primaryReason, estimatedMinBudgetUah, userMaxBudgetUah, secondaryFactors,
                suggestions, timedOut, budgetTooSmall, cheapestWeekCostUah, suggestedBudgetUah, planId);
    }

    /** Мінімум × 1,15, округлений угору до 100 ₴: 2 432 → 2 800 (2 796.80 вгору). */
    public static BigDecimal suggestedBudget(BigDecimal minCostUah) {
        BigDecimal raised = minCostUah.multiply(SUGGESTED_BUDGET_FACTOR);
        return raised.divide(HUNDRED, 0, RoundingMode.CEILING).multiply(HUNDRED);
    }
}

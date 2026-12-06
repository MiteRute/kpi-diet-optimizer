package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.util.List;

/**
 * Результат «Оновити ціни». {@code packageChanges} — зміни підбору упаковок («Гречка: 1000 г × 2 → 850 г × 2»).
 * Якщо нова вартість перевищила бюджет і меню вдалося перерахувати, {@code replanned = true},
 * {@code plan} — новий план тижня (ручні заміни страв скинуто), {@code replanMessage} — пояснення.
 */
public record RefreshPricesResponse(
        Long planId,
        BigDecimal previousTotalCostUah,
        BigDecimal newTotalCostUah,
        BigDecimal deltaCostUah,
        BigDecimal maxWeeklyBudgetUah,
        boolean exceedsBudget,
        boolean usedFallbackSnapshot,
        String warning,
        List<ShoppingCartItemResponse> shoppingCart,
        List<String> packageChanges,
        boolean replanned,
        String replanMessage,
        MealPlanResponse plan
) {}

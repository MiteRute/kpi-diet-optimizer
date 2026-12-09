package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.util.List;

/**
 * Результат «Оновити ціни». {@code packageChanges}: зміни підбору упаковок («Гречка: 1000 г × 2 → 850 г × 2»).
 * <p>Меню тут ніколи не перераховується мовчки: якщо нова вартість перевищила бюджет, кошик оновлюється
 * з попередженням BUDGET_EXCEEDED, а {@code replanProposed = true} і {@code replanProposal} (з цифрами) пропонують
 * користувачу перерахувати меню: це робить окремий запит {@code POST /api/plans/{id}/replan}.
 * <p>{@code purchased = true}: кошик позначено як куплений: збережені суми не змінено, {@code shoppingCart} і
 * {@code newTotalCostUah}: поточні ціни тих самих упаковок (лише для показу), перерахунок не пропонується.
 * <p>План, свідомо взятий понад бюджет («найдешевший тиждень»): ціни оновлюються, перерахунок не пропонується
 * (у бюджет не вкластися), {@code suggestedBudgetUah} пропонує збільшити бюджет.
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
        boolean replanProposed,
        String replanProposal,
        boolean purchased,
        /**
         * Лише для плану, свідомо взятого понад бюджет: перерахунок у бюджет не пропонується, натомість
         * «Збільшити бюджет до N ₴ і скласти» (нова вартість × 1,15, вгору до 100 ₴). Інакше null.
         */
        BigDecimal suggestedBudgetUah,
        /**
         * Було = стало: підсумок, ціни й упаковки не змінилися. Android тоді не відкриває діалог
         * «Перерахувати меню?» сам (лишається червоний банер з «Перерахувати»).
         */
        boolean unchanged
) {}

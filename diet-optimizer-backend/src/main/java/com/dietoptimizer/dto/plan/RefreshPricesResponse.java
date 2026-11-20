package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.util.List;

public record RefreshPricesResponse(
        Long planId,
        BigDecimal previousTotalCostUah,
        BigDecimal newTotalCostUah,
        BigDecimal deltaCostUah,
        BigDecimal maxWeeklyBudgetUah,
        boolean exceedsBudget,
        boolean usedFallbackSnapshot,
        String warning,
        List<ShoppingCartItemResponse> shoppingCart
) {}

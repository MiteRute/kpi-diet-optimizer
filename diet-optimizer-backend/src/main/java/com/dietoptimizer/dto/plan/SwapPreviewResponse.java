package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;
import java.util.List;

public record SwapPreviewResponse(
        Long itemId,
        Integer dayOfWeek,
        Long currentRecipeId,
        String currentRecipeName,
        Long newRecipeId,
        String newRecipeName,
        DailyMacrosDto currentDayMacros,
        DailyMacrosDto newDayMacros,
        DailyMacrosDto deltaDayMacros,
        BigDecimal currentWeeklyCostUah,
        BigDecimal newWeeklyCostUah,
        BigDecimal deltaWeeklyCostUah,
        Integer currentTotalLeftoverG,
        Integer newTotalLeftoverG,
        Integer deltaTotalLeftoverG,
        Integer perishableLeftoverGrams,
        Integer perishableLeftoverDeltaGrams,
        boolean exceedsBudget,
        List<ShoppingCartItemResponse> projectedCart
) {
    public record DailyMacrosDto(
            BigDecimal calories,
            BigDecimal protein,
            BigDecimal fat,
            BigDecimal carbs
    ) {}
}

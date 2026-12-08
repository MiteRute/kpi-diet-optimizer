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
        List<ShoppingCartItemResponse> projectedCart,
        /**
         * Наслідки заміни, які порушують межі плану (заміна все одно дозволена): CALORIES_DAY_OUT_OF_RANGE,
         * COOK_TIME_EXCEEDED (з хвилинами), VARIETY_EXCEEDED («страва буде 7 разів на тиждень, ліміт 2»).
         */
        List<PlanWarningDto> violations
) {
    public record DailyMacrosDto(
            BigDecimal calories,
            BigDecimal protein,
            BigDecimal fat,
            BigDecimal carbs
    ) {}
}

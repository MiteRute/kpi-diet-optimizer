package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record DietOptimizationResult(
        PlanStatus status,
        BigDecimal totalCostUah,
        BigDecimal avgCalories,
        BigDecimal avgProtein,
        BigDecimal avgFat,
        BigDecimal avgCarbs,
        BigDecimal avgDailyFiberG,
        BigDecimal avgDailyTefKcal,
        BigDecimal avgDailyEffectiveKcal,
        int totalCookTimeMin,
        List<SelectedMeal> selectedMeals,
        List<CartLine> cartLines,
        List<PlanWarningDto> warnings,
        InfeasibilityReportDto infeasibilityReport
) {
    public record SelectedMeal(
            int dayOfWeek,
            MealType mealType,
            int slotIndex,
            Long recipeId,
            Map<Long, Integer> ingredientAdjustments
    ) {
        public SelectedMeal(int dayOfWeek, MealType mealType, int slotIndex, Long recipeId) {
            this(dayOfWeek, mealType, slotIndex, recipeId, Map.of());
        }
    }

    public record CartLine(
            Long productId,
            int packagesToBuy,
            int totalNeededG,
            int pantryUsedG,
            int leftoverG,
            BigDecimal totalCostUah,
            boolean isPriceStale,
            boolean isPerishable,
            ShelfLifeCategory shelfLifeCategory
    ) {}

    public static DietOptimizationResult infeasible(InfeasibilityReportDto report) {
        return new DietOptimizationResult(
                PlanStatus.INFEASIBLE,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                0,
                List.of(),
                List.of(),
                List.of(),
                report
        );
    }
}

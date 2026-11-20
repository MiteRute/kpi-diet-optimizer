package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;

import java.math.BigDecimal;
import java.util.List;

public record DietOptimizationResult(
        PlanStatus status,
        BigDecimal totalCostUah,
        BigDecimal avgCalories,
        BigDecimal avgProtein,
        BigDecimal avgFat,
        BigDecimal avgCarbs,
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
            Long recipeId
    ) {}

    public record CartLine(
            Long productId,
            int packagesToBuy,
            int totalNeededG,
            int pantryUsedG,
            int leftoverG,
            BigDecimal totalCostUah,
            boolean isPriceStale
    ) {}

    public static DietOptimizationResult infeasible(InfeasibilityReportDto report) {
        return new DietOptimizationResult(
                PlanStatus.INFEASIBLE,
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

package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record DietOptimizationInput(
        int targetCalories,
        int minProtein,
        int maxProtein,
        int minFat,
        int maxFat,
        int minCarbs,
        int maxCarbs,
        BigDecimal maxWeeklyBudgetUah,
        int maxCookTimeMin,
        int mealsPerDay,
        Set<PrepType> allowedPrepTypes,
        Set<Long> excludedProductIds,
        int priorityCost,
        int priorityMacros,
        int priorityTime,
        int priorityVariety,
        List<ProductData> products,
        List<RecipeData> recipes,
        Map<Long, Integer> pantryGramsByProductId
) {
    public record ProductData(
            Long id,
            String name,
            int packageSizeG,
            BigDecimal priceUah,
            BigDecimal caloriesPer100g,
            BigDecimal proteinPer100g,
            BigDecimal fatPer100g,
            BigDecimal carbsPer100g,
            boolean isPriceStale
    ) {
        public long priceKop() {
            return priceUah.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        }
    }

    public record IngredientData(
            Long productId,
            int amountG
    ) {}

    public record RecipeData(
            Long id,
            String name,
            MealType mealType,
            PrepType prepType,
            int cookTimeMin,
            int portionWeightG,
            List<IngredientData> ingredients
    ) {}
}

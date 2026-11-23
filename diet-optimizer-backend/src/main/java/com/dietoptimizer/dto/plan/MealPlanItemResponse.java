package com.dietoptimizer.dto.plan;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;

import java.math.BigDecimal;
import java.util.Map;

public record MealPlanItemResponse(
        Long id,
        Integer dayOfWeek,
        MealType mealType,
        Integer slotIndex,
        Long recipeId,
        String recipeName,
        PrepType prepType,
        Integer cookTimeMin,
        Integer portionWeightG,
        BigDecimal calories,
        BigDecimal protein,
        BigDecimal fat,
        BigDecimal carbs,
        BigDecimal fiberG,
        Map<Long, Integer> ingredientAdjustments
) {}

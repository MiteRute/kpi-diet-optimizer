package com.dietoptimizer.dto.catalog;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;

import java.math.BigDecimal;
import java.util.List;

/** Рецепт; {@code estimatedCostUah} — вартість порції за опорними цінами продуктів (за кг). */
public record RecipeResponse(
        Long id,
        String name,
        MealType mealType,
        PrepType prepType,
        Integer cookTimeMin,
        Integer portionWeightG,
        List<String> tags,
        BigDecimal calories,
        BigDecimal protein,
        BigDecimal fat,
        BigDecimal carbs,
        BigDecimal fiberG,
        List<RecipeIngredientResponse> ingredients,
        BigDecimal estimatedCostUah
) {}

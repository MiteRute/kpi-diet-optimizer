package com.dietoptimizer.dto.catalog;

public record RecipeIngredientResponse(
        Long productId,
        String productName,
        Integer amountG
) {}

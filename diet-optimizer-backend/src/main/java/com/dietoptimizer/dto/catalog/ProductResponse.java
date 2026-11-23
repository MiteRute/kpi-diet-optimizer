package com.dietoptimizer.dto.catalog;

import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ProductResponse(
        Long id,
        String name,
        Integer packageSizeG,
        BigDecimal priceUah,
        BigDecimal caloriesPer100g,
        BigDecimal proteinPer100g,
        BigDecimal fatPer100g,
        BigDecimal carbsPer100g,
        BigDecimal fiberPer100g,
        LocalDateTime priceUpdatedAt,
        String source,
        boolean isPriceStale,
        boolean isPerishable,
        ShelfLifeCategory shelfLifeCategory,
        String displayUnit,
        Integer unitWeightG,
        List<String> allergenTags
) {}

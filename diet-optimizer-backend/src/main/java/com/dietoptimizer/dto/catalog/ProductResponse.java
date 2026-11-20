package com.dietoptimizer.dto.catalog;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ProductResponse(
        Long id,
        String name,
        Integer packageSizeG,
        BigDecimal priceUah,
        BigDecimal caloriesPer100g,
        BigDecimal proteinPer100g,
        BigDecimal fatPer100g,
        BigDecimal carbsPer100g,
        LocalDateTime priceUpdatedAt,
        String source,
        boolean isPriceStale
) {}

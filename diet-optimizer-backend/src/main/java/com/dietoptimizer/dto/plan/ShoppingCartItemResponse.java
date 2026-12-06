package com.dietoptimizer.dto.plan;

import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.math.BigDecimal;

public record ShoppingCartItemResponse(
        Long id,
        Long productId,
        String productName,
        Integer packageSizeG,
        BigDecimal unitPriceUah,
        Integer packagesToBuy,
        Integer totalNeededG,
        Integer pantryUsedG,
        Integer leftoverG,
        BigDecimal totalCostUah,
        boolean isPriceStale,
        boolean isPerishable,
        ShelfLifeCategory shelfLifeCategory,
        String displayUnit,
        Integer unitWeightG,
        boolean isWeighted
) {}

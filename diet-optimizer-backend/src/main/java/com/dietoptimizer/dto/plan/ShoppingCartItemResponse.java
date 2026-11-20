package com.dietoptimizer.dto.plan;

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
        boolean isPriceStale
) {}

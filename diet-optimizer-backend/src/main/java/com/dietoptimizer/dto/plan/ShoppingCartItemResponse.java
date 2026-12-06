package com.dietoptimizer.dto.plan;

import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.math.BigDecimal;
import java.util.List;

/**
 * Рядок кошика: один продукт і список куплених пропозицій ({@code offers}).
 * Старі поля {@code packageSizeG}/{@code unitPriceUah} заповнені, лише коли куплено одну пропозицію
 * (або нічого не куплено); за кількох пропозицій вони null, а {@code packagesToBuy} — сума упаковок.
 */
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
        boolean isWeighted,
        Integer purchasedG,
        List<CartOfferLineResponse> offers
) {}

package com.dietoptimizer.dto.plan;

import java.math.BigDecimal;

/** Конкретний товар (пропозиція магазину) у рядку кошика. offerId = null — резервна упаковка каталогу. */
public record CartOfferLineResponse(
        Long offerId,
        String title,
        int packageSizeG,
        BigDecimal unitPriceUah,
        BigDecimal oldPriceUah,
        boolean isPromo,
        int packagesToBuy,
        BigDecimal totalCostUah,
        boolean isPriceStale,
        boolean isWeighted
) {}

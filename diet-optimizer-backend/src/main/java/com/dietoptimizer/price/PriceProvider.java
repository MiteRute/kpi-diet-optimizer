package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Резервне джерело цін — знімок каталогу ({@code products.package_size_g / price_uah}) і правило застарілості цін.
 * Реальні пропозиції магазину синхронізує {@link ProductOfferSyncService}.
 */
public interface PriceProvider {

    /**
     * Повертає локальний знімок цін каталогу без змін (ціни продуктів каталогу оновлюються лише міграціями).
     */
    PriceRefreshResult refreshPrices(List<Product> products);

    boolean isPriceStale(Product product);

    /** Ціна застаріла, якщо не оновлювалася довше за {@code app.prices.stale-days-threshold} днів. */
    boolean isStale(LocalDateTime priceUpdatedAt);

    record PriceRefreshResult(
            List<Product> updatedProducts,
            boolean usedFallbackSnapshot,
            String note
    ) {}
}

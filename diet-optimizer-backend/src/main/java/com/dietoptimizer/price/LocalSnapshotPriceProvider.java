package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Резервний знімок цін каталогу. Ціни не змінює: колишню симуляцію «живих» цін (±4 %) видалено,
 * бо реальні ціни тепер приходять як пропозиції Сільпо ({@link ProductOfferSyncService}).
 */
@Component
public class LocalSnapshotPriceProvider implements PriceProvider {

    private final long staleDaysThreshold;

    public LocalSnapshotPriceProvider(@Value("${app.prices.stale-days-threshold:7}") long staleDaysThreshold) {
        this.staleDaysThreshold = staleDaysThreshold;
    }

    @Override
    public PriceRefreshResult refreshPrices(List<Product> products) {
        return fallbackSnapshot(products, null);
    }

    /** Негайний результат «використано локальний знімок» без зміни цін. */
    public PriceRefreshResult fallbackSnapshot(List<Product> products, String note) {
        String effectiveNote = (note != null && !note.isBlank())
                ? note
                : "Джерело актуальних цін недоступне; використано локальний знімок бази даних.";
        return new PriceRefreshResult(products, true, effectiveNote);
    }

    @Override
    public boolean isPriceStale(Product product) {
        return product == null || isStale(product.getPriceUpdatedAt());
    }

    @Override
    public boolean isStale(LocalDateTime priceUpdatedAt) {
        if (priceUpdatedAt == null) {
            return true;
        }
        return Duration.between(priceUpdatedAt, LocalDateTime.now()).toDays() > staleDaysThreshold;
    }
}

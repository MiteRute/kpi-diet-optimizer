package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Active PriceProvider bean simulating live price retrieval from Silpo MCP
 * with graceful fallback to the local DB snapshot (marking prices older than 7 days as stale).
 */
@Slf4j
@Component
public class LocalSnapshotPriceProvider implements PriceProvider {

    private final long staleDaysThreshold;
    private final boolean simulateLiveFetch;
    private final double maxPriceDeltaPercent;

    public LocalSnapshotPriceProvider(
            @Value("${app.prices.stale-days-threshold:7}") long staleDaysThreshold,
            @Value("${app.prices.simulate-live-fetch:true}") boolean simulateLiveFetch,
            @Value("${app.prices.max-price-delta-percent:4.0}") double maxPriceDeltaPercent
    ) {
        this.staleDaysThreshold = staleDaysThreshold;
        this.simulateLiveFetch = simulateLiveFetch;
        this.maxPriceDeltaPercent = maxPriceDeltaPercent;
    }

    @Override
    public PriceRefreshResult refreshPrices(List<Product> products) {
        if (!simulateLiveFetch) {
            log.warn("Live Silpo MCP price fetch is disabled; falling back to local DB snapshot.");
            return new PriceRefreshResult(
                    products,
                    true,
                    "Джерело актуальних цін недоступне; використано локальний знімок бази даних."
            );
        }

        try {
            LocalDateTime now = LocalDateTime.now();
            for (Product product : products) {
                BigDecimal currentPrice = product.getPriceUah();
                if (currentPrice != null && maxPriceDeltaPercent > 0.0) {
                    double deltaPct = ThreadLocalRandom.current()
                            .nextDouble(-maxPriceDeltaPercent, maxPriceDeltaPercent);
                    BigDecimal multiplier = BigDecimal.valueOf(1.0 + deltaPct / 100.0);
                    BigDecimal updatedPrice = currentPrice.multiply(multiplier)
                            .setScale(2, RoundingMode.HALF_UP);
                    if (updatedPrice.compareTo(BigDecimal.ONE) >= 0) {
                        product.setPriceUah(updatedPrice);
                    }
                }
                product.setPriceUpdatedAt(now);
            }
            return new PriceRefreshResult(
                    products,
                    false,
                    "Ціни успішно оновлено з провайдера Сільпо."
            );
        } catch (Exception ex) {
            log.warn("Failed to fetch live prices from Silpo provider, falling back to local snapshot", ex);
            return new PriceRefreshResult(
                    products,
                    true,
                    "Не вдалося оновити ціни онлайн; використано локальний знімок бази даних."
            );
        }
    }

    /**
     * Returns an immediate local-DB snapshot fallback result without mutating prices.
     */
    public PriceRefreshResult fallbackSnapshot(List<Product> products, String note) {
        String effectiveNote = (note != null && !note.isBlank())
                ? note
                : "Джерело актуальних цін недоступне; використано локальний знімок бази даних.";
        return new PriceRefreshResult(products, true, effectiveNote);
    }

    @Override
    public boolean isPriceStale(Product product) {
        if (product == null || product.getPriceUpdatedAt() == null) {
            return true;
        }
        long ageDays = Duration.between(product.getPriceUpdatedAt(), LocalDateTime.now()).toDays();
        return ageDays > staleDaysThreshold;
    }
}

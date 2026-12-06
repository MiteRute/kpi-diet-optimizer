package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.PriceProvider;
import com.dietoptimizer.price.PriceProvider.PriceRefreshResult;
import com.dietoptimizer.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Daily background sync that refreshes all catalog product prices from Silpo MCP
 * when {@code app.silpo.scheduled-sync-enabled=true}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SilpoPriceSyncScheduler {

    private final SilpoProperties silpoProperties;
    private final ProductRepository productRepository;
    private final PriceProvider priceProvider;

    @Scheduled(cron = "${app.silpo.scheduled-sync-cron:0 0 6 * * *}")
    @Transactional
    public void syncAllProductPrices() {
        if (!silpoProperties.isEnabled() || !silpoProperties.isScheduledSyncEnabled()) {
            return;
        }

        List<Product> products = productRepository.findAllByOrderByIdAsc();
        if (products.isEmpty()) {
            return;
        }

        log.info("Starting scheduled Silpo MCP price sync for {} catalog products", products.size());
        PriceRefreshResult result = priceProvider.refreshPrices(products);
        if (!result.usedFallbackSnapshot()) {
            productRepository.saveAll(result.updatedProducts());
            log.info("Scheduled Silpo MCP price sync finished: {}", result.note());
        } else {
            log.warn("Scheduled Silpo MCP price sync fell back to local snapshot: {}", result.note());
        }
    }
}

package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.ProductOfferSyncService;
import com.dietoptimizer.price.ProductOfferSyncService.OfferSyncResult;
import com.dietoptimizer.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Daily background sync of real Silpo offers for the whole catalog
 * when {@code app.silpo.scheduled-sync-enabled=true}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SilpoPriceSyncScheduler {

    private final SilpoProperties silpoProperties;
    private final ProductRepository productRepository;
    private final ProductOfferSyncService offerSyncService;

    @Scheduled(cron = "${app.silpo.scheduled-sync-cron:0 0 6 * * *}")
    public void syncAllProductPrices() {
        if (!silpoProperties.isEnabled() || !silpoProperties.isScheduledSyncEnabled()) {
            return;
        }
        List<Product> products = productRepository.findAllByOrderByIdAsc();
        if (products.isEmpty()) {
            return;
        }
        log.info("Starting scheduled Silpo offer sync for {} catalog products", products.size());
        OfferSyncResult result = offerSyncService.syncOffers(products);
        if (result.usedFallback()) {
            log.warn("Scheduled Silpo offer sync fell back to stored prices: {}", result.note());
        } else {
            log.info("Scheduled Silpo offer sync finished: {}", result.note());
        }
    }
}

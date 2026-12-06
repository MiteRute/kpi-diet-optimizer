package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.ProductOfferSyncService;
import com.dietoptimizer.price.ProductOfferSyncService.OfferSyncResult;
import com.dietoptimizer.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Нічна синхронізація оновлює лише пропозиції (product_offers через {@link ProductOfferSyncService})
 * і не має доступу до планів, кошиків чи їхніх сум.
 */
@ExtendWith(MockitoExtension.class)
class SilpoPriceSyncSchedulerTest {

    @Mock private ProductRepository productRepository;
    @Mock private ProductOfferSyncService offerSyncService;

    @Test
    @DisplayName("Nightly sync only calls syncOffers for the catalog and touches nothing else")
    void nightlySyncOnlyUpdatesOffers() {
        SilpoProperties properties = new SilpoProperties();
        properties.setEnabled(true);
        properties.setScheduledSyncEnabled(true);
        List<Product> catalog = List.of(Product.builder().id(13L).name("Гречка").build());
        when(productRepository.findAllByOrderByIdAsc()).thenReturn(catalog);
        when(offerSyncService.syncOffers(catalog)).thenReturn(new OfferSyncResult(1, false, "ok"));

        new SilpoPriceSyncScheduler(properties, productRepository, offerSyncService).syncAllProductPrices();

        verify(offerSyncService).syncOffers(catalog);
        verifyNoMoreInteractions(offerSyncService);
        verify(productRepository).findAllByOrderByIdAsc();
        verifyNoMoreInteractions(productRepository);
    }

    @Test
    @DisplayName("Scheduler and offer sync depend on no plan/cart repository or plan service")
    void syncHasNoAccessToPlansOrCarts() {
        List<String> types = Arrays.stream(SilpoPriceSyncScheduler.class.getDeclaredFields())
                .map(f -> f.getType().getSimpleName()).toList();
        List<String> syncTypes = Arrays.stream(ProductOfferSyncService.class.getDeclaredFields())
                .map(f -> f.getType().getSimpleName()).toList();
        assertThat(types)
                .noneMatch(n -> n.contains("MealPlan") || n.contains("ShoppingCart"));
        assertThat(syncTypes)
                .noneMatch(n -> n.contains("MealPlan") || n.contains("ShoppingCart") || n.equals("ProductRepository"));
    }
}

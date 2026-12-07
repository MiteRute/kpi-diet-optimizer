package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.ProductOffer;
import com.dietoptimizer.price.ProductOfferSyncService.OfferSyncResult;
import com.dietoptimizer.price.silpo.*;
import com.dietoptimizer.repository.ProductOfferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductOfferSyncServiceTest {

    @Mock private SilpoMcpClient silpoMcpClient;
    @Mock private ProductOfferRepository offerRepository;

    private SilpoProperties properties;
    private ProductOfferSyncService service;
    private Product buckwheat;

    @BeforeEach
    void setUp() {
        properties = new SilpoProperties();
        properties.setEnabled(true);
        service = new ProductOfferSyncService(properties, silpoMcpClient, new SilpoPriceMatcher(), offerRepository);
        buckwheat = Product.builder()
                .id(13L).name("Гречка").silpoSearchQuery("Крупа гречана ядриця")
                .packageSizeG(1000).priceUah(new BigDecimal("60.00")).unitWeightG(1)
                .priceUpdatedAt(LocalDateTime.now().minusDays(30))
                .build();
    }

    @Test
    @DisplayName("Disabled Silpo: nothing changes, fallback flag returned")
    void disabled() {
        properties.setEnabled(false);
        OfferSyncResult r = service.syncOffers(List.of(buckwheat));
        assertThat(r.usedFallback()).isTrue();
        verifyNoInteractions(silpoMcpClient, offerRepository);
    }

    @Test
    @DisplayName("Missing tokens file: nothing changes, fallback flag returned")
    void noTokens() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(false);
        OfferSyncResult r = service.syncOffers(List.of(buckwheat));
        assertThat(r.usedFallback()).isTrue();
        assertThat(r.note()).contains("токенів");
        verify(silpoMcpClient, never()).getStoreContext();
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("MCP error: nothing saved, fallback flag returned")
    void mcpError() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(true);
        when(silpoMcpClient.getStoreContext()).thenThrow(new SilpoMcpException("OAuth refresh failed", 401));
        OfferSyncResult r = service.syncOffers(List.of(buckwheat));
        assertThat(r.usedFallback()).isTrue();
        verify(offerRepository, never()).saveAll(anyList());
        assertThat(buckwheat.getPriceUah()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("Upserts real offers by external id and marks missing ones unavailable; catalog price untouched")
    @SuppressWarnings("unchecked")
    void upsertsAndMarksMissingUnavailable() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(true);
        StoreContext ctx = new StoreContext("br-1", false, "DeliveryHome", null, null, Instant.now());
        when(silpoMcpClient.getStoreContext()).thenReturn(ctx);
        when(silpoMcpClient.findProductsBatch(any(), anyList())).thenReturn(Map.of(
                "Крупа гречана ядриця", List.of(
                        new SilpoProductCandidate(101L, "Крупа гречана ядриця Х", new BigDecimal("52.00"), false, "800г", true, 5.0),
                        new SilpoProductCandidate(102L, "Крупа гречана ядриця Y", new BigDecimal("60.00"), false, "850г", true, 3.0,
                                new BigDecimal("66.00"), "krupa-hrechana-yadrytsia-y-102", true)
                )));

        ProductOffer existingKept = ProductOffer.builder().id(1L).product(buckwheat).silpoExternalId(101L)
                .title("old").packageSizeG(800).priceUah(new BigDecimal("55.00")).isAvailable(true)
                .priceUpdatedAt(LocalDateTime.now().minusDays(3)).build();
        ProductOffer existingGone = ProductOffer.builder().id(2L).product(buckwheat).silpoExternalId(999L)
                .title("gone").packageSizeG(1000).priceUah(new BigDecimal("70.00")).isAvailable(true)
                .priceUpdatedAt(LocalDateTime.now().minusDays(3)).build();
        when(offerRepository.findByProductIdIn(any())).thenReturn(new ArrayList<>(List.of(existingKept, existingGone)));

        OfferSyncResult r = service.syncOffers(List.of(buckwheat));

        assertThat(r.usedFallback()).isFalse();
        assertThat(r.updatedProducts()).isEqualTo(1);
        ArgumentCaptor<List<ProductOffer>> saved = ArgumentCaptor.forClass(List.class);
        verify(offerRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(3);

        assertThat(existingKept.getPriceUah()).isEqualByComparingTo("52.00");
        assertThat(existingKept.getTitle()).isEqualTo("Крупа гречана ядриця Х");
        assertThat(existingKept.getPriceUpdatedAt()).isAfter(LocalDateTime.now().minusMinutes(1));
        assertThat(existingGone.getIsAvailable()).isFalse();

        ProductOffer created = saved.getValue().stream()
                .filter(o -> Long.valueOf(102L).equals(o.getSilpoExternalId())).findFirst().orElseThrow();
        assertThat(created.getId()).isNull();
        assertThat(created.getPackageSizeG()).isEqualTo(850);
        assertThat(created.getOldPriceUah()).isEqualByComparingTo("66.00");
        // slug → посилання на товар, stock → не більше 3 упаковок
        assertThat(created.getSlug()).isEqualTo("krupa-hrechana-yadrytsia-y-102");
        assertThat(created.productUrl()).isEqualTo("https://silpo.ua/product/krupa-hrechana-yadrytsia-y-102");
        assertThat(created.getStock()).isEqualByComparingTo("3");
        assertThat(created.maxPackages()).isEqualTo(3);
        // Без поля stock у відповіді залишок невідомий — без обмеження
        assertThat(existingKept.getStock()).isNull();
        assertThat(existingKept.maxPackages()).isNull();

        // Catalog fallback offer is not rewritten by the sync
        assertThat(buckwheat.getPriceUah()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("Empty Silpo answer for a product keeps its stored offers")
    void emptyAnswerKeepsStoredOffers() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(true);
        when(silpoMcpClient.getStoreContext()).thenReturn(new StoreContext("br-1", false, "DeliveryHome", null, null, Instant.now()));
        when(silpoMcpClient.findProductsBatch(any(), anyList())).thenReturn(Map.of());
        ProductOffer stored = ProductOffer.builder().id(1L).product(buckwheat).silpoExternalId(101L)
                .title("Гречка").packageSizeG(800).priceUah(new BigDecimal("55.00")).isAvailable(true)
                .priceUpdatedAt(LocalDateTime.now().minusDays(3)).build();
        when(offerRepository.findByProductIdIn(any())).thenReturn(List.of(stored));

        OfferSyncResult r = service.syncOffers(List.of(buckwheat));

        assertThat(r.usedFallback()).isTrue();
        assertThat(stored.getIsAvailable()).isTrue();
    }

    @Test
    @DisplayName("Product with matching disabled: not searched, its stored offers become unavailable, not due for sync")
    @SuppressWarnings("unchecked")
    void matchingDisabledProduct() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(true);
        Product beef = Product.builder().id(3L).name("Яловичина нежирна (м'якоть)").packageSizeG(500)
                .priceUah(new BigDecimal("165.00")).silpoMatchEnabled(false).build();
        ProductOffer readyDish = ProductOffer.builder().id(7L).product(beef).silpoExternalId(70L)
                .title("Яловичина по-бургундськи").packageSizeG(350).priceUah(new BigDecimal("269.00"))
                .isAvailable(true).priceUpdatedAt(java.time.LocalDateTime.now()).build();
        when(offerRepository.findByProductIdIn(any())).thenReturn(List.of(readyDish));

        OfferSyncResult r = service.syncOffers(List.of(beef));

        assertThat(r.usedFallback()).isTrue();
        assertThat(readyDish.getIsAvailable()).isFalse();
        verify(silpoMcpClient, never()).findProductsBatch(any(), anyList());
        assertThat(service.productsDueForSync(List.of(beef))).isEmpty();
    }

    @Test
    @DisplayName("Stock in packages: packaged = floor(stock), weighted = floor(stock kg * 1000 / step)")
    void stockToPackages() {
        ProductOffer packaged = ProductOffer.builder().packageSizeG(420).isWeighted(false)
                .stock(new BigDecimal("3.000")).build();
        ProductOffer weighted = ProductOffer.builder().packageSizeG(300).isWeighted(true)
                .stock(new BigDecimal("1.250")).build();
        ProductOffer none = ProductOffer.builder().packageSizeG(420).isWeighted(false)
                .stock(BigDecimal.ZERO).build();
        assertThat(packaged.maxPackages()).isEqualTo(3);
        assertThat(weighted.maxPackages()).isEqualTo(4);
        assertThat(none.maxPackages()).isZero();
    }
}

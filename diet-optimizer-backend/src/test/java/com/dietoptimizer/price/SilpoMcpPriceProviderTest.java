package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.PriceProvider.PriceRefreshResult;
import com.dietoptimizer.price.silpo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SilpoMcpPriceProviderTest {

    @Mock
    private SilpoMcpClient silpoMcpClient;

    private SilpoProperties properties;
    private LocalSnapshotPriceProvider localFallback;
    private SilpoMcpPriceProvider provider;

    private Product chicken;
    private Product milk;

    @BeforeEach
    void setUp() {
        properties = new SilpoProperties();
        properties.setEnabled(true);
        properties.setTokensFile(".silpo-tokens.json");

        localFallback = new LocalSnapshotPriceProvider(7L, true, 4.0);
        provider = new SilpoMcpPriceProvider(properties, silpoMcpClient, new SilpoPriceMatcher(), localFallback);

        chicken = Product.builder()
                .id(1L)
                .name("Куряче філе охолоджене")
                .packageSizeG(700)
                .priceUah(new BigDecimal("139.00"))
                .priceUpdatedAt(LocalDateTime.now().minusDays(10))
                .source("SILPO_SNAPSHOT")
                .unitWeightG(1)
                .build();

        milk = Product.builder()
                .id(9L)
                .name("Молоко 2.5%")
                .packageSizeG(900)
                .priceUah(new BigDecimal("48.90"))
                .priceUpdatedAt(LocalDateTime.now().minusDays(10))
                .source("SILPO_SNAPSHOT")
                .displayUnit("мл")
                .unitWeightG(1)
                .silpoExternalId(777001L)
                .silpoSearchQuery("Молоко пастеризоване 2.5%")
                .build();
    }

    @Test
    @DisplayName("Falls back cleanly without mutating prices when app.silpo.enabled=false")
    void fallsBackWhenDisabled() {
        properties.setEnabled(false);

        PriceRefreshResult result = provider.refreshPrices(List.of(chicken));

        assertThat(result.usedFallbackSnapshot()).isTrue();
        assertThat(chicken.getPriceUah()).isEqualByComparingTo("139.00");
        assertThat(chicken.getSource()).isEqualTo("SILPO_SNAPSHOT");
        verifyNoInteractions(silpoMcpClient);
    }

    @Test
    @DisplayName("Falls back cleanly without mutating prices when tokens file is absent")
    void fallsBackWhenTokensFileMissing() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(false);

        PriceRefreshResult result = provider.refreshPrices(List.of(chicken));

        assertThat(result.usedFallbackSnapshot()).isTrue();
        assertThat(result.note()).contains("токенів");
        assertThat(chicken.getPriceUah()).isEqualByComparingTo("139.00");
        verify(silpoMcpClient, never()).getStoreContext();
    }

    @Test
    @DisplayName("Falls back cleanly when MCP client throws network or OAuth exception")
    void fallsBackOnMcpError() {
        when(silpoMcpClient.hasTokensFile()).thenReturn(true);
        when(silpoMcpClient.getStoreContext()).thenThrow(new SilpoMcpException("OAuth refresh failed", 401));

        PriceRefreshResult result = provider.refreshPrices(List.of(chicken));

        assertThat(result.usedFallbackSnapshot()).isTrue();
        assertThat(chicken.getPriceUah()).isEqualByComparingTo("139.00");
        assertThat(chicken.getSource()).isEqualTo("SILPO_SNAPSHOT");
    }

    @Test
    @DisplayName("Searches by silpoSearchQuery/name to catch cheaper promos and updates silpoExternalId to winner")
    void updatesPricesWithCheapestPromoAndUpdatesExternalId() {
        StoreContext ctx = new StoreContext(
                "branch-1", false, "DeliveryHome",
                "2026-11-30T15:00:00Z", "2026-11-30T17:00:00Z", Instant.now()
        );
        when(silpoMcpClient.hasTokensFile()).thenReturn(true);
        when(silpoMcpClient.getStoreContext()).thenReturn(ctx);

        // Searches always use silpoSearchQuery / product.name (never locked to old silpoExternalId 777001)
        when(silpoMcpClient.findProductsBatch(
                eq(ctx),
                eq(List.of("Куряче філе охолоджене", "Молоко пастеризоване 2.5%"))
        )).thenReturn(Map.of(
                "Куряче філе охолоджене", List.of(
                        new SilpoProductCandidate(
                                90101L, "Філе куряче охолоджене", new BigDecimal("210.00"),
                                true, "100г", true, 12.0
                        )
                ),
                "Молоко пастеризоване 2.5%", List.of(
                        new SilpoProductCandidate(
                                777001L, "Молоко пастеризоване 2.5% ТМ Б", new BigDecimal("60.00"),
                                false, "0.9л", true, 15.0
                        ),
                        new SilpoProductCandidate(
                                888002L, "Молоко пастеризоване 2.5% ТМ А", new BigDecimal("40.00"),
                                false, "0.9л", true, 20.0
                        )
                )
        ));

        PriceRefreshResult result = provider.refreshPrices(List.of(chicken, milk));

        assertThat(result.usedFallbackSnapshot()).isFalse();
        assertThat(result.note()).isEqualTo("Оновлено 2 з 2 цін із каталогу Сільпо (MCP)");

        // Chicken: 210.00 * 700 / 1000 = 147.00, externalId persisted
        assertThat(chicken.getPriceUah()).isEqualByComparingTo("147.00");
        assertThat(chicken.getSource()).isEqualTo("SILPO_MCP");
        assertThat(chicken.getSilpoExternalId()).isEqualTo(90101L);
        assertThat(provider.isPriceStale(chicken)).isFalse();

        // Milk: promo brand A (40.00) beats previous SKU 777001 (60.00); silpoExternalId updated to 888002L for audit
        assertThat(milk.getPriceUah()).isEqualByComparingTo("40.00");
        assertThat(milk.getSource()).isEqualTo("SILPO_MCP");
        assertThat(milk.getSilpoExternalId()).isEqualTo(888002L);
        assertThat(provider.isPriceStale(milk)).isFalse();
    }
}

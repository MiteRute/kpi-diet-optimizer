package com.dietoptimizer.service;

import com.dietoptimizer.dto.catalog.ProductResponse;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.ProductOffer;
import com.dietoptimizer.price.PriceProvider;
import com.dietoptimizer.repository.ProductOfferRepository;
import com.dietoptimizer.repository.ProductRepository;
import com.dietoptimizer.repository.RecipeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Опорна ціна за кг: найдешевша свіжа доступна пропозиція, інакше ціна каталогу. */
class CatalogReferencePriceTest {

    private static Product product(long id, int size, String price) {
        return Product.builder().id(id).name("P" + id).packageSizeG(size).priceUah(new BigDecimal(price))
                .proteinPer100g(BigDecimal.TEN).fatPer100g(BigDecimal.ONE).carbsPer100g(BigDecimal.TEN)
                .fiberPer100g(BigDecimal.ZERO).priceUpdatedAt(LocalDateTime.now()).build();
    }

    private static ProductOffer offer(Product p, int size, String price, LocalDateTime updatedAt) {
        return ProductOffer.builder().product(p).title("o").packageSizeG(size).priceUah(new BigDecimal(price))
                .isAvailable(true).priceUpdatedAt(updatedAt).build();
    }

    @Test
    @DisplayName("Cheapest fresh offer per kg wins; stale offers and products without offers use the catalog price")
    void referencePrice() {
        ProductRepository products = mock(ProductRepository.class);
        ProductOfferRepository offers = mock(ProductOfferRepository.class);
        PriceProvider priceProvider = mock(PriceProvider.class);
        LocalDateTime fresh = LocalDateTime.now();
        LocalDateTime old = fresh.minusDays(30);
        when(priceProvider.isStale(fresh)).thenReturn(false);
        when(priceProvider.isStale(old)).thenReturn(true);

        Product buckwheat = product(1, 1000, "43.00");
        Product rice = product(2, 1000, "60.00");
        Product oil = product(3, 500, "40.00");
        when(products.findAllByOrderByIdAsc()).thenReturn(List.of(buckwheat, rice, oil));
        when(offers.findByProductIdInAndIsAvailableTrue(any())).thenReturn(List.of(
                offer(buckwheat, 1000, "94.99", fresh),
                offer(buckwheat, 800, "52.00", fresh),   // 65.00 / кг — найдешевша
                offer(buckwheat, 1000, "30.00", old),    // застаріла — не враховується
                offer(rice, 1000, "20.00", old)));       // лише застаріла -> ціна каталогу

        List<ProductResponse> r = new CatalogService(products, mock(RecipeRepository.class), priceProvider, offers)
                .getProducts(null);

        assertThat(r.get(0).referencePricePerKgUah()).isEqualByComparingTo("65.00");
        assertThat(r.get(1).referencePricePerKgUah()).isEqualByComparingTo("60.00");
        assertThat(r.get(2).referencePricePerKgUah()).isEqualByComparingTo("80.00");
        // Ціна каталогу (якір захисту ×4) не змінюється
        assertThat(r.get(0).priceUah()).isEqualByComparingTo("43.00");
    }
}

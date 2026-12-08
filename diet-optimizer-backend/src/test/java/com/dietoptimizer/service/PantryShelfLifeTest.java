package com.dietoptimizer.service;

import com.dietoptimizer.model.PantryItem;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class PantryShelfLifeTest {

    private static final LocalDateTime ADDED = LocalDateTime.of(2026, 12, 1, 10, 0);

    private static PantryItem item(ShelfLifeCategory category, Boolean perishable) {
        Product p = Product.builder().id(1L).name("x").shelfLifeCategory(category).isPerishable(perishable).build();
        return PantryItem.builder().product(p).quantityG(100).addedAt(ADDED).build();
    }

    @Test
    @DisplayName("SHORT expires after 3 days, MEDIUM after 14, LONG never")
    void expiryByCategory() {
        PantryItem shortItem = item(ShelfLifeCategory.SHORT, true);
        assertThat(PantryShelfLife.expiresAt(shortItem.getProduct(), ADDED)).isEqualTo(ADDED.plusDays(3));
        assertThat(PantryShelfLife.isExpired(shortItem, ADDED.plusDays(3))).isFalse();
        assertThat(PantryShelfLife.isExpired(shortItem, ADDED.plusDays(3).plusMinutes(1))).isTrue();

        PantryItem mediumItem = item(ShelfLifeCategory.MEDIUM, false);
        assertThat(PantryShelfLife.isExpired(mediumItem, ADDED.plusDays(13))).isFalse();
        assertThat(PantryShelfLife.isExpired(mediumItem, ADDED.plusDays(15))).isTrue();

        PantryItem longItem = item(ShelfLifeCategory.LONG, false);
        assertThat(PantryShelfLife.expiresAt(longItem.getProduct(), ADDED)).isNull();
        assertThat(PantryShelfLife.isExpired(longItem, ADDED.plusYears(3))).isFalse();
    }

    @Test
    @DisplayName("Without a category a perishable product counts as SHORT, otherwise LONG")
    void fallbackCategory() {
        assertThat(PantryShelfLife.isExpired(item(null, true), ADDED.plusDays(4))).isTrue();
        assertThat(PantryShelfLife.isExpired(item(null, false), ADDED.plusDays(400))).isFalse();
    }
}

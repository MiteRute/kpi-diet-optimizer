package com.dietoptimizer.service;

import com.dietoptimizer.model.PantryItem;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.time.LocalDateTime;

/**
 * Термін придатності домашніх запасів від pantry_items.added_at: SHORT 3 дні, MEDIUM 14 днів, LONG без терміну.
 * Прострочений запис не враховується в розрахунку плану, але лишається в списку з позначкою «Термін минув».
 */
public final class PantryShelfLife {

    public static final int SHORT_DAYS = 3;
    public static final int MEDIUM_DAYS = 14;

    private PantryShelfLife() {
    }

    /** Категорія зберігання продукту; без явної категорії: швидкопсувний = SHORT, інакше LONG. */
    public static ShelfLifeCategory category(Product product) {
        if (product.getShelfLifeCategory() != null) {
            return product.getShelfLifeCategory();
        }
        return Boolean.TRUE.equals(product.getIsPerishable()) ? ShelfLifeCategory.SHORT : ShelfLifeCategory.LONG;
    }

    /** Коли запас стає непридатним; null = без терміну (LONG або дата невідома). */
    public static LocalDateTime expiresAt(Product product, LocalDateTime addedAt) {
        if (addedAt == null) {
            return null;
        }
        return switch (category(product)) {
            case SHORT -> addedAt.plusDays(SHORT_DAYS);
            case MEDIUM -> addedAt.plusDays(MEDIUM_DAYS);
            case LONG -> null;
        };
    }

    /**
     * Скільки перших днів плану (0..7) запас ще придатний: страва дня d може взяти запас, лише якщо дата
     * дня d не пізніша за дату терміну E. Без терміну: 7.
     */
    public static int usableDaysInPlan(PantryItem item, java.time.LocalDate planStart) {
        LocalDateTime expiresAt = expiresAt(item.getProduct(), item.getAddedAt());
        if (expiresAt == null || planStart == null) {
            return 7;
        }
        long days = java.time.temporal.ChronoUnit.DAYS.between(planStart, expiresAt.toLocalDate()) + 1;
        return (int) Math.max(0, Math.min(7, days));
    }

    public static boolean isExpired(PantryItem item, LocalDateTime now) {
        LocalDateTime expiresAt = expiresAt(item.getProduct(), item.getAddedAt());
        return expiresAt != null && now.isAfter(expiresAt);
    }
}

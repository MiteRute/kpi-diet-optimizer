package com.dietoptimizer.price.silpo;

import java.math.BigDecimal;

/**
 * Normalized representation of a product item returned by Silpo MCP search tools.
 * {@code price} — ціна упаковки (для вагового товару — за кг); {@code oldPrice} — ціна до акції
 * (поле {@code oldPrice} відповіді Сільпо, null без акції).
 */
public record SilpoProductCandidate(
        Long externalId,
        String title,
        BigDecimal price,
        boolean weighted,
        String displayRatio,
        boolean available,
        double stock,
        BigDecimal oldPrice,
        /** Slug сторінки товару (https://silpo.ua/product/{slug}); null, якщо не прийшов. */
        String slug,
        /** true — поле {@code stock} було у відповіді (інакше {@code stock} — лише ознака доступності). */
        boolean stockReported
) {
    public SilpoProductCandidate(Long externalId, String title, BigDecimal price, boolean weighted,
                                 String displayRatio, boolean available, double stock) {
        this(externalId, title, price, weighted, displayRatio, available, stock, null, null, false);
    }

    public SilpoProductCandidate(Long externalId, String title, BigDecimal price, boolean weighted,
                                 String displayRatio, boolean available, double stock, BigDecimal oldPrice) {
        this(externalId, title, price, weighted, displayRatio, available, stock, oldPrice, null, false);
    }

    /** Залишок, якщо Сільпо його повідомив. */
    public BigDecimal reportedStock() {
        return stockReported ? BigDecimal.valueOf(stock) : null;
    }
}

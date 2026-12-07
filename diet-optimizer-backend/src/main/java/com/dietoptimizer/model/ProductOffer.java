package com.dietoptimizer.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Реальна пропозиція магазину (товар Сільпо з власною упаковкою та ціною) для продукту-інгредієнта. */
@Entity
@Table(name = "product_offers")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "silpo_external_id")
    private Long silpoExternalId;

    @Column(nullable = false)
    private String title;

    /** Вага упаковки, г (для вагового товару — крок продукту). */
    @Column(name = "package_size_g", nullable = false)
    private Integer packageSizeG;

    @Column(name = "price_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceUah;

    /** Ціна до акції, якщо магазин її віддає. */
    @Column(name = "old_price_uah", precision = 10, scale = 2)
    private BigDecimal oldPriceUah;

    @Column(name = "is_weighted", nullable = false)
    @Builder.Default
    private Boolean isWeighted = false;

    @Column(name = "is_available", nullable = false)
    @Builder.Default
    private Boolean isAvailable = true;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String source = "SILPO_MCP";

    @Column(name = "price_updated_at", nullable = false)
    private LocalDateTime priceUpdatedAt;

    /** Slug сторінки товару: https://silpo.ua/product/{slug}. */
    @Column(name = "slug")
    private String slug;

    /** Залишок у магазині кошика (фасований — штук, ваговий — кг); null — невідомо. */
    @Column(name = "stock", precision = 12, scale = 3)
    private BigDecimal stock;

    /**
     * Скільки упаковок цієї пропозиції можна купити за залишком: фасований — ⌊stock⌋,
     * ваговий — ⌊stock·1000 / package_size_g⌋; null — без обмеження (залишок невідомий).
     */
    public Integer maxPackages() {
        if (stock == null || packageSizeG == null || packageSizeG <= 0) {
            return null;
        }
        if (stock.signum() <= 0) {
            return 0;
        }
        BigDecimal units = Boolean.TRUE.equals(isWeighted)
                ? stock.multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(packageSizeG), 0, java.math.RoundingMode.FLOOR)
                : stock.setScale(0, java.math.RoundingMode.FLOOR);
        return units.min(BigDecimal.valueOf(Integer.MAX_VALUE)).intValue();
    }

    public String productUrl() {
        return slug == null || slug.isBlank() ? null : "https://silpo.ua/product/" + slug;
    }
}

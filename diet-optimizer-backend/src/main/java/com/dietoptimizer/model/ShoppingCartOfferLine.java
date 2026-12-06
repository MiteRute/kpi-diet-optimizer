package com.dietoptimizer.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/** Куплена пропозиція всередині рядка кошика: знімок назви, упаковки та ціни на момент формування. */
@Entity
@Table(name = "shopping_cart_offer_lines")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShoppingCartOfferLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cart_item_id", nullable = false)
    private ShoppingCartItem cartItem;

    /** Посилання на пропозицію; null для резервної пропозиції каталогу або видаленої пропозиції. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "offer_id")
    private ProductOffer offer;

    @Column(nullable = false)
    private String title;

    @Column(name = "package_size_g", nullable = false)
    private Integer packageSizeG;

    @Column(name = "unit_price_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPriceUah;

    @Column(name = "old_price_uah", precision = 10, scale = 2)
    private BigDecimal oldPriceUah;

    @Column(name = "is_weighted", nullable = false)
    @Builder.Default
    private Boolean isWeighted = false;

    @Column(name = "packages_to_buy", nullable = false)
    private Integer packagesToBuy;

    @Column(name = "total_cost_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalCostUah;

    @Column(name = "is_price_stale", nullable = false)
    @Builder.Default
    private Boolean isPriceStale = false;
}

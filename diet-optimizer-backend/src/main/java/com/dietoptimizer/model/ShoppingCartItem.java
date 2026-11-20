package com.dietoptimizer.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "shopping_cart_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShoppingCartItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private MealPlan plan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "packages_to_buy", nullable = false)
    private Integer packagesToBuy;

    @Column(name = "total_needed_g", nullable = false)
    private Integer totalNeededG;

    @Column(name = "pantry_used_g", nullable = false)
    private Integer pantryUsedG;

    @Column(name = "leftover_g", nullable = false)
    private Integer leftoverG;

    @Column(name = "total_cost_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalCostUah;

    @Column(name = "is_price_stale", nullable = false)
    @Builder.Default
    private Boolean isPriceStale = false;
}

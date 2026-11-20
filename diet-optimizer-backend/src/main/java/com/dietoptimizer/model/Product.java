package com.dietoptimizer.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "products")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(name = "package_size_g", nullable = false)
    private Integer packageSizeG;

    @Column(name = "price_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceUah;

    @Column(name = "calories_per_100g", nullable = false, precision = 7, scale = 2)
    private BigDecimal caloriesPer100g;

    @Column(name = "protein_per_100g", nullable = false, precision = 6, scale = 2)
    private BigDecimal proteinPer100g;

    @Column(name = "fat_per_100g", nullable = false, precision = 6, scale = 2)
    private BigDecimal fatPer100g;

    @Column(name = "carbs_per_100g", nullable = false, precision = 6, scale = 2)
    private BigDecimal carbsPer100g;

    @Column(name = "price_updated_at", nullable = false)
    private LocalDateTime priceUpdatedAt;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String source = "SILPO_SNAPSHOT";
}

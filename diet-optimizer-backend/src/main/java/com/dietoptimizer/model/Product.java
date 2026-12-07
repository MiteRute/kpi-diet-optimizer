package com.dietoptimizer.model;

import com.dietoptimizer.model.enums.ShelfLifeCategory;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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

    @Column(name = "fiber_per_100g", nullable = false, precision = 6, scale = 2)
    @Builder.Default
    private BigDecimal fiberPer100g = BigDecimal.ZERO;

    @Column(name = "allergen_tags", nullable = false, length = 128)
    @Builder.Default
    private String allergenTagsRaw = "";

    @Column(name = "price_updated_at", nullable = false)
    private LocalDateTime priceUpdatedAt;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String source = "SILPO_SNAPSHOT";

    @Column(name = "is_perishable", nullable = false)
    @Builder.Default
    private Boolean isPerishable = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "shelf_life_category", nullable = false, length = 16)
    @Builder.Default
    private ShelfLifeCategory shelfLifeCategory = ShelfLifeCategory.SHORT;

    @Column(name = "display_unit", nullable = false, length = 16)
    @Builder.Default
    private String displayUnit = "г";

    @Column(name = "unit_weight_g", nullable = false)
    @Builder.Default
    private Integer unitWeightG = 1;

    /**
     * Вага однієї штуки для товарів Сільпо з displayRatio «шт» (V23): «Авокадо Хасс стиглий» 51,49 ₴/шт → 200 г.
     * NULL — штучні товари без ваги пропускаються (або використовується unit_weight_g, якщо він > 1).
     */
    @Column(name = "piece_weight_g")
    private Integer pieceWeightG;

    @Column(name = "is_weighted", nullable = false)
    @Builder.Default
    private Boolean isWeighted = false;

    @Column(name = "silpo_external_id")
    private Long silpoExternalId;

    @Column(name = "silpo_search_query", length = 255)
    private String silpoSearchQuery;

    /** false — пропозиції Сільпо не шукаються, продукт купується упаковкою каталогу. */
    @Column(name = "silpo_match_enabled", nullable = false)
    @Builder.Default
    private Boolean silpoMatchEnabled = true;

    public boolean isSilpoMatchEnabled() {
        return !Boolean.FALSE.equals(silpoMatchEnabled);
    }

    public boolean isWeighted() {
        return Boolean.TRUE.equals(isWeighted);
    }

    public List<String> getAllergenTags() {
        if (allergenTagsRaw == null || allergenTagsRaw.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(allergenTagsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}

package com.dietoptimizer.model;

import com.dietoptimizer.model.enums.PrepType;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Entity
@Table(name = "nutrition_profiles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NutritionProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "target_calories", nullable = false)
    private Integer targetCalories;

    @Column(name = "min_protein", nullable = false)
    private Integer minProtein;

    @Column(name = "max_protein", nullable = false)
    private Integer maxProtein;

    @Column(name = "min_fat", nullable = false)
    private Integer minFat;

    @Column(name = "max_fat", nullable = false)
    private Integer maxFat;

    @Column(name = "min_carbs", nullable = false)
    private Integer minCarbs;

    @Column(name = "max_carbs", nullable = false)
    private Integer maxCarbs;

    @Column(name = "max_weekly_budget_uah", nullable = false, precision = 10, scale = 2)
    private BigDecimal maxWeeklyBudgetUah;

    @Column(name = "max_cook_time_min", nullable = false)
    private Integer maxCookTimeMin;

    @Column(name = "meals_per_day", nullable = false)
    private Integer mealsPerDay;

    @Column(name = "allowed_prep_types", nullable = false, columnDefinition = "TEXT")
    private String allowedPrepTypesRaw;

    @Column(name = "excluded_product_ids", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String excludedProductIdsRaw = "";

    @Column(name = "priority_cost", nullable = false)
    private Integer priorityCost;

    @Column(name = "priority_macros", nullable = false)
    private Integer priorityMacros;

    @Column(name = "priority_time", nullable = false)
    private Integer priorityTime;

    @Column(name = "priority_variety", nullable = false)
    private Integer priorityVariety;

    public Set<PrepType> getAllowedPrepTypes() {
        if (allowedPrepTypesRaw == null || allowedPrepTypesRaw.isBlank()) {
            return EnumSet.noneOf(PrepType.class);
        }
        return Arrays.stream(allowedPrepTypesRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(PrepType::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(PrepType.class)));
    }

    public void setAllowedPrepTypes(Collection<PrepType> prepTypes) {
        if (prepTypes == null || prepTypes.isEmpty()) {
            this.allowedPrepTypesRaw = "";
        } else {
            this.allowedPrepTypesRaw = prepTypes.stream()
                    .map(Enum::name)
                    .distinct()
                    .collect(Collectors.joining(","));
        }
    }

    public Set<Long> getExcludedProductIds() {
        if (excludedProductIdsRaw == null || excludedProductIdsRaw.isBlank()) {
            return Collections.emptySet();
        }
        return Arrays.stream(excludedProductIdsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::valueOf)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public void setExcludedProductIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            this.excludedProductIdsRaw = "";
        } else {
            this.excludedProductIdsRaw = ids.stream()
                    .filter(Objects::nonNull)
                    .distinct()
                    .map(String::valueOf)
                    .collect(Collectors.joining(","));
        }
    }
}

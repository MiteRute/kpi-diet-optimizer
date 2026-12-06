package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.ShelfLifeCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;

class VarietyLimitsTest {

    @Test
    @DisplayName("Maps variety priority to the weekly repeat limit (5,4 -> 2; 3 -> 3; 2 -> 4; 1 -> none)")
    void shouldMapPriorityToBaseLimit() {
        assertThat(VarietyLimits.baseLimit(5)).isEqualTo(OptionalInt.of(2));
        assertThat(VarietyLimits.baseLimit(4)).isEqualTo(OptionalInt.of(2));
        assertThat(VarietyLimits.baseLimit(3)).isEqualTo(OptionalInt.of(3));
        assertThat(VarietyLimits.baseLimit(2)).isEqualTo(OptionalInt.of(4));
        assertThat(VarietyLimits.baseLimit(1)).isEmpty();
        // out of range -> neutral 3
        assertThat(VarietyLimits.baseLimit(0)).isEqualTo(OptionalInt.of(3));
        assertThat(VarietyLimits.baseLimit(9)).isEqualTo(OptionalInt.of(3));
    }

    @Test
    @DisplayName("Relaxes the limit to ceil(slots / recipes) when too few eligible recipes exist")
    void shouldRelaxLimitWhenTooFewRecipes() {
        // 7 dinners, 21 recipes -> base limit kept
        assertThat(VarietyLimits.effectiveLimit(5, 7, 21)).isEqualTo(OptionalInt.of(2));
        // 7 dinners, 3 recipes -> need at least ceil(7/3) = 3
        assertThat(VarietyLimits.effectiveLimit(5, 7, 3)).isEqualTo(OptionalInt.of(3));
        // 7 dinners, 1 recipe -> 7
        assertThat(VarietyLimits.effectiveLimit(4, 7, 1)).isEqualTo(OptionalInt.of(7));
        // 14 snacks (5 meals/day), 4 recipes -> ceil(14/4) = 4 > base 3
        assertThat(VarietyLimits.effectiveLimit(3, 14, 4)).isEqualTo(OptionalInt.of(4));
        // priority 1 -> no hard limit regardless of recipe count
        assertThat(VarietyLimits.effectiveLimit(1, 7, 1)).isEmpty();
    }

    @Test
    @DisplayName("Waste penalty per gram = price per gram x spoil share (SHORT 1.0, MEDIUM 0.3, LONG 0.05)")
    void shouldPriceLeftoversByWastedMoney() {
        // 100 UAH per 1000 g = 10 kop/g = 1000 points/g
        assertThat(ObjectiveRates.wastePointsPerGram(10_000, 1000, ShelfLifeCategory.SHORT)).isEqualTo(1000L);
        assertThat(ObjectiveRates.wastePointsPerGram(10_000, 1000, ShelfLifeCategory.MEDIUM)).isEqualTo(300L);
        assertThat(ObjectiveRates.wastePointsPerGram(10_000, 1000, ShelfLifeCategory.LONG)).isEqualTo(50L);
        assertThat(ObjectiveRates.wastePointsPerGram(0, 1000, ShelfLifeCategory.SHORT)).isZero();
    }
}

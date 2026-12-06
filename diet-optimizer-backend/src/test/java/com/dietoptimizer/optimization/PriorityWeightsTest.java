package com.dietoptimizer.optimization;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PriorityWeightsTest {

    @ParameterizedTest(name = "priority {0} -> x{1}")
    @CsvSource({"1, 0.25", "2, 0.5", "3, 1.0", "4, 2.0", "5, 4.0"})
    @DisplayName("Maps priorities 1..5 to geometric multipliers 0.25..4.0")
    void shouldMapPrioritiesToMultipliers(int priority, double expected) {
        assertThat(PriorityWeights.factor(priority)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Treats null as neutral priority 3 (multiplier 1.0)")
    void shouldTreatNullAsNeutral() {
        assertThat(PriorityWeights.factor(null)).isEqualTo(1.0);
        assertThat(PriorityWeights.scale(30_000L, null)).isEqualTo(30_000L);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 6, 100, Integer.MIN_VALUE, Integer.MAX_VALUE})
    @DisplayName("Treats 0 and out-of-range values as neutral priority 3")
    void shouldTreatOutOfRangeAsNeutral(int priority) {
        assertThat(PriorityWeights.factor(priority)).isEqualTo(1.0);
        assertThat(PriorityWeights.scale(12_345L, priority)).isEqualTo(12_345L);
    }

    @Test
    @DisplayName("Neutral priority keeps base weight unchanged")
    void shouldKeepBaseWeightAtNeutralPriority() {
        assertThat(PriorityWeights.scale(1L, 3)).isEqualTo(1L);
        assertThat(PriorityWeights.scale(3_214L, 3)).isEqualTo(3_214L);
    }

    @Test
    @DisplayName("Scales and rounds weights according to priority")
    void shouldScaleAndRoundWeights() {
        assertThat(PriorityWeights.scale(30_000L, 1)).isEqualTo(7_500L);
        assertThat(PriorityWeights.scale(30_000L, 2)).isEqualTo(15_000L);
        assertThat(PriorityWeights.scale(30_000L, 4)).isEqualTo(60_000L);
        assertThat(PriorityWeights.scale(30_000L, 5)).isEqualTo(120_000L);
        // 6 * 0.25 = 1.5 -> rounds half up to 2
        assertThat(PriorityWeights.scale(6L, 1)).isEqualTo(2L);
    }

    @Test
    @DisplayName("Never returns a weight below 1 so the criterion never disappears from the objective")
    void shouldNeverDropBelowOne() {
        assertThat(PriorityWeights.scale(1L, 1)).isEqualTo(1L);
        assertThat(PriorityWeights.scale(1L, 2)).isEqualTo(1L);
        assertThat(PriorityWeights.scale(0L, 5)).isEqualTo(1L);
        assertThat(PriorityWeights.scale(0L, 3)).isEqualTo(1L);
    }
}

package com.dietoptimizer.service;

import com.dietoptimizer.dto.plan.PlanWarningDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PlanChecksTest {

    @Test
    @DisplayName("Day calories: ±8 % corridor, cook time with exact minutes, repeats with the limit")
    void dayChecks() {
        assertThat(PlanChecks.dayCalories(3, 2100, 2000)).isEmpty();
        assertThat(PlanChecks.dayCalories(3, 2161, 2000)).get()
                .extracting(PlanWarningDto::code, PlanWarningDto::message)
                .containsExactly("CALORIES_DAY_OUT_OF_RANGE", "День 3: 2161 ккал — поза денним коридором 1840–2160 ккал (±8 %).");
        assertThat(PlanChecks.dayCalories(3, 1839, 2000)).isPresent();

        assertThat(PlanChecks.dayCookTime(2, 45, 45)).isEmpty();
        assertThat(PlanChecks.dayCookTime(2, 62, 45)).get().extracting(PlanWarningDto::message)
                .isEqualTo("День 2: час готування 62 хв перевищує ліміт 45 хв/день на 17 хв.");

        assertThat(PlanChecks.recipeRepeats(1L, "Вівсянка", 2, 2)).isEmpty();
        assertThat(PlanChecks.recipeRepeats(1L, "Вівсянка", 7, 2)).get().extracting(PlanWarningDto::message)
                .isEqualTo("Страва «Вівсянка» буде 7 разів на тиждень, ліміт 2.");
        assertThat(PlanChecks.recipeRepeats(1L, "Вівсянка", 3, 2)).get().extracting(PlanWarningDto::message)
                .isEqualTo("Страва «Вівсянка» буде 3 рази на тиждень, ліміт 2.");
    }

    @Test
    @DisplayName("Week: average calories outside ±3 %, variety over the plan's (possibly relaxed) limit")
    void weekChecks() {
        assertThat(PlanChecks.weeklyCalories(2050, 2000)).isEmpty();
        assertThat(PlanChecks.weeklyCalories(2100, 2000)).get()
                .extracting(PlanWarningDto::code).isEqualTo("CALORIES_OUT_OF_RANGE");

        assertThat(PlanChecks.repeatLimit(5, List.of())).isEqualTo(2);
        assertThat(PlanChecks.repeatLimit(5, List.of(new PlanWarningDto("VARIETY_RELAXED",
                "Не вдалося … тому ліміт послаблено до 3 разів на тиждень.", null, null, null)))).isEqualTo(3);
        assertThat(PlanChecks.repeatLimit(5, List.of(new PlanWarningDto("VARIETY_RELAXED",
                "… тому деякі страви повторюються частіше.", null, null, null)))).isEqualTo(Integer.MAX_VALUE);

        assertThat(PlanChecks.varietyExceeded(Map.of(1L, "Вівсянка", 2L, "Курка"), Map.of(1L, 4, 2L, 2), 2))
                .extracting(PlanWarningDto::message)
                .containsExactly("Після замін страва «Вівсянка» — 4 рази на тиждень, ліміт 2.");
    }

    @Test
    @DisplayName("Cook-time warnings of all days are grouped into one: «дні 1, 4, 5, 7»")
    void groupedCookTime() {
        PlanWarningDto w = com.dietoptimizer.optimization.DietOptimizationSolver.buildGroupedCookTimeWarning(
                Map.of(7, 48, 1, 62, 5, 55, 4, 50), 45);
        assertThat(w.code()).isEqualTo("COOK_TIME_EXCEEDED");
        assertThat(w.message()).isEqualTo("Час готування перевищує ліміт 45 хв/день: дні 1, 4, 5, 7 (62, 50, 55, 48 хв).");
        assertThat(w.dayOfWeek()).isNull();

        PlanWarningDto single = com.dietoptimizer.optimization.DietOptimizationSolver.buildGroupedCookTimeWarning(
                Map.of(3, 50), 45);
        assertThat(single.message()).isEqualTo("Час готування перевищує ліміт 45 хв/день: день 3 (50 хв).");
        assertThat(single.dayOfWeek()).isEqualTo(3);
    }
}

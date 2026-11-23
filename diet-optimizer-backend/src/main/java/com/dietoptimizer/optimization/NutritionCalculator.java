package com.dietoptimizer.optimization;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Standardized EU/Ukraine nutrition energy and reference Thermic Effect of Food (TEF) calculations.
 *
 * Energy formula (fiber = 2 kcal/g, digestible carbs = 4 kcal/g):
 *   kcal = 4 * protein + 9 * fat + 4 * (carbs - fiber) + 2 * fiber
 *
 * Reference TEF (informational only; never subtracted from meal calories or solver constraints):
 *   tefKcal = round(protein * 4 * 0.25 + (carbs - fiber) * 4 * 0.07 + fat * 9 * 0.02)
 *   effectiveKcal = calories - tefKcal
 */
public final class NutritionCalculator {

    private static final BigDecimal FOUR = BigDecimal.valueOf(4);
    private static final BigDecimal NINE = BigDecimal.valueOf(9);
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private static final BigDecimal TEF_PROTEIN_RATE = new BigDecimal("0.25");
    private static final BigDecimal TEF_CARBS_RATE = new BigDecimal("0.07");
    private static final BigDecimal TEF_FAT_RATE = new BigDecimal("0.02");

    private NutritionCalculator() {}

    public static BigDecimal clampFiber(BigDecimal carbs, BigDecimal fiber) {
        BigDecimal safeCarbs = carbs == null ? BigDecimal.ZERO : carbs.max(BigDecimal.ZERO);
        BigDecimal safeFiber = fiber == null ? BigDecimal.ZERO : fiber.max(BigDecimal.ZERO);
        return safeFiber.min(safeCarbs);
    }

    /**
     * Exact unrounded calories using EU/UA standard:
     * 4 * P + 9 * F + 4 * (C - Fiber) + 2 * Fiber
     */
    public static BigDecimal calculateCaloriesExact(
            BigDecimal protein,
            BigDecimal fat,
            BigDecimal carbs,
            BigDecimal fiber
    ) {
        BigDecimal p = protein == null ? BigDecimal.ZERO : protein;
        BigDecimal f = fat == null ? BigDecimal.ZERO : fat;
        BigDecimal c = carbs == null ? BigDecimal.ZERO : carbs;
        BigDecimal fib = clampFiber(c, fiber);
        BigDecimal digestibleCarbs = c.subtract(fib);

        return FOUR.multiply(p)
                .add(NINE.multiply(f))
                .add(FOUR.multiply(digestibleCarbs))
                .add(TWO.multiply(fib));
    }

    public static BigDecimal calculateCalories(
            BigDecimal protein,
            BigDecimal fat,
            BigDecimal carbs,
            BigDecimal fiber
    ) {
        return calculateCaloriesExact(protein, fat, carbs, fiber).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Reference Thermic Effect of Food (TEF) in kcal/day (rounded to nearest integer):
     * round(avgProtein * 4 * 0.25 + (avgCarbs - avgFiber) * 4 * 0.07 + avgFat * 9 * 0.02)
     */
    public static BigDecimal calculateTefKcal(
            BigDecimal avgProtein,
            BigDecimal avgFat,
            BigDecimal avgCarbs,
            BigDecimal avgFiber
    ) {
        BigDecimal p = avgProtein == null ? BigDecimal.ZERO : avgProtein.max(BigDecimal.ZERO);
        BigDecimal f = avgFat == null ? BigDecimal.ZERO : avgFat.max(BigDecimal.ZERO);
        BigDecimal c = avgCarbs == null ? BigDecimal.ZERO : avgCarbs.max(BigDecimal.ZERO);
        BigDecimal fib = clampFiber(c, avgFiber);
        BigDecimal digestibleCarbs = c.subtract(fib);

        BigDecimal tef = p.multiply(FOUR).multiply(TEF_PROTEIN_RATE)
                .add(digestibleCarbs.multiply(FOUR).multiply(TEF_CARBS_RATE))
                .add(f.multiply(NINE).multiply(TEF_FAT_RATE));

        return tef.setScale(0, RoundingMode.HALF_UP);
    }

    public static BigDecimal calculateEffectiveKcal(BigDecimal avgDailyCalories, BigDecimal avgDailyTefKcal) {
        BigDecimal cal = avgDailyCalories == null ? BigDecimal.ZERO : avgDailyCalories;
        BigDecimal tef = avgDailyTefKcal == null ? BigDecimal.ZERO : avgDailyTefKcal;
        return cal.subtract(tef).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}

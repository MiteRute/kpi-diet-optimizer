package com.dietoptimizer.optimization;

import java.util.OptionalInt;

/**
 * Жорсткий ліміт повторів однієї страви за тиждень залежно від пріоритету «Різноманітність».
 *
 * <pre>
 * Різноманітність | Максимум однієї страви за тиждень
 *       5, 4      | 2
 *        3        | 3
 *        2        | 4
 *        1        | без жорсткого ліміту (лише м'який штраф)
 * </pre>
 *
 * <p>Ліміт автоматично послаблюється для типу прийому їжі, якщо придатних рецептів замало:
 * не менше ніж ceil(слотів цього типу за тиждень / кількість рецептів), щоб різноманітність
 * сама по собі ніколи не робила задачу нерозв'язною.
 */
public final class VarietyLimits {

    private VarietyLimits() {
    }

    /** Базовий ліміт для пріоритету 1–5; значення поза діапазоном трактуються як 3. */
    public static OptionalInt baseLimit(int priorityVariety) {
        int p = priorityVariety < 1 || priorityVariety > 5 ? PriorityWeights.NEUTRAL_PRIORITY : priorityVariety;
        return switch (p) {
            case 5, 4 -> OptionalInt.of(2);
            case 3 -> OptionalInt.of(3);
            case 2 -> OptionalInt.of(4);
            default -> OptionalInt.empty();
        };
    }

    /**
     * Ефективний ліміт для типу прийому їжі з урахуванням автоматичного послаблення.
     *
     * @param slotsPerWeek    кількість слотів цього типу за тиждень (наприклад, 7 обідів)
     * @param eligibleRecipes кількість придатних рецептів цього типу після фільтрів
     * @return ліміт або empty, якщо жорсткого ліміту немає
     */
    public static OptionalInt effectiveLimit(int priorityVariety, int slotsPerWeek, int eligibleRecipes) {
        OptionalInt base = baseLimit(priorityVariety);
        if (base.isEmpty() || eligibleRecipes <= 0) {
            return base;
        }
        int minFeasible = (slotsPerWeek + eligibleRecipes - 1) / eligibleRecipes;
        return OptionalInt.of(Math.max(base.getAsInt(), minFeasible));
    }
}

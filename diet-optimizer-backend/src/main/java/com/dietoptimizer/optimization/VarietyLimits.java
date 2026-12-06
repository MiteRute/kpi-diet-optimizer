package com.dietoptimizer.optimization;

/**
 * Жорсткий ліміт повторів однієї страви за тиждень залежно від пріоритету «Різноманітність».
 *
 * <pre>
 * Різноманітність | Максимум однієї страви за тиждень
 *       5, 4      | 2
 *        3        | 3
 *        2        | 4
 *        1        | 4
 * </pre>
 *
 * <p>Ліміт автоматично послаблюється для типу прийому їжі, якщо придатних рецептів замало:
 * не менше ніж ceil(слотів цього типу за тиждень / кількість рецептів), щоб різноманітність
 * сама по собі ніколи не робила задачу нерозв'язною.
 */
public final class VarietyLimits {

    /**
     * Найбільший ліміт, до якого запасний режим послаблює повтори (ліміт + 1, далі до 4 разів на тиждень),
     * якщо базовий ліміт не вдається поєднати з бюджетом, калорійністю й часом.
     */
    public static final int MAX_RELAXED_LIMIT = 4;

    private VarietyLimits() {
    }

    /** Базовий ліміт для пріоритету 1–5; значення поза діапазоном трактуються як 3. */
    public static int baseLimit(int priorityVariety) {
        int p = priorityVariety < 1 || priorityVariety > 5 ? PriorityWeights.NEUTRAL_PRIORITY : priorityVariety;
        return switch (p) {
            case 5, 4 -> 2;
            case 3 -> 3;
            default -> 4; // 2 і 1: навіть без пріоритету різноманітності одна страва не частіше 4 разів
        };
    }

    /**
     * Ефективний ліміт для типу прийому їжі з урахуванням автоматичного послаблення.
     *
     * @param slotsPerWeek    кількість слотів цього типу за тиждень (наприклад, 7 обідів)
     * @param eligibleRecipes кількість придатних рецептів цього типу після фільтрів
     * @return максимум використань одного рецепта за тиждень
     */
    public static int effectiveLimit(int priorityVariety, int slotsPerWeek, int eligibleRecipes) {
        return effectiveLimitForBase(baseLimit(priorityVariety), slotsPerWeek, eligibleRecipes);
    }

    /** Те саме для явно заданого базового ліміту (крок поступового послаблення). */
    public static int effectiveLimitForBase(int base, int slotsPerWeek, int eligibleRecipes) {
        if (eligibleRecipes <= 0) {
            return base;
        }
        int minFeasible = (slotsPerWeek + eligibleRecipes - 1) / eligibleRecipes;
        return Math.max(base, minFeasible);
    }
}

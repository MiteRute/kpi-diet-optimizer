package com.dietoptimizer.optimization;

/**
 * Перетворює пріоритети користувача (шкала 1-5) на множники ваг цільової функції CP-SAT.
 *
 * <p>Шкала геометрична (кожен крок удвічі змінює вагу), тому пріоритет 3 є нейтральним:
 * 1 → 0.25, 2 → 0.5, 3 → 1.0, 4 → 2.0, 5 → 4.0. Відсутнє (null), нульове або позадіапазонне
 * значення трактується як 3, щоб модель лишалася «збалансованою за замовчуванням».
 */
public final class PriorityWeights {

    /** Нейтральний пріоритет: множник 1.0, вага не змінюється. */
    public static final int NEUTRAL_PRIORITY = 3;

    private static final double[] FACTORS = {0.25, 0.5, 1.0, 2.0, 4.0};

    private PriorityWeights() {
    }

    /**
     * Множник для пріоритету 1-5; null, 0 та значення поза [1..5] дають 1.0.
     */
    public static double factor(Integer priority) {
        if (priority == null || priority < 1 || priority > 5) {
            return FACTORS[NEUTRAL_PRIORITY - 1];
        }
        return FACTORS[priority - 1];
    }

    /**
     * Масштабує цілочисельну базову вагу CP-SAT множником пріоритету.
     * Результат округлюється й ніколи не падає нижче 1, щоб критерій не зникав із цілі повністю.
     */
    public static long scale(long baseWeight, Integer priority) {
        return Math.max(1L, Math.round(baseWeight * factor(priority)));
    }
}

package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.ShelfLifeCategory;

/**
 * «Курси обміну» м'яких критеріїв цільової функції в гривневий еквівалент.
 *
 * <p>Кожен м'який критерій виражено як «скільки гривень ми готові заплатити, щоб цього уникнути»
 * (значення для нейтрального пріоритету 3; пріоритети користувача множать їх через {@link PriorityWeights}).
 * CP-SAT працює з цілими числами, тому все переводиться в «очки»: 1 коп. = {@value #POINTS_PER_KOP} очок,
 * 1 ₴ = {@value #POINTS_PER_UAH} очок. Такий запас точності не дає множнику 0.25 обнулитися при округленні.
 *
 * <pre>
 * Критерій (пріоритет 3)                         | Курс              | Пріоритет
 * -----------------------------------------------+-------------------+------------------
 * Вартість кошика                                | 1 ₴ = 1 ₴         | Вартість
 * Відхилення калорій за день, 1 ккал             | 1 ₴               | Калорії та КБЖВ
 * Відхилення калорій за тиждень (сума), 1 ккал   | 1 ₴               | Калорії та КБЖВ
 * Білки / жири поза діапазоном, 1 г за день      | 6 ₴               | Калорії та КБЖВ
 * Вуглеводи поза діапазоном, 1 г за день         | 3 ₴               | Калорії та КБЖВ
 * Час готування, 1 хв за тиждень                 | 0.5 ₴             | Час приготування
 * Повтор страви понад 2 рази на тиждень, 1 раз   | 40 ₴              | Різноманітність
 * Та сама страва два дні поспіль                 | 20 ₴              | Різноманітність
 * Залишок продукту, 1 г                          | ціна 1 г × k      | не масштабується
 *   k: SHORT = 1.0, MEDIUM = 0.3, LONG = 0.05 (мікрозалишки SHORT ≤ 50 г і ≤ 15 % не штрафуються)
 * Кожен відкритий швидкопсувний товар (SHORT)    | 5 ₴               | не масштабується
 * </pre>
 *
 * <p>Білки/жири дорожчі за «2–3 ₴» зі стартового ТЗ: з калоріями 1 ₴ за день + 1 ₴ за тиждень решатель інакше
 * перевищував жири на 30 г/день, аби добрати 64 ккал (1 г жиру поза коридором має коштувати більше ніж
 * ~4.3 ₴). 6 ₴ дає запас у 1.4 раза при пріоритеті КБЖВ 1–5 (множник однаковий для калорій і макросів).
 *
 * <p>Залишки — це не «смак», а викинуті гроші, тому штраф дорівнює вартості продукту, що пропаде
 * (ціна за грам береться з купленого товару), помноженій на ймовірність, що він зіпсується.
 */
public final class ObjectiveRates {

    /** Очок цілі на 1 копійку. */
    public static final long POINTS_PER_KOP = 100L;
    /** Очок цілі на 1 гривню. */
    public static final long POINTS_PER_UAH = POINTS_PER_KOP * 100L;

    /** 1 ккал відхилення від цілі за день ≈ 1 ₴. */
    public static final long KCAL_DAY = POINTS_PER_UAH;
    /** 1 ккал відхилення сумарних калорій тижня від 7 × ціль ≈ 1 ₴. */
    public static final long KCAL_WEEK = POINTS_PER_UAH;
    /** 1 г білків поза діапазоном за день ≈ 6 ₴. */
    public static final long PROTEIN_G_DAY = 6 * POINTS_PER_UAH;
    /** 1 г жирів поза діапазоном за день ≈ 6 ₴. */
    public static final long FAT_G_DAY = 6 * POINTS_PER_UAH;
    /** 1 г вуглеводів поза діапазоном за день ≈ 3 ₴ (діапазон вуглеводів ширший). */
    public static final long CARBS_G_DAY = 3 * POINTS_PER_UAH;
    /** 1 хвилина готування ≈ 0.5 ₴. */
    public static final long COOK_MIN = POINTS_PER_UAH / 2;
    /** Кожен повтор однієї страви понад 2 рази на тиждень ≈ 40 ₴. */
    public static final long EXTRA_REPEAT = 40 * POINTS_PER_UAH;
    /** Та сама страва два дні поспіль ≈ 20 ₴. */
    public static final long CONSECUTIVE_DAY = 20 * POINTS_PER_UAH;

    /**
     * Кожен окремий швидкопсувний товар у кошику ≈ 5 ₴: при однаковій ціні й залишках решатель
     * доповнює вже відкриту упаковку замість нової позиції. Не масштабується пріоритетами.
     */
    public static final long SHORT_SKU = 5 * POINTS_PER_UAH;

    /** Частка вартості залишку, яку вважаємо втраченою, за категорією зберігання. */
    public static final double WASTE_SHORT = 1.0;
    public static final double WASTE_MEDIUM = 0.3;
    public static final double WASTE_LONG = 0.05;

    private ObjectiveRates() {
    }

    /** Частка вартості залишку, що пропаде, для категорії зберігання. */
    public static double wasteShare(ShelfLifeCategory shelfLife) {
        if (shelfLife == null) {
            return WASTE_SHORT;
        }
        return switch (shelfLife) {
            case SHORT -> WASTE_SHORT;
            case MEDIUM -> WASTE_MEDIUM;
            case LONG -> WASTE_LONG;
        };
    }

    /**
     * Штраф (в очках) за 1 г залишку: ціна грама купленого товару × частка, що пропаде.
     * Не масштабується пріоритетами.
     */
    public static long wastePointsPerGram(long packagePriceKop, int packageSizeG, ShelfLifeCategory shelfLife) {
        if (packagePriceKop <= 0 || packageSizeG <= 0) {
            return 0L;
        }
        return Math.round((double) POINTS_PER_KOP * packagePriceKop * wasteShare(shelfLife) / packageSizeG);
    }
}

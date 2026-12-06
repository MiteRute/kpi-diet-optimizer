package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput.OfferData;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Підбір упаковок для відомого дефіциту продукту (заміна страви, оновлення цін) за тим самим складеним
 * критерієм, що й решатель (пріоритет «Вартість» нейтральний):
 * <pre>
 *   score = Σ q[o]·price_o                                   — вартість
 *         + Σ l[o]·price_o/size_o·k_shelf                    — залишок за ціною купленої пропозиції
 *                                                              (спершу на найдешевшу за грам), SHORT: без
 *                                                              мікрозалишку ≤ 50 г і ≤ 15 % покупки
 *         + 4 ₴·(кількість різних пропозицій − 1)            — додатковий бренд / розмір
 * </pre>
 * Пропозицій у продукту небагато (≤ 5), тому перебираються всі підмножини, а для кожної —
 * точне динамічне програмування за грамами (мінімальна вартість кожної суми грамів до дефіциту + max розмір).
 * За рівного score — менший залишок, потім менше різних пропозицій.
 */
public final class OfferSelector {

    /** Обрана кількість упаковок однієї пропозиції. */
    public record Pick(OfferData offer, int packages) {
        public BigDecimal costUah() {
            return offer.priceUah().multiply(BigDecimal.valueOf(packages)).setScale(2, RoundingMode.HALF_UP);
        }

        public int grams() {
            return packages * offer.packageSizeG();
        }
    }

    /** Результат підбору: вибрані пропозиції, куплені грами, залишок, вартість. */
    public record Selection(List<Pick> picks, int purchasedG, int leftoverG, BigDecimal costUah, long scorePoints) {
        public int packages() {
            return picks.stream().mapToInt(Pick::packages).sum();
        }

        static Selection empty() {
            return new Selection(List.of(), 0, 0, BigDecimal.ZERO.setScale(2), 0L);
        }
    }

    private static final int MAX_SUBSET_OFFERS = 8;

    private OfferSelector() {
    }

    /**
     * @param deficitG    скільки грамів треба купити (потреба мінус запаси); 0 — нічого не купуємо
     * @param offers      доступні пропозиції продукту (або одна резервна пропозиція каталогу)
     * @param shelfLife   категорія зберігання (частка залишку, що пропаде)
     * @param displayUnit одиниця відображення («шт» — мікрозалишки не поглинаються)
     */
    public static Selection selectCheapest(int deficitG, List<OfferData> offers, ShelfLifeCategory shelfLife,
                                           String displayUnit) {
        if (deficitG <= 0) {
            return Selection.empty();
        }
        List<OfferData> usable = offers == null ? List.of() : offers.stream()
                .filter(o -> o.packageSizeG() > 0 && o.priceUah() != null && o.priceUah().signum() >= 0)
                .sorted(Comparator.comparing(OfferData::priceKop))
                .limit(MAX_SUBSET_OFFERS)
                .toList();
        if (usable.isEmpty()) {
            throw new IllegalArgumentException("Немає пропозицій для підбору упаковок");
        }

        int maxSize = usable.stream().mapToInt(OfferData::packageSizeG).max().orElseThrow();
        int limitG = deficitG + maxSize;
        Candidate best = null;

        for (int mask = 1; mask < (1 << usable.size()); mask++) {
            List<OfferData> subset = new ArrayList<>();
            for (int o = 0; o < usable.size(); o++) {
                if ((mask & (1 << o)) != 0) {
                    subset.add(usable.get(o));
                }
            }
            // Мінімальна вартість (коп.) кожної точної суми грамів із пропозицій підмножини
            long[] cost = new long[limitG + 1];
            int[] lastOffer = new int[limitG + 1];
            Arrays.fill(cost, Long.MAX_VALUE);
            cost[0] = 0L;
            for (int g = 1; g <= limitG; g++) {
                for (int o = 0; o < subset.size(); o++) {
                    int size = subset.get(o).packageSizeG();
                    if (size <= g && cost[g - size] != Long.MAX_VALUE) {
                        long c = cost[g - size] + subset.get(o).priceKop();
                        if (c < cost[g]) {
                            cost[g] = c;
                            lastOffer[g] = o;
                        }
                    }
                }
            }
            for (int g = deficitG; g <= limitG; g++) {
                if (cost[g] == Long.MAX_VALUE) {
                    continue;
                }
                int[] packages = new int[subset.size()];
                for (int rest = g; rest > 0; rest -= subset.get(lastOffer[rest]).packageSizeG()) {
                    packages[lastOffer[rest]]++;
                }
                Candidate c = score(subset, packages, g, deficitG, cost[g], shelfLife, displayUnit);
                if (best == null || c.isBetterThan(best)) {
                    best = c;
                }
            }
        }
        return best.toSelection();
    }

    private record Candidate(List<OfferData> offers, int[] packages, int purchasedG, int leftoverG,
                             long costKop, long score, int distinct) {
        boolean isBetterThan(Candidate other) {
            if (score != other.score) {
                return score < other.score;
            }
            if (leftoverG != other.leftoverG) {
                return leftoverG < other.leftoverG;
            }
            return distinct < other.distinct;
        }

        Selection toSelection() {
            List<Pick> picks = new ArrayList<>();
            for (int o = 0; o < offers.size(); o++) {
                if (packages[o] > 0) {
                    picks.add(new Pick(offers.get(o), packages[o]));
                }
            }
            return new Selection(List.copyOf(picks), purchasedG, leftoverG,
                    BigDecimal.valueOf(costKop).movePointLeft(2).setScale(2, RoundingMode.HALF_UP), score);
        }
    }

    private static Candidate score(List<OfferData> subset, int[] packages, int purchasedG, int deficitG,
                                   long costKop, ShelfLifeCategory shelfLife, String displayUnit) {
        int leftover = purchasedG - deficitG;
        // Частина залишку, що штрафується (як у решателі: SHORT без мікрозалишку, крім «шт»)
        int wasteGrams = leftover;
        if (shelfLife == ShelfLifeCategory.SHORT && !"шт".equals(displayUnit)) {
            wasteGrams = Math.max(0, Math.max(leftover - 50, (int) Math.ceil(leftover - 0.15 * purchasedG)));
        }
        // Залишок розподіляється на куплені пропозиції, починаючи з найдешевшої за грам
        List<Integer> bought = new ArrayList<>();
        int distinct = 0;
        for (int o = 0; o < subset.size(); o++) {
            if (packages[o] > 0) {
                bought.add(o);
                distinct++;
            }
        }
        long[] rate = new long[subset.size()];
        for (int o : bought) {
            rate[o] = ObjectiveRates.wastePointsPerGram(subset.get(o).priceKop(), subset.get(o).packageSizeG(), shelfLife);
        }
        bought.sort(Comparator.comparingLong(o -> rate[o]));
        long wastePoints = 0L;
        int remaining = wasteGrams;
        for (int o : bought) {
            int part = Math.min(remaining, packages[o] * subset.get(o).packageSizeG());
            wastePoints += part * rate[o];
            remaining -= part;
        }
        long score = costKop * ObjectiveRates.POINTS_PER_KOP + wastePoints
                + Math.max(0, distinct - 1) * ObjectiveRates.EXTRA_OFFER;
        return new Candidate(subset, packages, purchasedG, leftover, costKop, score, distinct);
    }
}

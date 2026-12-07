package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.OfferData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.CartOfferLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Вибір конкретних пропозицій (упаковок) решателем. Меню зафіксоване: по одному рецепту на прийом їжі,
 * тож за тиждень потрібно рівно 7 × 250 = 1750 г гречки.
 */
class DietOptimizationOfferTest {

    private static final long BUCKWHEAT = 1L;
    private static final long COTTAGE = 2L;

    private static final ProductData BUCKWHEAT_PRODUCT = new ProductData(
            BUCKWHEAT, "Гречка", 1000, new BigDecimal("70.00"),
            new BigDecimal("343"), new BigDecimal("13.3"), new BigDecimal("3.4"), new BigDecimal("71.5"),
            BigDecimal.ZERO, false, false, ShelfLifeCategory.LONG, "г", 1, false);
    private static final ProductData COTTAGE_PRODUCT = new ProductData(
            COTTAGE, "Сир кисломолочний", 500, new BigDecimal("90.00"),
            new BigDecimal("121"), new BigDecimal("17.2"), new BigDecimal("5.0"), new BigDecimal("1.8"),
            BigDecimal.ZERO, false, false, ShelfLifeCategory.LONG, "г", 1, false);

    private static final List<RecipeData> RECIPES = List.of(
            new RecipeData(1L, "Сир на сніданок", MealType.BREAKFAST, PrepType.READY_MADE, 5, 250,
                    List.of(new IngredientData(COTTAGE, 250))),
            new RecipeData(2L, "Гречка на обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 20, 250,
                    List.of(new IngredientData(BUCKWHEAT, 250))),
            new RecipeData(3L, "Сир на вечерю", MealType.DINNER, PrepType.READY_MADE, 5, 250,
                    List.of(new IngredientData(COTTAGE, 250)))
    );

    /** 800 г / 52 ₴ (найдешевша за кг), 875 г / 60 ₴, 1000 г / 70 ₴. */
    private static final List<OfferData> BUCKWHEAT_OFFERS = List.of(
            offer(101L, "Гречка Х 800 г", 800, "52.00"),
            offer(102L, "Гречка Y 875 г", 875, "60.00"),
            offer(103L, "Гречка Z 1 кг", 1000, "70.00")
    );

    private static OfferData offer(long id, String title, int size, String price) {
        return new OfferData(id, BUCKWHEAT, title, size, new BigDecimal(price), null, false, false, false);
    }

    private static OfferData offer(long id, String title, int size, String price, int stock) {
        return new OfferData(id, BUCKWHEAT, title, size, new BigDecimal(price), null, false, false, false, stock);
    }

    private static DietOptimizationInput input(List<OfferData> offers, Map<Long, Integer> pantry) {
        return input(offers, pantry, 3);
    }

    private static DietOptimizationInput input(List<OfferData> offers, Map<Long, Integer> pantry, int variety) {
        // Ціль = точна калорійність фіксованого меню, щоб коридор ±3 % тижня завжди виконувався
        BigDecimal dayKcal = kcal(COTTAGE_PRODUCT, 500).add(kcal(BUCKWHEAT_PRODUCT, 250));
        int target = dayKcal.setScale(0, RoundingMode.HALF_UP).intValue();
        return new DietOptimizationInput(
                target, 0, 1000, 0, 1000, 0, 1000,
                new BigDecimal("5000.00"), 60, 3,
                EnumSet.allOf(PrepType.class), Set.of(),
                3, 3, 3, variety,
                List.of(BUCKWHEAT_PRODUCT, COTTAGE_PRODUCT), RECIPES, pantry, offers);
    }

    private static BigDecimal kcal(ProductData p, int grams) {
        BigDecimal f = BigDecimal.valueOf(grams).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        return NutritionCalculator.calculateCaloriesExact(
                p.proteinPer100g().multiply(f), p.fatPer100g().multiply(f), p.carbsPer100g().multiply(f),
                p.effectiveFiberPer100g().multiply(f));
    }

    private static CartLine buckwheatLine(DietOptimizationResult r) {
        return r.cartLines().stream().filter(l -> l.productId() == BUCKWHEAT).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("Packaging choice: 1750 g -> 2 x 875 g (120 UAH, no leftover), not the cheapest per kg 800 g")
    void choosesBestCombinationNotCheapestPerKg() {
        DietOptimizationResult r = new DietOptimizationSolver(1, 42).solve(input(BUCKWHEAT_OFFERS, Map.of()));

        assertThat(r.status()).isEqualTo(PlanStatus.FEASIBLE);
        CartLine line = buckwheatLine(r);
        // 3 x 800 = 156 UAH; 800 + 1000 = 122 UAH (50 g leftover, two brands); 2 x 1000 = 140 UAH
        assertThat(line.offers()).hasSize(1);
        CartOfferLine chosen = line.offers().get(0);
        assertThat(chosen.offerId()).isEqualTo(102L);
        assertThat(chosen.packagesToBuy()).isEqualTo(2);
        assertThat(chosen.totalCostUah()).isEqualByComparingTo("120.00");
        assertThat(line.totalCostUah()).isEqualByComparingTo("120.00");
        assertThat(line.packagesToBuy()).isEqualTo(2);
        assertThat(line.purchasedG()).isEqualTo(1750);
        assertThat(line.totalNeededG()).isEqualTo(1750);
        assertThat(line.leftoverG()).isZero();
    }

    @Test
    @DisplayName("Catalog fallback: product without offers is bought as products.package_size_g / price_uah")
    void catalogFallbackWithoutOffers() {
        DietOptimizationResult r = new DietOptimizationSolver(1, 42).solve(input(List.of(), Map.of()));

        CartLine line = buckwheatLine(r);
        assertThat(line.offers()).hasSize(1);
        CartOfferLine chosen = line.offers().get(0);
        assertThat(chosen.isCatalogFallback()).isTrue();
        assertThat(chosen.offerId()).isNull();
        assertThat(chosen.packageSizeG()).isEqualTo(1000);
        assertThat(chosen.packagesToBuy()).isEqualTo(2);
        assertThat(line.totalCostUah()).isEqualByComparingTo("140.00");
        assertThat(line.leftoverG()).isEqualTo(250);
        // Cottage cheese has no offers either and uses its catalog package
        CartLine cottage = r.cartLines().stream().filter(l -> l.productId() == COTTAGE).findFirst().orElseThrow();
        assertThat(cottage.offers().get(0).isCatalogFallback()).isTrue();
    }

    @Test
    @DisplayName("Pantry + offers: 900 g at home -> deficit 850 g -> 1 x 875 g")
    void pantryReducesPurchase() {
        DietOptimizationResult r = new DietOptimizationSolver(1, 42)
                .solve(input(BUCKWHEAT_OFFERS, Map.of(BUCKWHEAT, 900)));

        CartLine line = buckwheatLine(r);
        assertThat(line.pantryUsedG()).isEqualTo(900);
        assertThat(line.offers()).extracting(CartOfferLine::offerId).containsExactly(102L);
        assertThat(line.packagesToBuy()).isEqualTo(1);
        assertThat(line.purchasedG()).isEqualTo(875);
        assertThat(line.leftoverG()).isEqualTo(25);
        assertThat(line.totalCostUah()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("Extra brand penalty: second offer only when it saves more than ~4 UAH")
    void secondOfferOnlyForRealSavings() {
        // 1750 g. 1000 g + 750 g = 120.00 vs 2 x 1000 g = 140.00 (+250 g leftover): saving 20 UAH -> two offers
        DietOptimizationResult big = new DietOptimizationSolver(1, 42).solve(input(List.of(
                offer(201L, "Гречка A 1 кг", 1000, "70.00"),
                offer(202L, "Гречка B 750 г", 750, "50.00")
        ), Map.of()));
        assertThat(buckwheatLine(big).offers()).extracting(CartOfferLine::offerId).containsExactlyInAnyOrder(201L, 202L);
        assertThat(buckwheatLine(big).totalCostUah()).isEqualByComparingTo("120.00");

        // 1000 g + 750 g = 137.50 vs 2 x 1000 g = 140.00: 2.50 UAH + ~0.9 UAH of LONG leftover < 4 UAH -> one offer
        DietOptimizationResult small = new DietOptimizationSolver(1, 42).solve(input(List.of(
                offer(301L, "Гречка A 1 кг", 1000, "70.00"),
                offer(302L, "Гречка B 750 г", 750, "67.50")
        ), Map.of()));
        assertThat(buckwheatLine(small).offers()).extracting(CartOfferLine::offerId).containsExactly(301L);
        assertThat(buckwheatLine(small).packagesToBuy()).isEqualTo(2);
    }

    @Test
    @DisplayName("One recipe per meal type: the repeat limit cannot bind -> single-phase search even at variety 5")
    void singlePhaseWhenRepeatLimitCannotBind() {
        DietOptimizationResult single = new DietOptimizationSolver(1, 42).solve(input(BUCKWHEAT_OFFERS, Map.of(), 5));
        assertThat(single.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(single.solverStatus()).doesNotContain("фаз");
        assertThat(buckwheatLine(single).totalCostUah()).isEqualByComparingTo("120.00");
    }

    @Test
    @DisplayName("Stock: only 1 x 875 g in stock -> q <= stock, the solver takes 800 g + 1000 g (122 UAH)")
    void solverRespectsStock() {
        List<OfferData> offers = List.of(
                offer(101L, "Гречка Х 800 г", 800, "52.00"),
                offer(102L, "Гречка Y 875 г", 875, "60.00", 1),
                offer(103L, "Гречка Z 1 кг", 1000, "70.00"));
        DietOptimizationResult r = new DietOptimizationSolver(1, 42).solve(input(offers, Map.of()));

        assertThat(r.status()).isEqualTo(PlanStatus.FEASIBLE);
        CartLine line = buckwheatLine(r);
        assertThat(line.offers()).noneMatch(o -> o.offerId() == 102L && o.packagesToBuy() > 1);
        assertThat(line.offers()).extracting(CartOfferLine::offerId).containsExactlyInAnyOrder(101L, 103L);
        assertThat(line.totalCostUah()).isEqualByComparingTo("122.00");
        assertThat(line.purchasedG()).isEqualTo(1800);
    }

    @Test
    @DisplayName("Stock 0 -> the offer is never bought")
    void solverSkipsOutOfStockOffer() {
        List<OfferData> offers = List.of(
                offer(102L, "Гречка Y 875 г", 875, "60.00", 0),
                offer(103L, "Гречка Z 1 кг", 1000, "70.00"));
        DietOptimizationResult r = new DietOptimizationSolver(1, 42).solve(input(offers, Map.of()));

        assertThat(r.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(buckwheatLine(r).offers()).extracting(CartOfferLine::offerId).containsExactly(103L);
    }
}

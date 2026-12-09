package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class DietOptimizationSolverTest {

    private DietOptimizationSolver solver;
    private List<ProductData> sampleProducts;
    private List<RecipeData> sampleRecipes;

    @BeforeEach
    void setUp() {
        solver = new DietOptimizationSolver();

        sampleProducts = List.of(
                product(1L, "Куряче філе", 700, "139.00", "113", "23.6", "1.9", "0.4", false, true),
                product(2L, "Філе лосося", 300, "249.00", "208", "20.0", "13.4", "0.0", true, true),
                product(3L, "Яйця (10 шт)", 600, "64.90", "155", "12.6", "10.6", "1.1", false, true),
                product(4L, "Сир кисломолочний 5%", 350, "79.90", "121", "17.2", "5.0", "1.8", false, true),
                product(5L, "Йогурт грецький 2%", 350, "69.90", "73", "8.0", "2.0", "5.5", false, true),
                product(6L, "Гречка", 1000, "42.90", "343", "13.3", "3.4", "71.5", false, false),
                product(7L, "Вівсяні пластівці", 800, "39.90", "366", "12.3", "6.2", "61.8", false, false),
                product(8L, "Рис басматі", 1000, "74.90", "348", "7.5", "0.6", "78.0", false, false),
                product(9L, "Броколі заморожена", 400, "64.90", "34", "2.8", "0.4", "6.6", false, false),
                product(10L, "Банани", 1000, "69.90", "89", "1.1", "0.3", "22.8", false, true),
                product(11L, "Яблука", 1000, "39.90", "52", "0.3", "0.2", "13.8", false, true),
                product(12L, "Арахісова паста", 250, "119.00", "588", "25.0", "50.0", "20.0", false, false),
                product(13L, "Олія оливкова", 250, "169.00", "884", "0.0", "99.9", "0.0", false, false),
                product(14L, "Хліб цільнозерновий", 400, "38.90", "247", "9.5", "3.4", "43.0", false, true),
                product(15L, "Помідори", 500, "69.90", "18", "0.9", "0.2", "3.9", false, true),
                product(16L, "Мигдаль сирий", 150, "99.90", "579", "21.2", "49.9", "21.6", true, false)
        );

        sampleRecipes = List.of(
                // BREAKFAST
                recipe(1L, "Вівсянка з бананом", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 12, 300,
                        List.of(ing(7L, 80), ing(10L, 120), ing(12L, 15))),
                recipe(2L, "Омлет із тостом і помідорами", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 15, 300,
                        List.of(ing(3L, 180), ing(14L, 50), ing(15L, 70))),
                recipe(3L, "Йогурт із вівсянкою та яблуком", MealType.BREAKFAST, PrepType.READY_MADE, 5, 320,
                        List.of(ing(5L, 200), ing(7L, 50), ing(11L, 100))),
                recipe(4L, "Ситна вівсянка з арахісовою пастою та бананом", MealType.BREAKFAST, PrepType.SEMI_FINISHED, 5, 355,
                        List.of(ing(7L, 100), ing(10L, 120), ing(12L, 35), ing(4L, 100))),
                recipe(16L, "Сирний боул із вівсянкою та бананом", MealType.BREAKFAST, PrepType.READY_MADE, 5, 370,
                        List.of(ing(4L, 200), ing(7L, 80), ing(10L, 100), ing(12L, 20))),

                // LUNCH
                recipe(5L, "Куряче філе з гречкою та томатами", MealType.LUNCH, PrepType.FROM_SCRATCH, 30, 420,
                        List.of(ing(1L, 180), ing(6L, 90), ing(15L, 100), ing(13L, 10))),
                recipe(6L, "Велика порція курки з рисом і броколі", MealType.LUNCH, PrepType.FROM_SCRATCH, 35, 450,
                        List.of(ing(1L, 220), ing(8L, 110), ing(9L, 110), ing(13L, 15))),
                recipe(7L, "Швидкий боул із куркою та хлібом", MealType.LUNCH, PrepType.SEMI_FINISHED, 15, 350,
                        List.of(ing(1L, 160), ing(14L, 80), ing(15L, 90))),
                recipe(8L, "Боул із кисломолочним сиром та гречкою", MealType.LUNCH, PrepType.READY_MADE, 5, 340,
                        List.of(ing(4L, 180), ing(6L, 80), ing(15L, 80))),

                // DINNER
                recipe(9L, "Куряче філе гриль із броколі", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 350,
                        List.of(ing(1L, 180), ing(9L, 140), ing(13L, 10))),
                recipe(10L, "Запечений лосось із рисом і броколі", MealType.DINNER, PrepType.FROM_SCRATCH, 40, 400,
                        List.of(ing(2L, 150), ing(8L, 70), ing(9L, 120))),
                recipe(11L, "Вечеря з яйцями та гречкою", MealType.DINNER, PrepType.SEMI_FINISHED, 15, 310,
                        List.of(ing(3L, 180), ing(6L, 70), ing(15L, 60))),
                recipe(12L, "Сир кисломолочний із хлібом", MealType.DINNER, PrepType.READY_MADE, 5, 290,
                        List.of(ing(4L, 180), ing(14L, 60), ing(15L, 50))),
                recipe(17L, "Ситна курка з гречкою та хлібом", MealType.DINNER, PrepType.FROM_SCRATCH, 25, 400,
                        List.of(ing(1L, 180), ing(6L, 100), ing(14L, 60), ing(15L, 60))),

                // SNACK
                recipe(13L, "Яблуко з арахісовою пастою", MealType.SNACK, PrepType.READY_MADE, 3, 180,
                        List.of(ing(11L, 160), ing(12L, 20))),
                recipe(14L, "Грецький йогурт із бананом", MealType.SNACK, PrepType.READY_MADE, 2, 250,
                        List.of(ing(5L, 150), ing(10L, 100))),
                recipe(15L, "Тост із яйцями", MealType.SNACK, PrepType.SEMI_FINISHED, 8, 180,
                        List.of(ing(14L, 60), ing(3L, 120)))
        );
    }

    @Test
    @DisplayName("Respects weekly budget hard constraint and fills all 7 days x mealsPerDay slots")
    void shouldRespectWeeklyBudgetAndFillAllSlots() {
        BigDecimal maxBudget = new BigDecimal("1100.00");
        DietOptimizationInput input = new DietOptimizationInput(
                1800, 100, 160, 40, 80, 150, 260,
                maxBudget,
                45,
                4,
                EnumSet.allOf(PrepType.class),
                Set.of(),
                4, 4, 3, 4,
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.infeasibilityReport()).isNull();
        assertThat(result.totalCostUah()).isLessThanOrEqualTo(maxBudget);
        assertThat(result.selectedMeals()).hasSize(7 * 4);

        Map<Long, RecipeData> recipeById = sampleRecipes.stream()
                .collect(Collectors.toMap(RecipeData::id, Function.identity()));
        List<MealType> expectedSlots = DietOptimizationSolver.getSlotMapping(4);

        for (SelectedMeal meal : result.selectedMeals()) {
            assertThat(meal.dayOfWeek()).isBetween(1, 7);
            assertThat(meal.mealType()).isEqualTo(expectedSlots.get(meal.slotIndex()));
            assertThat(recipeById.get(meal.recipeId()).mealType()).isEqualTo(meal.mealType());
        }
    }

    @Test
    @DisplayName("Strictly enforces excluded products and allowed prep types as hard constraints")
    void shouldStrictlyEnforceExclusionsAndPrepTypes() {
        Set<Long> excludedProducts = Set.of(1L, 2L, 16L);
        Set<PrepType> allowedPrepTypes = EnumSet.of(PrepType.READY_MADE, PrepType.SEMI_FINISHED);

        DietOptimizationInput input = new DietOptimizationInput(
                1700, 80, 160, 35, 90, 140, 260,
                new BigDecimal("1500.00"),
                20,
                3,
                allowedPrepTypes,
                excludedProducts,
                3, 3, 3, 3,
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.selectedMeals()).hasSize(7 * 3);

        Map<Long, RecipeData> recipeById = sampleRecipes.stream()
                .collect(Collectors.toMap(RecipeData::id, Function.identity()));

        for (SelectedMeal meal : result.selectedMeals()) {
            RecipeData chosen = recipeById.get(meal.recipeId());
            assertThat(chosen.prepType()).isIn(allowedPrepTypes);
            assertThat(chosen.ingredients())
                    .extracting(IngredientData::productId)
                    .doesNotContainAnyElementsOf(excludedProducts);
        }

        assertThat(result.cartLines())
                .extracting(CartLine::productId)
                .doesNotContainAnyElementsOf(excludedProducts);
    }

    @Test
    @DisplayName("Pantry with expiry E covers only dishes on days up to E: write-off <= need of those days")
    void pantryCoversOnlyDaysUpToExpiry() {
        List<RecipeData> deterministicRecipes = List.of(
                recipe(1L, "Вівсянка", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(7L, 100), ing(10L, 100))),
                recipe(5L, "Курка з гречкою", MealType.LUNCH, PrepType.FROM_SCRATCH, 25, 300,
                        List.of(ing(1L, 200), ing(6L, 100))),
                recipe(9L, "Курка з броколі", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 300,
                        List.of(ing(1L, 150), ing(9L, 100)))
        );
        // Вівсянка 100 г/день: запас 800 г придатний 2 дні -> списується лише 200 г;
        // курка: запас 1100 г уже непридатний у перший день плану -> 0; гречка без терміну -> як раніше
        DietOptimizationInput input = new DietOptimizationInput(
                1257, 100, 180, 30, 80, 150, 260,
                new BigDecimal("2000.00"),
                60,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                5, 1, 1, 1,
                sampleProducts,
                deterministicRecipes,
                Map.of(1L, 1100, 7L, 800, 6L, 700),
                List.of(),
                Map.of(7L, 2, 1L, 0)
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        Map<Long, CartLine> cart = result.cartLines().stream()
                .collect(Collectors.toMap(CartLine::productId, Function.identity()));

        assertThat(cart.get(7L).pantryUsedG()).isEqualTo(200);
        assertThat(cart.get(1L).pantryUsedG()).isZero();
        assertThat(cart.get(6L).pantryUsedG()).isEqualTo(700);
        Map<Long, ProductData> productById = sampleProducts.stream()
                .collect(Collectors.toMap(ProductData::id, Function.identity()));
        for (CartLine line : result.cartLines()) {
            int pkgSize = productById.get(line.productId()).packageSizeG();
            assertThat(line.packagesToBuy() * pkgSize + line.pantryUsedG())
                    .isGreaterThanOrEqualTo(line.totalNeededG());
        }
    }

    @Test
    @DisplayName("Correctly calculates packages, pantry deductions, and leftovers and lowers cost with pantry stock")
    void shouldCalculatePackagesPantryAndLeftoversCorrectly() {
        List<RecipeData> deterministicRecipes = List.of(
                recipe(1L, "Вівсянка", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(7L, 100), ing(10L, 100))),
                recipe(5L, "Курка з гречкою", MealType.LUNCH, PrepType.FROM_SCRATCH, 25, 300,
                        List.of(ing(1L, 200), ing(6L, 100))),
                recipe(9L, "Курка з броколі", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 300,
                        List.of(ing(1L, 150), ing(9L, 100)))
        );

        DietOptimizationInput withoutPantry = new DietOptimizationInput(
                1257, 100, 180, 30, 80, 150, 260,
                new BigDecimal("2000.00"),
                60,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                5, 1, 1, 1,
                sampleProducts,
                deterministicRecipes,
                Map.of()
        );

        DietOptimizationResult resNoPantry = solver.solve(withoutPantry);
        assertThat(resNoPantry.status()).isEqualTo(PlanStatus.FEASIBLE);

        Map<Long, CartLine> cartNoPantry = resNoPantry.cartLines().stream()
                .collect(Collectors.toMap(CartLine::productId, Function.identity()));

        CartLine chickenNoPantry = cartNoPantry.get(1L);
        assertThat(chickenNoPantry.totalNeededG()).isEqualTo(2450);
        assertThat(chickenNoPantry.pantryUsedG()).isEqualTo(0);
        assertThat(chickenNoPantry.packagesToBuy()).isEqualTo(4);
        assertThat(chickenNoPantry.leftoverG()).isEqualTo(350);
        assertThat(chickenNoPantry.isPerishable()).isTrue();

        CartLine oatsNoPantry = cartNoPantry.get(7L);
        assertThat(oatsNoPantry.totalNeededG()).isEqualTo(700);
        assertThat(oatsNoPantry.packagesToBuy()).isEqualTo(1);
        assertThat(oatsNoPantry.leftoverG()).isEqualTo(100);
        assertThat(oatsNoPantry.isPerishable()).isFalse();

        Map<Long, Integer> pantry = Map.of(
                1L, 1100,
                7L, 800,
                6L, 700
        );

        DietOptimizationInput withPantry = new DietOptimizationInput(
                1257, 100, 180, 30, 80, 150, 260,
                new BigDecimal("2000.00"),
                60,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                5, 1, 1, 1,
                sampleProducts,
                deterministicRecipes,
                pantry
        );

        DietOptimizationResult resWithPantry = solver.solve(withPantry);
        assertThat(resWithPantry.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(resWithPantry.totalCostUah()).isLessThan(resNoPantry.totalCostUah());

        Map<Long, CartLine> cartWithPantry = resWithPantry.cartLines().stream()
                .collect(Collectors.toMap(CartLine::productId, Function.identity()));

        CartLine chickenWithPantry = cartWithPantry.get(1L);
        assertThat(chickenWithPantry.pantryUsedG()).isEqualTo(1100);
        assertThat(chickenWithPantry.packagesToBuy()).isEqualTo(2);
        // 50g SHORT micro-leftover (<= 50g and <= 15% of 700g pack) is auto-absorbed into the largest dish
        assertThat(chickenWithPantry.totalNeededG()).isEqualTo(2500);
        assertThat(chickenWithPantry.leftoverG()).isEqualTo(0);

        CartLine oatsWithPantry = cartWithPantry.get(7L);
        assertThat(oatsWithPantry.pantryUsedG()).isEqualTo(700);
        assertThat(oatsWithPantry.packagesToBuy()).isEqualTo(0);
        assertThat(oatsWithPantry.leftoverG()).isEqualTo(0);
        assertThat(oatsWithPantry.totalCostUah()).isEqualByComparingTo("0.00");

        Map<Long, ProductData> productById = sampleProducts.stream()
                .collect(Collectors.toMap(ProductData::id, Function.identity()));
        for (CartLine line : resWithPantry.cartLines()) {
            int pkgSize = productById.get(line.productId()).packageSizeG();
            assertThat(line.packagesToBuy() * pkgSize + line.pantryUsedG())
                    .isEqualTo(line.totalNeededG() + line.leftoverG());
        }
    }

    @Test
    @DisplayName("Hits calorie target closely when budget is sufficient instead of under-eating for minor savings")
    void shouldHitCalorieTargetCloselyWhenBudgetIsSufficient() {
        DietOptimizationInput input = new DietOptimizationInput(
                2000, 100, 175, 45, 95, 170, 280,
                new BigDecimal("2200.00"),
                60,
                3,
                EnumSet.allOf(PrepType.class),
                Set.of(),
                3, 4, 3, 3,
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.avgCalories())
                .isGreaterThanOrEqualTo(new BigDecimal("1940.00"))
                .isLessThanOrEqualTo(new BigDecimal("2060.00"));
    }

    @Test
    @DisplayName("Strongly avoids perishable leftovers while tolerating shelf-stable pantry leftovers")
    void shouldMinimizePerishableLeftoversOverShelfStable() {
        // Two identical-nutrition, identical-cost products with 1000g packs (700g leftover if 300g used):
        // Product 101 is perishable, Product 102 is shelf-stable.
        ProductData perishableProd = product(101L, "Свіжий продукт", 1000, "100.00", "300", "20", "10", "30", false, true);
        ProductData shelfStableProd = product(102L, "Крупа тривалого зберігання", 1000, "100.00", "300", "20", "10", "30", false, false);
        ProductData exactPerishable = product(103L, "Точна порція", 700, "80.00", "300", "20", "10", "30", false, true);

        List<RecipeData> recipes = List.of(
                recipe(1L, "Сніданок (швидкопсувний із залишком)", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100,
                        List.of(ing(101L, 50))),   // 350g/week -> 650g perishable leftover
                recipe(2L, "Сніданок (довготривалий із залишком)", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100,
                        List.of(ing(102L, 50))),   // 350g/week -> 650g shelf-stable leftover
                // Repeat cap (max 4 uses/week even at variety 1) needs a 2nd recipe on the preferred product
                recipe(5L, "Сніданок (довготривалий, варіант 2)", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100,
                        List.of(ing(102L, 50))),
                recipe(3L, "Обід базовий", MealType.LUNCH, PrepType.FROM_SCRATCH, 10, 100,
                        List.of(ing(103L, 50))),
                recipe(4L, "Вечеря базова", MealType.DINNER, PrepType.FROM_SCRATCH, 10, 100,
                        List.of(ing(103L, 50)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                435, 20, 60, 5, 40, 20, 80,
                new BigDecimal("1000.00"),
                30,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 1, 1,
                List.of(perishableProd, shelfStableProd, exactPerishable),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        // Should pick shelf-stable breakfasts (recipes 2/5) instead of perishable leftover breakfast (recipe 1)
        assertThat(result.selectedMeals())
                .filteredOn(m -> m.mealType() == MealType.BREAKFAST)
                .allMatch(m -> m.recipeId().equals(2L) || m.recipeId().equals(5L));
    }

    @Test
    @DisplayName("Returns Ukrainian INFEASIBLE diagnostic report with minimum budget estimate when budget is too low")
    void shouldReturnInfeasibilityDiagnosticsWhenBudgetTooLow() {
        BigDecimal impossibleBudget = new BigDecimal("100.00");
        DietOptimizationInput input = new DietOptimizationInput(
                1800, 100, 160, 40, 80, 150, 260,
                impossibleBudget,
                45,
                4,
                EnumSet.of(PrepType.READY_MADE, PrepType.SEMI_FINISHED),
                Set.of(2L),
                5, 3, 3, 3,
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(result.selectedMeals()).isEmpty();
        assertThat(result.cartLines()).isEmpty();
        assertThat(result.infeasibilityReport()).isNotNull();

        var report = result.infeasibilityReport();
        assertThat(report.primaryReason()).containsIgnoringCase("бюджет");
        assertThat(report.userMaxBudgetUah()).isEqualByComparingTo(impossibleBudget);
        assertThat(report.estimatedMinBudgetUah()).isNotNull();
        assertThat(report.estimatedMinBudgetUah()).isGreaterThan(impossibleBudget);
        assertThat(report.secondaryFactors()).isNotEmpty();
        assertThat(report.suggestions()).isNotEmpty();
        assertThat(report.suggestions().getFirst()).containsIgnoringCase("Збільште тижневий бюджет");
        // Доведена нерозв'язність, а не таймаут; оцінка названа нижньою межею
        assertThat(report.timedOut()).isFalse();
        assertThat(report.primaryReason()).contains("нижня межа");
        // «Бюджет замалий»: знайдений тиждень повертається разом зі звітом, його можна взяти з BUDGET_EXCEEDED
        assertThat(report.budgetTooSmall()).isTrue();
        assertThat(result.cheapestWeek()).isNotNull();
        assertThat(result.cheapestWeek().status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.cheapestWeek().selectedMeals()).isNotEmpty();
        assertThat(result.cheapestWeek().warnings()).extracting(w -> w.code()).contains("BUDGET_EXCEEDED");
        assertThat(report.cheapestWeekCostUah()).isEqualByComparingTo(result.cheapestWeek().totalCostUah());
        assertThat(report.suggestedBudgetUah())
                .isEqualByComparingTo(InfeasibilityReportDto.suggestedBudget(report.cheapestWeekCostUah()));
    }

    @Test
    @DisplayName("Suggested budget: minimum × 1.15 rounded up to 100 ₴")
    void suggestedBudgetRoundsUpToHundred() {
        assertThat(InfeasibilityReportDto.suggestedBudget(new BigDecimal("2432.00"))).isEqualByComparingTo("2800");
        assertThat(InfeasibilityReportDto.suggestedBudget(new BigDecimal("2000.00"))).isEqualByComparingTo("2300");
        assertThat(InfeasibilityReportDto.suggestedBudget(new BigDecimal("1739.13"))).isEqualByComparingTo("2000");
    }

    @Test
    @DisplayName("Variety advice is not given when the variety priority is already 1")
    void varietySuggestionAtMinimumPriority() {
        assertThat(DietOptimizationSolver.varietySuggestion(1)).doesNotContain("Різноманітність");
        assertThat(DietOptimizationSolver.varietySuggestion(3)).contains("Зменште пріоритет «Різноманітність»");
    }

    @Test
    @DisplayName("Returns Ukrainian INFEASIBLE diagnostic when filters eliminate all recipes for a required meal type")
    void shouldReturnInfeasibilityWhenMealTypeHasNoEligibleRecipes() {
        DietOptimizationInput input = new DietOptimizationInput(
                1800, 100, 160, 40, 80, 150, 260,
                new BigDecimal("2500.00"),
                30,
                4,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 3, 3,
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(result.infeasibilityReport()).isNotNull();
        assertThat(result.infeasibilityReport().primaryReason()).contains("Перекус");
        assertThat(result.infeasibilityReport().suggestions()).isNotEmpty();
    }

    @Test
    @DisplayName("Emits single consolidated Ukrainian STALE_PRICE warning and enforces daily cook-time ceiling")
    void shouldEmitStalePriceWarningAndEnforceDailyCookTimeLimit() {
        List<RecipeData> forcedSlowAndStaleRecipes = List.of(
                recipe(1L, "Вівсянка з мигдалем", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(7L, 80), ing(16L, 20))),
                recipe(5L, "Курка з гречкою", MealType.LUNCH, PrepType.FROM_SCRATCH, 30, 300,
                        List.of(ing(1L, 180), ing(6L, 80))),
                recipe(10L, "Запечений лосось", MealType.DINNER, PrepType.FROM_SCRATCH, 40, 350,
                        List.of(ing(2L, 150), ing(8L, 70), ing(9L, 100)))
        );

        // Daily cook time = 10 + 30 + 40 = 80 min/day -> fits in 90 min/day and emits consolidated STALE_PRICE warning
        DietOptimizationInput feasibleInput = new DietOptimizationInput(
                1470, 90, 170, 30, 90, 140, 260,
                new BigDecimal("3500.00"),
                90,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 3, 3,
                sampleProducts,
                forcedSlowAndStaleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(feasibleInput);

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        var staleWarnings = result.warnings().stream().filter(w -> "STALE_PRICE".equals(w.code())).toList();
        assertThat(staleWarnings).hasSize(1);
        assertThat(staleWarnings.getFirst().message())
                .contains("Філе лосося")
                .contains("Мигдаль сирий");
        assertThat(result.warnings())
                .allSatisfy(w -> assertThat(w.message()).doesNotContain("Day ").doesNotContain("older than"));

        // With daily limit 45 min/day (< 80 min/day required), solver must honestly return INFEASIBLE with cook-time diagnosis
        DietOptimizationInput tooTightCookTime = new DietOptimizationInput(
                1470, 90, 170, 30, 90, 140, 260,
                new BigDecimal("3500.00"),
                45,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 3, 3,
                sampleProducts,
                forcedSlowAndStaleRecipes,
                Map.of()
        );

        DietOptimizationResult infeasible = solver.solve(tooTightCookTime);
        assertThat(infeasible.status()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(infeasible.infeasibilityReport()).isNotNull();
        assertThat(infeasible.infeasibilityReport().primaryReason()).contains("45 хв/день");
    }

    @Test
    @DisplayName("Avoids scheduling the same recipe on consecutive days when priorityVariety is high")
    void shouldAvoidConsecutiveDayRepeatsWhenVarietyPriorityHigh() {
        ProductData grainA = product(201L, "Гречка", 1000, "40.00", "350", "12", "3", "70", false, false);
        ProductData grainB = product(202L, "Рис", 1000, "40.00", "350", "12", "3", "70", false, false);
        ProductData grainC = product(203L, "Булгур", 1000, "40.00", "350", "12", "3", "70", false, false);

        List<RecipeData> recipes = List.of(
                recipe(1L, "Сніданок А", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(201L, 150))),
                recipe(2L, "Сніданок Б", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(202L, 150))),
                recipe(3L, "Сніданок В", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(203L, 150))),
                recipe(4L, "Обід базовий", MealType.LUNCH, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(201L, 150))),
                recipe(5L, "Вечеря базова", MealType.DINNER, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(202L, 150)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                1575, 40, 80, 5, 40, 250, 360,
                new BigDecimal("1000.00"),
                30,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                1, 3, 1, 5,
                List.of(grainA, grainB, grainC),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);

        List<Long> breakfastIds = result.selectedMeals().stream()
                .filter(m -> m.mealType() == MealType.BREAKFAST)
                .sorted(Comparator.comparingInt(SelectedMeal::dayOfWeek))
                .map(SelectedMeal::recipeId)
                .toList();

        assertThat(breakfastIds).hasSize(7);
        for (int i = 0; i < breakfastIds.size() - 1; i++) {
            assertThat(breakfastIds.get(i)).isNotEqualTo(breakfastIds.get(i + 1));
        }
    }

    @Test
    @DisplayName("Consolidates perishable purchases by reusing opened packs instead of opening extra perishable SKUs")
    void shouldConsolidatePerishablePurchasesAcrossMeals() {
        // Two identical-nutrition, identical-price perishable products with 350g packs:
        // Lunch always needs 200g of yogurtA (so yogurtA pack is already opened with 150g spare).
        // Breakfast can choose either yogurtA (100g, zero new SKU, reduces leftover to 50g)
        // or yogurtB (100g, opens brand-new perishable SKU with 250g leftover).
        ProductData yogurtA = product(301L, "Йогурт А", 350, "70.00", "100", "10", "3", "10", false, true);
        ProductData yogurtB = product(302L, "Йогурт Б", 350, "70.00", "100", "10", "3", "10", false, true);
        ProductData oats = product(303L, "Вівсянка", 1000, "40.00", "360", "12", "6", "62", false, false);

        List<RecipeData> recipes = List.of(
                recipe(1L, "Сніданок з Йогуртом А", MealType.BREAKFAST, PrepType.READY_MADE, 5, 150,
                        List.of(ing(301L, 100), ing(303L, 50))),
                recipe(2L, "Сніданок з Йогуртом Б", MealType.BREAKFAST, PrepType.READY_MADE, 5, 150,
                        List.of(ing(302L, 100), ing(303L, 50))),
                // Repeat cap (max 4 uses/week even at variety 1) needs a 2nd recipe on the preferred product
                recipe(5L, "Сніданок з Йогуртом А, варіант 2", MealType.BREAKFAST, PrepType.READY_MADE, 5, 150,
                        List.of(ing(301L, 100), ing(303L, 50))),
                recipe(3L, "Обід базовий з Йогуртом А", MealType.LUNCH, PrepType.READY_MADE, 5, 250,
                        List.of(ing(301L, 200), ing(303L, 50))),
                recipe(4L, "Вечеря базова", MealType.DINNER, PrepType.READY_MADE, 5, 150,
                        List.of(ing(303L, 150)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                1200, 40, 100, 15, 60, 150, 260,
                new BigDecimal("1500.00"),
                30,
                3,
                EnumSet.of(PrepType.READY_MADE),
                Set.of(),
                3, 3, 1, 1,
                List.of(yogurtA, yogurtB, oats),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        // Should reuse yogurtA instead of buying yogurtB
        assertThat(result.cartLines())
                .extracting(CartLine::productId)
                .contains(301L)
                .doesNotContain(302L);
    }

    @Test
    @DisplayName("Hits 2700 kcal target closely on 3 meals/day when high-calorie recipes and budget are available")
    void shouldHitHighCalorieTargetCloselyWith3Meals() {
        List<RecipeData> recipesWithHighCal = new ArrayList<>(sampleRecipes);
        recipesWithHighCal.add(recipe(101L, "Подвійна вівсянка з пастою та бананом", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 12, 420,
                List.of(ing(7L, 120), ing(10L, 150), ing(12L, 45), ing(4L, 100)))); // ~958 kcal
        recipesWithHighCal.add(recipe(102L, "Велика порція курки з гречкою та олією", MealType.LUNCH, PrepType.FROM_SCRATCH, 25, 480,
                List.of(ing(1L, 250), ing(6L, 140), ing(13L, 18), ing(15L, 80)))); // ~936 kcal
        recipesWithHighCal.add(recipe(103L, "Лосось із рисом, броколі та олією", MealType.DINNER, PrepType.FROM_SCRATCH, 30, 460,
                List.of(ing(2L, 180), ing(8L, 130), ing(9L, 120), ing(13L, 12)))); // ~974 kcal

        DietOptimizationInput input = new DietOptimizationInput(
                2700, 130, 210, 65, 115, 250, 380,
                new BigDecimal("3000.00"),
                75,
                3,
                EnumSet.allOf(PrepType.class),
                Set.of(),
                3, 3, 3, 3,
                sampleProducts,
                recipesWithHighCal,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.avgCalories())
                .isGreaterThanOrEqualTo(new BigDecimal("2619.00"))
                .isLessThanOrEqualTo(new BigDecimal("2781.00"));
    }

    @Test
    @DisplayName("Strictly respects fat corridor instead of overshooting fat just to gain extra calories")
    void shouldRespectFatCorridorInsteadOfOvershootingForCalories() {
        // High-fat option gives 853 kcal & 35g fat per meal (2560 kcal, 105g fat/day -> overshoots 75g maxFat by +30g).
        // Lean option gives 832 kcal & 20g fat per meal (2496 kcal = 97.5% of 2560, 60g fat/day -> inside 50..75g corridor!).
        ProductData leanBase = productWithShelf(401L, "Курка і крупа", 1000, "90.00", "208", "18", "5", "22.75", false, ShelfLifeCategory.LONG, "г", 1);
        ProductData fattyBase = productWithShelf(402L, "Жирна страва", 1000, "90.00", "213", "16", "8.75", "17.63", false, ShelfLifeCategory.LONG, "г", 1);

        List<RecipeData> recipes = List.of(
                recipe(1L, "Пісний сніданок", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 400, List.of(ing(401L, 400))),
                recipe(2L, "Жирний сніданок", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 400, List.of(ing(402L, 400))),
                recipe(3L, "Пісний обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 400, List.of(ing(401L, 400))),
                recipe(4L, "Жирний обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 400, List.of(ing(402L, 400))),
                recipe(5L, "Пісна вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 400, List.of(ing(401L, 400))),
                recipe(6L, "Жирна вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 400, List.of(ing(402L, 400))),
                // Repeat cap (max 4 uses/week) needs 2 lean recipes per meal type to keep a fully lean week possible
                recipe(7L, "Пісний сніданок 2", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 400, List.of(ing(401L, 400))),
                recipe(8L, "Пісний обід 2", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 400, List.of(ing(401L, 400))),
                recipe(9L, "Пісна вечеря 2", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 400, List.of(ing(401L, 400)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                2560, 150, 240, 50, 75, 220, 320,
                new BigDecimal("3000.00"),
                45,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 1, 1,
                List.of(leanBase, fattyBase),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.avgFat())
                .isGreaterThanOrEqualTo(new BigDecimal("50.00"))
                .isLessThanOrEqualTo(new BigDecimal("75.00"));
    }

    @Test
    @DisplayName("Prefers MEDIUM shelf-life leftover over SHORT shelf-life leftover, and LONG over MEDIUM")
    void shouldApplyThreeTierShelfLifePenalties() {
        ProductData shortProd = productWithShelf(501L, "Свіжий продукт", 1000, "100.00", "300", "20", "10", "30", false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData mediumProd = productWithShelf(502L, "Середній термін", 1000, "100.00", "300", "20", "10", "30", false, ShelfLifeCategory.MEDIUM, "г", 1);
        ProductData exactBase = productWithShelf(503L, "Точна база", 700, "80.00", "300", "20", "10", "30", false, ShelfLifeCategory.LONG, "г", 1);

        List<RecipeData> recipes = List.of(
                recipe(1L, "Сніданок SHORT", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(501L, 50))),
                recipe(2L, "Сніданок MEDIUM", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(502L, 50))),
                // Repeat cap (max 4 uses/week even at variety 1) needs a 2nd recipe on the preferred product
                recipe(5L, "Сніданок MEDIUM 2", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(502L, 50))),
                recipe(3L, "Обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(503L, 50))),
                recipe(4L, "Вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(503L, 50)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                435, 20, 60, 5, 40, 20, 80,
                new BigDecimal("1000.00"),
                30,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 1, 1,
                List.of(shortProd, mediumProd, exactBase),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.selectedMeals())
                .filteredOn(m -> m.mealType() == MealType.BREAKFAST)
                .allMatch(m -> m.recipeId().equals(2L) || m.recipeId().equals(5L));
    }

    @Test
    @DisplayName("Auto-absorbs micro-leftovers (<= 50g and <= 15% of pack) for SHORT non-piece products into largest dish")
    void shouldAutoAbsorbShortMicroLeftoversAndSkipPieceProducts() {
        // Chicken (SHORT, 700g pack, 'г'): 7 * 95g = 665g -> 35g leftover (<= 50g and 35/700 = 5% <= 15%) -> absorbed!
        // Eggs (MEDIUM, 600g pack, 'шт', 60g/pc): 7 * 80g = 560g -> 40g leftover -> NOT SHORT and 'шт' -> NOT absorbed!
        // Also test a SHORT piece product just to verify 'шт' guard: 35g leftover on 'шт' must NOT be absorbed.
        ProductData chicken = productWithShelf(601L, "Куряче філе", 700, "140.00", "100", "20", "2", "0", false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData shortPieces = productWithShelf(602L, "Штучний SHORT", 600, "60.00", "150", "12", "10", "1", false, ShelfLifeCategory.SHORT, "шт", 60);
        ProductData oats = productWithShelf(603L, "Вівсянка", 700, "40.00", "350", "12", "6", "60", false, ShelfLifeCategory.LONG, "г", 1);

        List<RecipeData> deterministicRecipes = List.of(
                recipe(1L, "Сніданок", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(603L, 100), ing(602L, 80))),
                recipe(2L, "Обід малий", MealType.LUNCH, PrepType.FROM_SCRATCH, 20, 250,
                        List.of(ing(601L, 45))),
                recipe(3L, "Вечеря велика", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 450,
                        List.of(ing(601L, 50)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                550, 20, 120, 5, 60, 40, 120,
                new BigDecimal("2000.00"),
                60,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 1, 1,
                List.of(chicken, shortPieces, oats),
                deterministicRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);

        Map<Long, CartLine> cartByProd = result.cartLines().stream()
                .collect(Collectors.toMap(CartLine::productId, Function.identity()));

        // Chicken 35g micro-leftover absorbed -> totalNeededG = 700, leftoverG = 0
        assertThat(cartByProd.get(601L).totalNeededG()).isEqualTo(700);
        assertThat(cartByProd.get(601L).leftoverG()).isEqualTo(0);

        // Largest dish using chicken is recipe 3 (portionWeightG = 450) -> gets +35g adjustment
        List<SelectedMeal> adjustedMeals = result.selectedMeals().stream()
                .filter(m -> !m.ingredientAdjustments().isEmpty())
                .toList();
        assertThat(adjustedMeals).hasSize(1);
        assertThat(adjustedMeals.getFirst().recipeId()).isEqualTo(3L);
        assertThat(adjustedMeals.getFirst().ingredientAdjustments()).containsEntry(601L, 35);

        // Piece product ('шт') must NOT be auto-absorbed
        assertThat(cartByProd.get(602L).leftoverG()).isEqualTo(40);

        // Avg calories strictly follows 4*P + 9*F + 4*(C - Fiber) + 2*Fiber and includes absorbed 35g of chicken:
        // oats(100g: 12P, 6F, 60C, 0Fib -> 342) + shortPieces(80g: 12P, 10F, 1C -> 113.6) + chicken(95g: 20P, 2F, 0C -> 93.1) = 548.70
        // + 35g chicken / 7 days (= 5g/day -> +4.90 kcal/day) = 553.60 kcal/day
        assertThat(result.avgCalories()).isEqualByComparingTo("553.60");
    }

    @Test
    @DisplayName("Auto-absorbs 40g leftover from 400g total purchased (2 x 200g SHORT packs) using totalPurchasedGrams threshold")
    void shouldAutoAbsorb40gLeftoverFrom400gTotalPurchased() {
        // Avocado: 200g pack, SHORT, 'г'. Weekly need = 360g (6 days * 50g + 1 day * 60g or 7 * 51g -> let's use 360g via 7*50 + ... wait: deterministic 1 recipe/slot -> 7 * 52 = 364g, leftover = 36g, OR 2 slots using 30g + 21g = 51g/day -> 357g -> 43g leftover;
        // Even cleaner: 40g leftover exact -> need 360g/week: e.g. 52g/day is 364g; to get exact 360g with 7 days, use 30g pantry + 390g needed? No, with pantry=0: 400g purchased (2 packs * 200g), if pantry=0 and 7*51 = 357g -> leftover = 43g (43/200 = 21.5% > 15% of single pack, but 43/400 = 10.75% <= 15% of totalPurchasedGrams and <= 50g!).
        // Or with pantry=10g and 7*53 = 371g -> deficit=361g -> 2 packs (400g) + 10g pantry = 410g -> leftover=39g;
        // With pantry=4g and 7*52 = 364g -> deficit=360g -> 2 packs (400g) -> totalProvided=404g -> leftover=40g!
        // 40g is 20% of 200g single pack (previously NOT absorbed), but 10% of 400g totalPurchasedGrams (<= 15% and <= 50g -> absorbed to 0g!).
        ProductData avocado = productWithFiber(801L, "Авокадо Хасс", 200, "79.90", "160", "2.0", "14.7", "8.5", "6.7",
                false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData oats = productWithFiber(802L, "Вівсяні пластівці", 700, "40.00", "350", "12.3", "6.2", "61.8", "10.6",
                false, ShelfLifeCategory.LONG, "г", 1);

        List<RecipeData> deterministicRecipes = List.of(
                recipe(1L, "Тост з авокадо", MealType.BREAKFAST, PrepType.READY_MADE, 5, 250,
                        List.of(ing(801L, 52), ing(802L, 50))),
                recipe(2L, "Обід з вівсянкою", MealType.LUNCH, PrepType.FROM_SCRATCH, 10, 300,
                        List.of(ing(802L, 50))),
                recipe(3L, "Вечеря легка", MealType.DINNER, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(802L, 50)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                580, 10, 80, 5, 50, 50, 160,
                new BigDecimal("1500.00"),
                30,
                3,
                EnumSet.allOf(PrepType.class),
                Set.of(),
                3, 3, 1, 1,
                List.of(avocado, oats),
                deterministicRecipes,
                Map.of(801L, 4) // 7*52 = 364g needed, 4g pantry -> deficit 360g -> buy 2 packs = 400g -> leftover = 40g
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);

        CartLine avocadoLine = result.cartLines().stream()
                .filter(c -> c.productId().equals(801L))
                .findFirst()
                .orElseThrow();
        assertThat(avocadoLine.packagesToBuy()).isEqualTo(2);
        assertThat(avocadoLine.pantryUsedG()).isEqualTo(4);
        assertThat(avocadoLine.totalNeededG()).isEqualTo(404);
        assertThat(avocadoLine.leftoverG()).isEqualTo(0);

        List<SelectedMeal> adjustedMeals = result.selectedMeals().stream()
                .filter(m -> m.ingredientAdjustments().containsKey(801L))
                .toList();
        assertThat(adjustedMeals).hasSize(1);
        assertThat(adjustedMeals.getFirst().ingredientAdjustments()).containsEntry(801L, 40);
    }

    @Test
    @DisplayName("Calculates calories strictly via 4*P + 9*F + 4*(C - Fiber) + 2*Fiber and computes reference TEF")
    void shouldCalculateCaloriesWithFiberAndReferenceTef() {
        // Oats: P=12, F=6, C=60, Fiber=10 -> per 100g: 4*12 + 9*6 + 4*(60-10) + 2*10 = 48 + 54 + 200 + 20 = 322 kcal
        // Chicken: P=25, F=2, C=0, Fiber=0 -> per 100g: 4*25 + 9*2 = 118 kcal
        ProductData oats = productWithFiber(901L, "Вівсянка", 700, "40.00", "999", "12.00", "6.00", "60.00", "10.00",
                false, ShelfLifeCategory.LONG, "г", 1);
        ProductData chicken = productWithFiber(902L, "Курка", 700, "100.00", "999", "25.00", "2.00", "0.00", "0.00",
                false, ShelfLifeCategory.LONG, "г", 1);

        // Daily intake: 100g oats (12P, 6F, 60C, 10Fib -> 322 kcal) + 200g chicken (50P, 4F, 0C, 0Fib -> 236 kcal)
        // Daily totals: P=62, F=10, C=60, Fiber=10, Calories = 4*62 + 9*10 + 4*(60-10) + 2*10 = 248 + 90 + 200 + 20 = 558.00
        // Reference TEF = round(62 * 4 * 0.25 + (60 - 10) * 4 * 0.07 + 10 * 9 * 0.02)
        //               = round(62 + 14 + 1.8) = round(77.8) = 78
        // Effective kcal = 558.00 - 78 = 480.00
        List<RecipeData> deterministicRecipes = List.of(
                recipe(1L, "Сніданок", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(901L, 100))),
                recipe(2L, "Обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 100, List.of(ing(902L, 100))),
                recipe(3L, "Вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 100, List.of(ing(902L, 100)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                558, 50, 80, 5, 20, 40, 80,
                new BigDecimal("1000.00"),
                45,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 1, 1,
                List.of(oats, chicken),
                deterministicRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.avgProtein()).isEqualByComparingTo("62.00");
        assertThat(result.avgFat()).isEqualByComparingTo("10.00");
        assertThat(result.avgCarbs()).isEqualByComparingTo("60.00");
        assertThat(result.avgDailyFiberG()).isEqualByComparingTo("10.00");
        assertThat(result.avgCalories()).isEqualByComparingTo("558.00");
        assertThat(result.avgDailyTefKcal()).isEqualByComparingTo("78");
        assertThat(result.avgDailyEffectiveKcal()).isEqualByComparingTo("480.00");
    }

    @Test
    @DisplayName("5 meals/day (2 snacks) never schedules the same snack/recipe twice within the same day")
    void shouldNotDuplicateSnackOrRecipeWithinSameDayFor5Meals() {
        DietOptimizationInput input = new DietOptimizationInput(
                2000, 90, 175, 45, 95, 160, 290,
                new BigDecimal("2200.00"),
                60,
                5,
                EnumSet.allOf(PrepType.class),
                Set.of(),
                4, 3, 3, 1, // low variety priority so without same-day constraint solver would duplicate cheapest snack!
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.selectedMeals()).hasSize(7 * 5);

        Map<Integer, List<SelectedMeal>> byDay = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::dayOfWeek));

        for (int day = 1; day <= 7; day++) {
            List<SelectedMeal> dayMeals = byDay.get(day);
            assertThat(dayMeals).hasSize(5);

            List<Long> recipeIds = dayMeals.stream().map(SelectedMeal::recipeId).toList();
            assertThat(recipeIds)
                    .as("Day %d should not repeat any recipe across its 5 slots", day)
                    .doesNotHaveDuplicates();

            List<Long> snackIds = dayMeals.stream()
                    .filter(m -> m.mealType() == MealType.SNACK)
                    .map(SelectedMeal::recipeId)
                    .toList();
            assertThat(snackIds).hasSize(2).doesNotHaveDuplicates();
        }
    }

    @Test
    @DisplayName("5 meals/day stays FEASIBLE when exclusions leave only 1 unique eligible snack recipe")
    void shouldRemainFeasibleWhenOnlyOneSnackEligibleFor5Meals() {
        // Exclude yogurt (5L) and eggs (3L) so only snack 13L (apple + peanut butter) remains out of 3 snacks
        DietOptimizationInput input = new DietOptimizationInput(
                1800, 70, 170, 35, 100, 140, 290,
                new BigDecimal("2500.00"),
                60,
                5,
                EnumSet.allOf(PrepType.class),
                Set.of(3L, 5L),
                3, 3, 3, 3,
                sampleProducts,
                sampleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.selectedMeals()).hasSize(7 * 5);
    }

    @Test
    @DisplayName("Progressive penalty on half-empty SHORT packs (>30% leftover) favors fuller pack utilization")
    void shouldPenalizeHalfEmptyShortPacksProgressively() {
        // Both recipes use a 400g SHORT pack costing 40 UAH with identical nutrition per 100g:
        // Recipe 1 uses 120g/week (280g leftover = 70% wasted -> heavy progressive >30% penalty).
        // Recipe 2 uses 360g/week (40g leftover = 10% -> absorbable micro-leftover, almost zero penalty).
        ProductData breadA = productWithShelf(701L, "Хліб А", 400, "40.00", "250", "10", "3", "45", false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData breadB = productWithShelf(702L, "Хліб Б", 400, "40.00", "250", "10", "3", "45", false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData filler = productWithShelf(703L, "База", 700, "40.00", "250", "10", "3", "45", false, ShelfLifeCategory.LONG, "г", 1);

        List<RecipeData> recipes = List.of(
                // 7 * 17g ~= 119g (281g leftover on breadA) + 33g filler = 50g total
                recipe(1L, "Мало хліба А", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 5, 100,
                        List.of(ing(701L, 17), ing(703L, 33))),
                // 7 * 51g = 357g (43g leftover on breadB -> micro-leftover absorbed to 0g!)
                recipe(2L, "Повна пачка хліба Б", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 5, 100,
                        List.of(ing(702L, 51))),
                // Repeat cap (max 4 uses/week even at variety 1) needs a 2nd recipe on the preferred product
                recipe(5L, "Повна пачка хліба Б, варіант 2", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 5, 100,
                        List.of(ing(702L, 51))),
                recipe(3L, "Обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(703L, 50))),
                recipe(4L, "Вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 10, 100, List.of(ing(703L, 50)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                375, 10, 50, 2, 20, 40, 100,
                new BigDecimal("1000.00"),
                30,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 1, 1,
                List.of(breadA, breadB, filler),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        // Solver picks breadB recipes 2/5 (43g -> auto-absorbed to 0g) instead of leaving breadA 70% empty
        assertThat(result.selectedMeals())
                .filteredOn(m -> m.mealType() == MealType.BREAKFAST)
                .allMatch(m -> m.recipeId().equals(2L) || m.recipeId().equals(5L));
        CartLine breadBLine = result.cartLines().stream()
                .filter(c -> c.productId().equals(702L))
                .findFirst()
                .orElseThrow();
        assertThat(breadBLine.leftoverG()).isEqualTo(0);
    }

    @Test
    @DisplayName("Keeps every day within ±8% of targetCalories, 7-day avg within ±3%, and daily cook time <= maxCookTimeMin")
    void shouldKeepEveryDayWithinPlusMinus8PercentAndWeeklyAvgWithin3PercentOfTargetCalories() {
        List<RecipeData> mixedRecipes = new ArrayList<>(sampleRecipes);
        mixedRecipes.add(recipe(101L, "Подвійна вівсянка з пастою та бананом", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 12, 420,
                List.of(ing(7L, 120), ing(10L, 150), ing(12L, 45), ing(4L, 100))));
        mixedRecipes.add(recipe(102L, "Велика порція курки з гречкою та олією", MealType.LUNCH, PrepType.FROM_SCRATCH, 25, 480,
                List.of(ing(1L, 250), ing(6L, 140), ing(13L, 18), ing(15L, 80))));
        mixedRecipes.add(recipe(103L, "Лосось із рисом, броколі та олією", MealType.DINNER, PrepType.FROM_SCRATCH, 30, 460,
                List.of(ing(2L, 180), ing(8L, 130), ing(9L, 120), ing(13L, 12))));

        int targetCalories = 2600;
        int maxDailyCookTime = 75;
        DietOptimizationInput input = new DietOptimizationInput(
                targetCalories, 130, 220, 60, 115, 220, 380,
                new BigDecimal("3500.00"),
                maxDailyCookTime,
                4,
                EnumSet.allOf(PrepType.class),
                Set.of(),
                3, 3, 3, 3,
                sampleProducts,
                mixedRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);

        // 7-day average within [0.97..1.03] * targetCalories
        assertThat(result.avgCalories().doubleValue())
                .isBetween(targetCalories * 0.97 - 5.0, targetCalories * 1.03 + 5.0);

        Map<Long, ProductData> prodById = sampleProducts.stream()
                .collect(Collectors.toMap(ProductData::id, Function.identity()));
        Map<Long, RecipeData> recipeById = mixedRecipes.stream()
                .collect(Collectors.toMap(RecipeData::id, Function.identity()));

        Map<Integer, List<SelectedMeal>> byDay = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::dayOfWeek));

        double minAllowed = targetCalories * 0.92;
        double maxAllowed = targetCalories * 1.08;

        for (int day = 1; day <= 7; day++) {
            BigDecimal dayKcal = BigDecimal.ZERO;
            int dayCookMin = 0;
            for (SelectedMeal meal : byDay.get(day)) {
                RecipeData r = recipeById.get(meal.recipeId());
                dayCookMin += r.cookTimeMin();
                BigDecimal p = BigDecimal.ZERO, f = BigDecimal.ZERO, c = BigDecimal.ZERO, fib = BigDecimal.ZERO;
                for (IngredientData ing : r.ingredients()) {
                    ProductData prod = prodById.get(ing.productId());
                    BigDecimal factor = BigDecimal.valueOf(ing.amountG()).divide(BigDecimal.valueOf(100), 6, java.math.RoundingMode.HALF_UP);
                    p = p.add(prod.proteinPer100g().multiply(factor));
                    f = f.add(prod.fatPer100g().multiply(factor));
                    c = c.add(prod.carbsPer100g().multiply(factor));
                    fib = fib.add(prod.effectiveFiberPer100g().multiply(factor));
                }
                dayKcal = dayKcal.add(NutritionCalculator.calculateCaloriesExact(p, f, c, fib));
            }
            assertThat(dayKcal.doubleValue())
                    .as("Day %d calories should stay within ±8%% of %d kcal", day, targetCalories)
                    .isBetween(minAllowed - 5.0, maxAllowed + 5.0);
            assertThat(dayCookMin)
                    .as("Day %d total cook time should be <= %d min/day", day, maxDailyCookTime)
                    .isLessThanOrEqualTo(maxDailyCookTime);
        }
    }

    @Test
    @DisplayName("Returns INFEASIBLE diagnostic when budget is too small to hit targetCalories corridor")
    void shouldReturnInfeasibleDiagnosticWhenBudgetTooLowForTargetCalories() {
        // Cheap low-cal meals (~900 kcal/day) easily fit in 900 UAH,
        // while high-cal meals (~2600 kcal/day) require > 1800 UAH.
        ProductData cheapLowCal = productWithShelf(951L, "Легкий овоч", 1000, "50.00", "100", "5", "1", "18", false, ShelfLifeCategory.LONG, "г", 1);
        ProductData priceyHighCal = productWithShelf(952L, "Ситне філе з крупою", 1000, "320.00", "260", "20", "6", "32", false, ShelfLifeCategory.LONG, "г", 1);

        List<RecipeData> recipes = List.of(
                recipe(1L, "Легкий сніданок", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 300, List.of(ing(951L, 300))),
                recipe(2L, "Ситний сніданок", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 330, List.of(ing(952L, 330))),
                recipe(3L, "Легкий обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 300, List.of(ing(951L, 300))),
                recipe(4L, "Ситний обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 340, List.of(ing(952L, 340))),
                recipe(5L, "Легка вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 300, List.of(ing(951L, 300))),
                recipe(6L, "Ситна вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 330, List.of(ing(952L, 330)))
        );

        BigDecimal insufficientBudget = new BigDecimal("1200.00");
        DietOptimizationInput input = new DietOptimizationInput(
                2600, 120, 220, 40, 90, 200, 360,
                insufficientBudget,
                45,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 3, 3,
                List.of(cheapLowCal, priceyHighCal),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.INFEASIBLE);
        assertThat(result.infeasibilityReport()).isNotNull();
        assertThat(result.infeasibilityReport().estimatedMinBudgetUah()).isGreaterThan(insufficientBudget);
        assertThat(result.infeasibilityReport().primaryReason()).contains("2600");
    }

    @Test
    @DisplayName("Does not open a 600g SHORT turkey pack for a single 170g dish leaving 430g (>40%) leftover")
    void shouldNotOpenShortTurkeyPackForSingleMealWithHugeLeftover() {
        ProductData chicken = productWithShelf(961L, "Куряче філе охолоджене", 700, "139.00", "113", "23.6", "1.9", "0.4", false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData turkey = productWithShelf(962L, "Філе індички охолоджене", 600, "139.00", "114", "23.5", "2.0", "0.0", false, ShelfLifeCategory.SHORT, "г", 1);
        ProductData buckwheat = productWithShelf(963L, "Крупа гречана", 1000, "45.00", "350", "13.3", "3.4", "71.5", false, ShelfLifeCategory.LONG, "г", 1);

        // Lunch uses 200g chicken + 100g buckwheat (~596 kcal)
        // Dinner A uses 200g chicken + 100g buckwheat (~596 kcal) -> 7*(200+200) = 2800g = 4 exact 700g packs (0g leftover)
        // Dinner B uses 170g turkey + 105g buckwheat (~580 kcal) -> slightly faster, would tempt variety if 40% cap weren't enforced!
        List<RecipeData> recipes = List.of(
                recipe(1L, "Сніданок з гречкою", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(963L, 180))),
                recipe(2L, "Курка з гречкою на обід", MealType.LUNCH, PrepType.FROM_SCRATCH, 20, 300, List.of(ing(961L, 200), ing(963L, 100))),
                recipe(3L, "Курка з гречкою на вечерю", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 300, List.of(ing(961L, 200), ing(963L, 100))),
                recipe(4L, "Індичка з гречкою на вечерю", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 275, List.of(ing(962L, 170), ing(963L, 105)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                1855, 100, 200, 15, 70, 200, 340,
                new BigDecimal("2000.00"),
                60,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 3, 5,
                List.of(chicken, turkey, buckwheat),
                recipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);
        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);

        Optional<CartLine> turkeyLine = result.cartLines().stream()
                .filter(c -> c.productId().equals(962L))
                .findFirst();

        // Turkey must either not be opened at all, or if opened, leftover must not exceed 40% of 600g (240g)
        if (turkeyLine.isPresent() && turkeyLine.get().packagesToBuy() > 0) {
            assertThat(turkeyLine.get().leftoverG())
                    .as("Packaged SHORT turkey leftover must stay <= 40%% of 600g pack (240g)")
                    .isLessThanOrEqualTo(240);
        } else {
            assertThat(turkeyLine).isEmpty();
        }
    }

    // ---------- User priorities (1..5) change objective weights ----------

    /**
     * Маленький набір: 3 крупи з однаковою поживністю (LONG, без штрафів залишків), що відрізняються ціною,
     * і по 3 рецепти на кожен прийом їжі (дешевий і повільний, середній, дорогий і швидкий).
     */
    private static final List<ProductData> PRIORITY_PRODUCTS = List.of(
            productWithShelf(1001L, "Крупа дешева", 1000, "30.00", "355", "12", "3", "70", false, ShelfLifeCategory.LONG, "г", 1),
            productWithShelf(1002L, "Крупа середня", 1000, "120.00", "355", "12", "3", "70", false, ShelfLifeCategory.LONG, "г", 1),
            productWithShelf(1003L, "Крупа дорога", 1000, "200.00", "355", "12", "3", "70", false, ShelfLifeCategory.LONG, "г", 1)
    );

    private static final List<RecipeData> PRIORITY_RECIPES = List.of(
            recipe(2001L, "Сніданок дешевий", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 30, 200, List.of(ing(1001L, 200))),
            recipe(2002L, "Сніданок середній", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 15, 200, List.of(ing(1002L, 200))),
            recipe(2003L, "Сніданок швидкий", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 5, 200, List.of(ing(1003L, 200))),
            recipe(2004L, "Обід дешевий", MealType.LUNCH, PrepType.FROM_SCRATCH, 30, 200, List.of(ing(1001L, 200))),
            recipe(2005L, "Обід середній", MealType.LUNCH, PrepType.FROM_SCRATCH, 15, 200, List.of(ing(1002L, 200))),
            recipe(2006L, "Обід швидкий", MealType.LUNCH, PrepType.FROM_SCRATCH, 5, 200, List.of(ing(1003L, 200))),
            recipe(2007L, "Вечеря дешева", MealType.DINNER, PrepType.FROM_SCRATCH, 30, 200, List.of(ing(1001L, 200))),
            recipe(2008L, "Вечеря середня", MealType.DINNER, PrepType.FROM_SCRATCH, 15, 200, List.of(ing(1002L, 200))),
            recipe(2009L, "Вечеря швидка", MealType.DINNER, PrepType.FROM_SCRATCH, 5, 200, List.of(ing(1003L, 200)))
    );

    private static DietOptimizationInput priorityInput(int cost, int macros, int time, int variety) {
        // 3 x 200g x 3.55 kcal/g = 2130 kcal/day: every combination hits target exactly
        return new DietOptimizationInput(
                2130, 50, 100, 10, 40, 300, 500,
                new BigDecimal("3000.00"),
                120,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                cost, macros, time, variety,
                PRIORITY_PRODUCTS,
                PRIORITY_RECIPES,
                Map.of()
        );
    }

    /** Penalized repeats: uses above 2 per week plus same recipe on consecutive days. */
    private static int countRepeats(DietOptimizationResult result) {
        Map<Long, Long> uses = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::recipeId, Collectors.counting()));
        int repeats = uses.values().stream().mapToInt(n -> (int) Math.max(0, n - 2)).sum();
        Map<Integer, Set<Long>> byDay = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::dayOfWeek,
                        Collectors.mapping(SelectedMeal::recipeId, Collectors.toSet())));
        for (int d = 1; d < 7; d++) {
            Set<Long> common = new HashSet<>(byDay.get(d));
            common.retainAll(byDay.get(d + 1));
            repeats += common.size();
        }
        return repeats;
    }

    @Test
    @DisplayName("priorityCost = 5 yields a cart no more expensive than priorityCost = 1")
    void shouldNotIncreaseCostWhenCostPriorityHigh() {
        DietOptimizationSolver deterministic = new DietOptimizationSolver(1, 42);

        DietOptimizationResult costFirst = deterministic.solve(priorityInput(5, 1, 1, 1));
        DietOptimizationResult costLast = deterministic.solve(priorityInput(1, 5, 5, 5));

        assertThat(costFirst.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(costLast.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(costFirst.totalCostUah()).isLessThanOrEqualTo(costLast.totalCostUah());
    }

    @Test
    @DisplayName("priorityVariety = 5 yields no more recipe repeats than priorityVariety = 1")
    void shouldNotIncreaseRepeatsWhenVarietyPriorityHigh() {
        DietOptimizationSolver deterministic = new DietOptimizationSolver(1, 42);

        DietOptimizationResult varied = deterministic.solve(priorityInput(1, 3, 3, 5));
        DietOptimizationResult monotone = deterministic.solve(priorityInput(5, 3, 3, 1));

        assertThat(varied.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(monotone.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(countRepeats(varied)).isLessThanOrEqualTo(countRepeats(monotone));
    }

    @Test
    @DisplayName("priorityTime = 5 yields total cook time no longer than priorityTime = 1")
    void shouldNotIncreaseCookTimeWhenTimePriorityHigh() {
        DietOptimizationSolver deterministic = new DietOptimizationSolver(1, 42);

        DietOptimizationResult fast = deterministic.solve(priorityInput(3, 3, 5, 3));
        DietOptimizationResult slow = deterministic.solve(priorityInput(3, 3, 1, 3));

        assertThat(fast.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(slow.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(fast.totalCookTimeMin()).isLessThanOrEqualTo(slow.totalCookTimeMin());
    }

    // ---------- Hard weekly repeat limit (priorityVariety) ----------

    /** 4 recipes per meal type: one on a cheap grain, three on an expensive one (identical nutrition). */
    private static List<RecipeData> fourRecipesPerMealType() {
        List<RecipeData> recipes = new ArrayList<>();
        long id = 3001L;
        for (MealType mt : List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER)) {
            recipes.add(recipe(id++, mt + " дешевий", mt, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(1001L, 200))));
            for (int k = 0; k < 3; k++) {
                recipes.add(recipe(id++, mt + " дорогий " + k, mt, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(1003L, 200))));
            }
        }
        return recipes;
    }

    private static DietOptimizationInput repeatLimitInput(String budget, int cost, int variety, List<RecipeData> recipes) {
        return new DietOptimizationInput(
                2130, 50, 100, 10, 40, 300, 500,
                new BigDecimal(budget),
                120,
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                cost, 1, 1, variety,
                PRIORITY_PRODUCTS,
                recipes,
                Map.of()
        );
    }

    @Test
    @DisplayName("priorityVariety = 5: no recipe appears more than 2 times per week even when repeating is cheaper")
    void shouldEnforceHardRepeatLimitAtVarietyFive() {
        DietOptimizationResult result = new DietOptimizationSolver(1, 42)
                .solve(repeatLimitInput("3000.00", 5, 5, fourRecipesPerMealType()));

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        Map<Long, Long> uses = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::recipeId, Collectors.counting()));
        assertThat(uses.values()).allSatisfy(n -> assertThat(n).isLessThanOrEqualTo(2L));
    }

    @Test
    @DisplayName("priorityVariety = 1: still no recipe more than 4 times per week, the cap is reached but never exceeded")
    void shouldCapRepeatsAtFourEvenWhenVarietyPriorityIsLowest() {
        DietOptimizationResult result = new DietOptimizationSolver(1, 42)
                .solve(repeatLimitInput("3000.00", 5, 1, fourRecipesPerMealType()));

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.warnings()).noneMatch(w -> "VARIETY_RELAXED".equals(w.code()));
        Map<Long, Long> uses = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::recipeId, Collectors.counting()));
        // cost priority 5 would repeat the cheap recipe 7 times; the cap of 4 binds but is never exceeded
        // (which cheap recipe reaches 4 depends on package granularity, so only the maximum is asserted)
        assertThat(uses.values().stream().mapToLong(Long::longValue).max().orElseThrow()).isEqualTo(4L);
    }

    @Test
    @DisplayName("Repeat limit auto-relaxes when a meal type has too few eligible recipes (never INFEASIBLE because of variety)")
    void shouldRelaxRepeatLimitWhenTooFewRecipes() {
        // Only one dinner recipe: limit 2 is impossible for 7 dinners -> relaxed to 7
        List<RecipeData> recipes = new ArrayList<>(fourRecipesPerMealType().stream()
                .filter(r -> r.mealType() != MealType.DINNER)
                .toList());
        recipes.add(recipe(3999L, "Єдина вечеря", MealType.DINNER, PrepType.FROM_SCRATCH, 10, 200, List.of(ing(1001L, 200))));

        DietOptimizationResult result = new DietOptimizationSolver(1, 42)
                .solve(repeatLimitInput("3000.00", 3, 5, recipes));

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.selectedMeals())
                .filteredOn(m -> m.mealType() == MealType.DINNER)
                .hasSize(7)
                .allMatch(m -> m.recipeId().equals(3999L));
    }

    @Test
    @DisplayName("When only the repeat limit blocks the plan, relaxes it and warns to lower «Різноманітність»")
    void shouldRelaxRepeatLimitWithWarningWhenItIsTheOnlyBlocker() {
        // Cheap-only week costs 150 UAH; with max 2 cheap meals per type the cart needs ~660 UAH > 300 UAH budget
        DietOptimizationResult result = new DietOptimizationSolver(1, 42)
                .solve(repeatLimitInput("300.00", 3, 5, fourRecipesPerMealType()));

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.totalCostUah()).isLessThanOrEqualTo(new BigDecimal("300.00"));
        assertThat(result.warnings())
                .filteredOn(w -> "VARIETY_RELAXED".equals(w.code()))
                .singleElement()
                .satisfies(w -> assertThat(w.message()).contains(DietOptimizationSolver.VARIETY_SUGGESTION));

        // Бюджет вміщає лише тиждень з однієї дешевої страви: навіть 4 повтори не вкладаються,
        // тому лише тут (останній крок) ліміт знято повністю
        assertThat(result.solverStatus()).contains("без ліміту повторів");

        // A plan that fits the limit gets no such warning
        DietOptimizationResult roomy = new DietOptimizationSolver(1, 42)
                .solve(repeatLimitInput("3000.00", 3, 5, fourRecipesPerMealType()));
        assertThat(roomy.warnings()).noneMatch(w -> "VARIETY_RELAXED".equals(w.code()));
    }

    @Test
    @DisplayName("Two-phase search for every variety priority when the repeat limit binds (variety 1 and 3 too)")
    void twoPhaseForAllVarietyPrioritiesWhenLimitBinds() {
        for (int variety : new int[]{1, 3, 5}) {
            DietOptimizationResult result = new DietOptimizationSolver(1, 42)
                    .solve(repeatLimitInput("3000.00", 3, variety, fourRecipesPerMealType()));
            assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
            assertThat(result.solverStatus()).as("variety %d", variety).contains("2 фази");
            assertThat(result.warnings()).noneMatch(w -> "VARIETY_RELAXED".equals(w.code()));
        }
    }

    @Test
    @DisplayName("Budget fits 4 repeats but not 2 or 3: the limit is relaxed step by step to 4, not removed")
    void relaxesRepeatLimitGraduallyInsteadOfRemovingIt() {
        // ~7 UAH cheap meal, ~41 UAH expensive: limit 2 ≈ 660, limit 3 ≈ 560, limit 4 ≈ 460 UAH
        DietOptimizationResult result = new DietOptimizationSolver(1, 42)
                .solve(repeatLimitInput("510.00", 3, 5, fourRecipesPerMealType()));

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.totalCostUah()).isLessThanOrEqualTo(new BigDecimal("510.00"));
        assertThat(result.solverStatus()).contains("ліміт повторів 4");
        Map<Long, Long> uses = result.selectedMeals().stream()
                .collect(Collectors.groupingBy(SelectedMeal::recipeId, Collectors.counting()));
        assertThat(uses.values().stream().mapToLong(Long::longValue).max().orElseThrow()).isEqualTo(4L);
        assertThat(result.warnings())
                .filteredOn(w -> "VARIETY_RELAXED".equals(w.code()))
                .singleElement()
                .satisfies(w -> assertThat(w.message()).contains("послаблено до 4 разів"));
    }

    @Test
    @DisplayName("Relaxation ladder: limit, limit + 1, then up to 4 repeats")
    void relaxationLadder() {
        assertThat(DietOptimizationSolver.relaxationLadder(2)).containsExactly(2, 3, 4);
        assertThat(DietOptimizationSolver.relaxationLadder(3)).containsExactly(3, 4);
        assertThat(DietOptimizationSolver.relaxationLadder(4)).containsExactly(4, 5);
    }

    private static ProductData productWithFiber(
            Long id, String name, int pkgSizeG, String priceUah,
            String kcal, String prot, String fat, String carbs, String fiber,
            boolean stale, ShelfLifeCategory shelfLife, String displayUnit, int unitWeightG
    ) {
        return new ProductData(
                id, name, pkgSizeG, new BigDecimal(priceUah),
                new BigDecimal(kcal), new BigDecimal(prot), new BigDecimal(fat), new BigDecimal(carbs), new BigDecimal(fiber),
                stale, shelfLife == ShelfLifeCategory.SHORT, shelfLife, displayUnit, unitWeightG
        );
    }

    private static ProductData productWithShelf(
            Long id, String name, int pkgSizeG, String priceUah,
            String kcal, String prot, String fat, String carbs,
            boolean stale, ShelfLifeCategory shelfLife, String displayUnit, int unitWeightG
    ) {
        return new ProductData(
                id, name, pkgSizeG, new BigDecimal(priceUah),
                new BigDecimal(kcal), new BigDecimal(prot), new BigDecimal(fat), new BigDecimal(carbs),
                stale, shelfLife == ShelfLifeCategory.SHORT, shelfLife, displayUnit, unitWeightG
        );
    }

    private static ProductData product(
            Long id, String name, int pkgSizeG, String priceUah,
            String kcal, String prot, String fat, String carbs, boolean stale, boolean perishable
    ) {
        return new ProductData(
                id, name, pkgSizeG, new BigDecimal(priceUah),
                new BigDecimal(kcal), new BigDecimal(prot), new BigDecimal(fat), new BigDecimal(carbs),
                stale, perishable
        );
    }

    private static RecipeData recipe(
            Long id, String name, MealType mealType, PrepType prepType,
            int cookTimeMin, int portionWeightG, List<IngredientData> ingredients
    ) {
        return new RecipeData(id, name, mealType, prepType, cookTimeMin, portionWeightG, ingredients);
    }

    private static IngredientData ing(Long productId, int amountG) {
        return new IngredientData(productId, amountG);
    }
}

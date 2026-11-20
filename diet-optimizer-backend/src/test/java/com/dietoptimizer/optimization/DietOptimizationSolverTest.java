package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.PrepType;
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
                product(1L, "Chicken fillet", 700, "139.00", "113", "23.6", "1.9", "0.4", false),
                product(2L, "Salmon fillet", 300, "249.00", "208", "20.0", "13.4", "0.0", true),
                product(3L, "Eggs (10 pcs)", 600, "64.90", "155", "12.6", "10.6", "1.1", false),
                product(4L, "Cottage cheese 5%", 350, "79.90", "121", "17.2", "5.0", "1.8", false),
                product(5L, "Greek yogurt 2%", 350, "69.90", "73", "8.0", "2.0", "5.5", false),
                product(6L, "Buckwheat", 1000, "42.90", "343", "13.3", "3.4", "71.5", false),
                product(7L, "Oats", 800, "39.90", "366", "12.3", "6.2", "61.8", false),
                product(8L, "Basmati rice", 1000, "74.90", "348", "7.5", "0.6", "78.0", false),
                product(9L, "Broccoli", 400, "64.90", "34", "2.8", "0.4", "6.6", false),
                product(10L, "Bananas", 1000, "69.90", "89", "1.1", "0.3", "22.8", false),
                product(11L, "Apples", 1000, "39.90", "52", "0.3", "0.2", "13.8", false),
                product(12L, "Peanut butter", 250, "119.00", "588", "25.0", "50.0", "20.0", false),
                product(13L, "Olive oil", 250, "169.00", "884", "0.0", "99.9", "0.0", false),
                product(14L, "Whole grain bread", 400, "38.90", "247", "9.5", "3.4", "43.0", false),
                product(15L, "Tomatoes", 500, "69.90", "18", "0.9", "0.2", "3.9", false),
                product(16L, "Almonds", 150, "99.90", "579", "21.2", "49.9", "21.6", true)
        );

        sampleRecipes = List.of(
                // BREAKFAST
                recipe(1L, "Oatmeal with banana", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 12, 300,
                        List.of(ing(7L, 80), ing(10L, 120), ing(12L, 15))),
                recipe(2L, "Omelette with toast & tomatoes", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 15, 300,
                        List.of(ing(3L, 180), ing(14L, 50), ing(15L, 70))),
                recipe(3L, "Greek yogurt with oats & apple", MealType.BREAKFAST, PrepType.READY_MADE, 5, 320,
                        List.of(ing(5L, 200), ing(7L, 50), ing(11L, 100))),
                recipe(4L, "Cottage cheese with banana & almonds", MealType.BREAKFAST, PrepType.SEMI_FINISHED, 5, 315,
                        List.of(ing(4L, 200), ing(10L, 100), ing(16L, 15))),

                // LUNCH
                recipe(5L, "Chicken fillet with buckwheat & tomatoes", MealType.LUNCH, PrepType.FROM_SCRATCH, 30, 420,
                        List.of(ing(1L, 180), ing(6L, 90), ing(15L, 100), ing(13L, 10))),
                recipe(6L, "Chicken fillet with rice & broccoli", MealType.LUNCH, PrepType.FROM_SCRATCH, 35, 410,
                        List.of(ing(1L, 180), ing(8L, 85), ing(9L, 120), ing(13L, 10))),
                recipe(7L, "Quick chicken & bread bowl", MealType.LUNCH, PrepType.SEMI_FINISHED, 15, 350,
                        List.of(ing(1L, 160), ing(14L, 80), ing(15L, 90))),
                recipe(8L, "Cottage cheese & buckwheat power bowl", MealType.LUNCH, PrepType.READY_MADE, 5, 340,
                        List.of(ing(4L, 180), ing(6L, 80), ing(15L, 80))),

                // DINNER
                recipe(9L, "Grilled chicken & broccoli", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 350,
                        List.of(ing(1L, 180), ing(9L, 140), ing(13L, 10))),
                recipe(10L, "Baked salmon with rice & broccoli", MealType.DINNER, PrepType.FROM_SCRATCH, 40, 400,
                        List.of(ing(2L, 150), ing(8L, 70), ing(9L, 120))),
                recipe(11L, "Eggs & buckwheat dinner", MealType.DINNER, PrepType.SEMI_FINISHED, 15, 310,
                        List.of(ing(3L, 180), ing(6L, 70), ing(15L, 60))),
                recipe(12L, "Ready cottage cheese & bread", MealType.DINNER, PrepType.READY_MADE, 5, 290,
                        List.of(ing(4L, 180), ing(14L, 60), ing(15L, 50))),

                // SNACK
                recipe(13L, "Apple with peanut butter", MealType.SNACK, PrepType.READY_MADE, 3, 180,
                        List.of(ing(11L, 160), ing(12L, 20))),
                recipe(14L, "Greek yogurt & banana", MealType.SNACK, PrepType.READY_MADE, 2, 250,
                        List.of(ing(5L, 150), ing(10L, 100))),
                recipe(15L, "Bread & eggs snack", MealType.SNACK, PrepType.SEMI_FINISHED, 8, 180,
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
                30,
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
        // Exclude Chicken (1), Salmon (2), and Almonds (16); only allow READY_MADE and SEMI_FINISHED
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
    @DisplayName("Correctly calculates packages, pantry deductions, and leftovers and lowers cost with pantry stock")
    void shouldCalculatePackagesPantryAndLeftoversCorrectly() {
        // Use a single recipe per meal type so demand is deterministic across both runs
        List<RecipeData> deterministicRecipes = List.of(
                recipe(1L, "Oatmeal", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(7L, 100), ing(10L, 100))),      // 700g oats, 700g bananas per week
                recipe(5L, "Chicken & buckwheat", MealType.LUNCH, PrepType.FROM_SCRATCH, 25, 300,
                        List.of(ing(1L, 200), ing(6L, 100))),       // 1400g chicken, 700g buckwheat per week
                recipe(9L, "Chicken & broccoli", MealType.DINNER, PrepType.FROM_SCRATCH, 20, 300,
                        List.of(ing(1L, 150), ing(9L, 100)))        // +1050g chicken (total 2450g), 700g broccoli
        );

        DietOptimizationInput withoutPantry = new DietOptimizationInput(
                1800, 100, 180, 30, 80, 150, 260,
                new BigDecimal("2000.00"),
                30,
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

        // Chicken: needed 2450g, package 700g -> ceil(2450/700) = 4 packages (2800g), leftover = 350g
        CartLine chickenNoPantry = cartNoPantry.get(1L);
        assertThat(chickenNoPantry.totalNeededG()).isEqualTo(2450);
        assertThat(chickenNoPantry.pantryUsedG()).isEqualTo(0);
        assertThat(chickenNoPantry.packagesToBuy()).isEqualTo(4);
        assertThat(chickenNoPantry.leftoverG()).isEqualTo(350);

        // Oats: needed 700g, package 800g -> 1 package, leftover = 100g
        CartLine oatsNoPantry = cartNoPantry.get(7L);
        assertThat(oatsNoPantry.totalNeededG()).isEqualTo(700);
        assertThat(oatsNoPantry.packagesToBuy()).isEqualTo(1);
        assertThat(oatsNoPantry.leftoverG()).isEqualTo(100);

        // Now add pantry stock: 1100g chicken, 800g oats, 700g buckwheat
        Map<Long, Integer> pantry = Map.of(
                1L, 1100,  // remaining chicken needed = 1350g -> 2 packages (1400g), leftover = 50g
                7L, 800,   // fully covered by pantry -> 0 packages, pantryUsed = 700g, leftover = 0g
                6L, 700    // fully covered by pantry -> 0 packages
        );

        DietOptimizationInput withPantry = new DietOptimizationInput(
                1800, 100, 180, 30, 80, 150, 260,
                new BigDecimal("2000.00"),
                30,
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
        assertThat(chickenWithPantry.leftoverG()).isEqualTo(50);

        CartLine oatsWithPantry = cartWithPantry.get(7L);
        assertThat(oatsWithPantry.pantryUsedG()).isEqualTo(700);
        assertThat(oatsWithPantry.packagesToBuy()).isEqualTo(0);
        assertThat(oatsWithPantry.leftoverG()).isEqualTo(0);
        assertThat(oatsWithPantry.totalCostUah()).isEqualByComparingTo("0.00");

        // Verify packaging conservation invariant on every cart line
        Map<Long, ProductData> productById = sampleProducts.stream()
                .collect(Collectors.toMap(ProductData::id, Function.identity()));
        for (CartLine line : resWithPantry.cartLines()) {
            int pkgSize = productById.get(line.productId()).packageSizeG();
            assertThat(line.packagesToBuy() * pkgSize + line.pantryUsedG())
                    .isEqualTo(line.totalNeededG() + line.leftoverG());
        }
    }

    @Test
    @DisplayName("Returns structured INFEASIBLE diagnostic report with minimum budget estimate when budget is too low")
    void shouldReturnInfeasibilityDiagnosticsWhenBudgetTooLow() {
        BigDecimal impossibleBudget = new BigDecimal("100.00");
        DietOptimizationInput input = new DietOptimizationInput(
                1800, 100, 160, 40, 80, 150, 260,
                impossibleBudget,
                15,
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
        assertThat(report.primaryReason()).containsIgnoringCase("budget");
        assertThat(report.userMaxBudgetUah()).isEqualByComparingTo(impossibleBudget);
        assertThat(report.estimatedMinBudgetUah()).isNotNull();
        assertThat(report.estimatedMinBudgetUah()).isGreaterThan(impossibleBudget);
        assertThat(report.secondaryFactors()).isNotEmpty();
        assertThat(report.suggestions()).isNotEmpty();
        assertThat(report.suggestions().getFirst()).containsIgnoringCase("Increase weekly budget");
    }

    @Test
    @DisplayName("Returns INFEASIBLE diagnostic when filters eliminate all recipes for a required meal type")
    void shouldReturnInfeasibilityWhenMealTypeHasNoEligibleRecipes() {
        // Restrict to FROM_SCRATCH with 4 meals/day (requires SNACK, but no FROM_SCRATCH snack in sampleRecipes)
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
        assertThat(result.infeasibilityReport().primaryReason()).contains("SNACK");
        assertThat(result.infeasibilityReport().suggestions()).isNotEmpty();
    }

    @Test
    @DisplayName("Emits COOK_TIME_EXCEEDED and STALE_PRICE warnings when slow or stale-priced dishes are chosen")
    void shouldEmitCookTimeAndStalePriceWarnings() {
        List<RecipeData> forcedSlowAndStaleRecipes = List.of(
                recipe(1L, "Oatmeal", MealType.BREAKFAST, PrepType.FROM_SCRATCH, 10, 200,
                        List.of(ing(7L, 80), ing(10L, 100))),
                recipe(5L, "Chicken & buckwheat", MealType.LUNCH, PrepType.FROM_SCRATCH, 30, 300,
                        List.of(ing(1L, 180), ing(6L, 80))),
                recipe(10L, "Baked salmon (stale price, 40m)", MealType.DINNER, PrepType.FROM_SCRATCH, 40, 350,
                        List.of(ing(2L, 150), ing(8L, 70), ing(9L, 100)))
        );

        DietOptimizationInput input = new DietOptimizationInput(
                1800, 90, 170, 30, 90, 140, 260,
                new BigDecimal("3500.00"),
                20, // strict cook time limit so 30m and 40m dishes trigger warnings
                3,
                EnumSet.of(PrepType.FROM_SCRATCH),
                Set.of(),
                3, 3, 3, 3,
                sampleProducts,
                forcedSlowAndStaleRecipes,
                Map.of()
        );

        DietOptimizationResult result = solver.solve(input);

        assertThat(result.status()).isEqualTo(PlanStatus.FEASIBLE);
        assertThat(result.warnings())
                .extracting(w -> w.code())
                .contains("COOK_TIME_EXCEEDED", "STALE_PRICE");
    }

    private static ProductData product(
            Long id, String name, int pkgSizeG, String priceUah,
            String kcal, String prot, String fat, String carbs, boolean stale
    ) {
        return new ProductData(
                id, name, pkgSizeG, new BigDecimal(priceUah),
                new BigDecimal(kcal), new BigDecimal(prot), new BigDecimal(fat), new BigDecimal(carbs),
                stale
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

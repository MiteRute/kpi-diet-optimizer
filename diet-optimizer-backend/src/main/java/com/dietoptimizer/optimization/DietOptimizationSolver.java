package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import com.google.ortools.Loader;
import com.google.ortools.sat.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class DietOptimizationSolver {

    private static final int DAYS = 7;
    private static final int MAX_PACKAGES_PER_PRODUCT = 50;
    private static final double PRIMARY_TIME_LIMIT_SEC = 15.0;
    private static final double DIAGNOSTIC_TIME_LIMIT_SEC = 5.0;
    private static final double DAILY_CALORIE_MIN_RATIO = 0.92;
    private static final double DAILY_CALORIE_MAX_RATIO = 1.08;
    private static final double WEEKLY_CALORIE_MIN_RATIO = 0.97;
    private static final double WEEKLY_CALORIE_MAX_RATIO = 1.03;
    private static final long NORM_SCALE = 1_000_000L;

    /**
     * Чисельник базової ваги часу готування. Раніше було 120_000 — при цьому навіть ×4 (пріоритет 5)
     * хвилина готування коштувала в цілі ~1.2 ₴ (за типових 3 прийомів, 60 хв/день, бюджету 1000 ₴),
     * тобто страва на 20 хв швидша «виграла» б лише ~25 ₴ і майже ніколи не перемагала.
     * Подвоєння до 240_000 дає: пріоритет 3 → ~0.6 ₴/хв (різниця з попередньою поведінкою — кілька гривень
     * на страву, тобто в межах похибки інших штрафів), пріоритет 5 → ~2.5 ₴/хв, тобто 20 хв економії
     * варті ~50 ₴ на одну страву, і решатель помітно обирає швидші рецепти. Точність калорій (~3200 одиниць
     * на 1 ккал) усе одно лишається вагомішою за ~760 одиниць за хвилину навіть при пріоритеті 5.
     * Перевірено на тестовому наборі (3 крупи різної ціни, рецепти 30/15/5 хв): пріоритети 1–3 дають той самий
     * план, що й стара вага (355 хв/тиждень, 500 ₴), а пріоритети 4–5 — швидші страви (305 хв, +80 ₴).
     */
    private static final long TIME_WEIGHT_NUMERATOR = 240_000L;

    private static final AtomicBoolean NATIVE_LOADED = new AtomicBoolean(false);

    /** Кількість потоків CP-SAT для основного розв'язку (у тестах — 1 для відтворюваності). */
    private final int numSearchWorkers;
    /** Фіксоване зерно генератора CP-SAT (null — стандартне). */
    private final Integer randomSeed;

    public DietOptimizationSolver() {
        this(4, null);
    }

    /** Конструктор для тестів: дозволяє зробити пошук детермінованим (1 потік, фіксоване зерно). */
    DietOptimizationSolver(int numSearchWorkers, Integer randomSeed) {
        this.numSearchWorkers = numSearchWorkers;
        this.randomSeed = randomSeed;
    }

    private void configure(CpSolver solver, double timeLimitSec) {
        solver.getParameters().setMaxTimeInSeconds(timeLimitSec);
        solver.getParameters().setNumSearchWorkers(numSearchWorkers);
        if (randomSeed != null) {
            solver.getParameters().setRandomSeed(randomSeed);
        }
    }

    private static void ensureNativeLoaded() {
        if (NATIVE_LOADED.compareAndSet(false, true)) {
            Loader.loadNativeLibraries();
        }
    }

    public static List<MealType> getSlotMapping(int mealsPerDay) {
        return switch (mealsPerDay) {
            case 3 -> List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER);
            case 4 -> List.of(MealType.BREAKFAST, MealType.LUNCH, MealType.SNACK, MealType.DINNER);
            case 5 -> List.of(MealType.BREAKFAST, MealType.SNACK, MealType.LUNCH, MealType.SNACK, MealType.DINNER);
            default -> throw new IllegalArgumentException("Кількість прийомів їжі має бути від 3 до 5, отримано: " + mealsPerDay);
        };
    }

    public DietOptimizationResult solve(DietOptimizationInput input) {
        ensureNativeLoaded();

        List<MealType> slotTypes = getSlotMapping(input.mealsPerDay());
        Map<Long, ProductData> productById = input.products().stream()
                .collect(Collectors.toMap(ProductData::id, Function.identity()));

        Set<Long> excludedIds = input.excludedProductIds() == null ? Set.of() : input.excludedProductIds();
        Set<PrepType> allowedPrepTypes = input.allowedPrepTypes() == null ? Set.of() : input.allowedPrepTypes();

        // Hard pre-filtering: exclude recipes with excluded products or disallowed prep types
        List<RecipeData> eligibleRecipes = input.recipes().stream()
                .filter(r -> allowedPrepTypes.contains(r.prepType()))
                .filter(r -> r.ingredients().stream().noneMatch(ing -> excludedIds.contains(ing.productId())))
                .filter(r -> r.ingredients().stream().allMatch(ing -> productById.containsKey(ing.productId())))
                .toList();

        Map<MealType, List<RecipeData>> recipesByMealType = new EnumMap<>(MealType.class);
        for (MealType mt : MealType.values()) {
            recipesByMealType.put(mt, new ArrayList<>());
        }
        for (RecipeData r : eligibleRecipes) {
            recipesByMealType.get(r.mealType()).add(r);
        }

        // Verify every required meal slot type has at least 1 eligible recipe
        Set<MealType> requiredMealTypes = EnumSet.copyOf(slotTypes);
        List<MealType> missingMealTypes = requiredMealTypes.stream()
                .filter(mt -> recipesByMealType.get(mt).isEmpty())
                .toList();

        if (!missingMealTypes.isEmpty()) {
            return DietOptimizationResult.infeasible(buildFilterInfeasibilityReport(input, missingMealTypes));
        }

        // Precompute integer macros per recipe
        Map<Long, RecipeNutrition> nutritionByRecipeId = new HashMap<>();
        for (RecipeData r : eligibleRecipes) {
            nutritionByRecipeId.put(r.id(), computeRecipeNutrition(r, productById));
        }

        // Identify products referenced by eligible recipes
        List<ProductData> activeProducts = eligibleRecipes.stream()
                .flatMap(r -> r.ingredients().stream())
                .map(IngredientData::productId)
                .distinct()
                .map(productById::get)
                .sorted(Comparator.comparing(ProductData::id))
                .toList();

        // Build & solve primary CP-SAT model:
        // - Hard weekly budget
        // - Hard daily calorie corridor [0.92..1.08] * targetCalories & 7-day avg [0.97..1.03] * targetCalories
        // - Hard daily total cook-time limit: sum(cook_time_min per day) <= maxCookTimeMin
        SolveContext primary = buildModel(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId,
                true, true, true
        );

        CpSolver solver = new CpSolver();
        configure(solver, PRIMARY_TIME_LIMIT_SEC);

        CpSolverStatus status = solver.solve(primary.model);
        log.info("Primary CP-SAT solve (daily ±8% kcal, weekly avg ±3% kcal, daily cookTime <= {} min) finished with status={} in {}s",
                input.maxCookTimeMin(), status, solver.wallTime());

        if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) {
            return extractFeasibleResult(input, slotTypes, primary, solver, nutritionByRecipeId);
        }

        // Honest INFEASIBLE diagnosis (never silently under-eat by 300-600 kcal)
        InfeasibilityReportDto report = diagnoseInfeasibility(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId
        );
        return DietOptimizationResult.infeasible(report);
    }

    private SolveContext buildModel(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            boolean enforceBudgetAndFullObjective,
            boolean enforceCalorieCorridor,
            boolean enforceDailyCookTimeLimit
    ) {
        CpModel model = new CpModel();
        int numSlots = slotTypes.size();
        Map<Long, Integer> pantryMap = input.pantryGramsByProductId() == null ? Map.of() : input.pantryGramsByProductId();

        // Decision variables x[d][s][k] in {0, 1}
        BoolVar[][][] x = new BoolVar[DAYS][numSlots][];
        RecipeData[][] slotCandidates = new RecipeData[numSlots][];
        for (int s = 0; s < numSlots; s++) {
            List<RecipeData> candidates = recipesByMealType.get(slotTypes.get(s));
            slotCandidates[s] = candidates.toArray(new RecipeData[0]);
            for (int d = 0; d < DAYS; d++) {
                x[d][s] = new BoolVar[candidates.size()];
                for (int k = 0; k < candidates.size(); k++) {
                    x[d][s][k] = model.newBoolVar("x_d" + d + "_s" + s + "_r" + candidates.get(k).id());
                }
                // Hard constraint 1: exactly one recipe per (day, slot)
                model.addExactlyOne(x[d][s]);
            }
        }

        // Hard constraint 1b: no duplicate recipe within the same day across slots of the same meal type
        // (e.g. 2 different snacks on 5 meals/day). Safely relaxed for a MealType if user exclusions left
        // fewer unique eligible recipes than daily slots of that type, avoiding false INFEASIBLE.
        Map<MealType, List<Integer>> slotIndicesByMealType = new EnumMap<>(MealType.class);
        for (int s = 0; s < numSlots; s++) {
            slotIndicesByMealType.computeIfAbsent(slotTypes.get(s), k -> new ArrayList<>()).add(s);
        }
        for (Map.Entry<MealType, List<Integer>> entry : slotIndicesByMealType.entrySet()) {
            List<Integer> matchingSlots = entry.getValue();
            if (matchingSlots.size() <= 1) {
                continue;
            }
            List<RecipeData> candidates = recipesByMealType.get(entry.getKey());
            if (candidates.size() < matchingSlots.size()) {
                continue;
            }
            for (int d = 0; d < DAYS; d++) {
                for (int k = 0; k < candidates.size(); k++) {
                    LinearExprBuilder sameDaySum = LinearExpr.newBuilder();
                    for (int s : matchingSlots) {
                        sameDaySum.add(x[d][s][k]);
                    }
                    model.addLessOrEqual(sameDaySum.build(), 1);
                }
            }
        }

        // Precompute ingredient usage expressions & upper bounds per product
        int numProducts = activeProducts.size();
        Map<Long, Integer> productIndexById = new HashMap<>();
        for (int i = 0; i < numProducts; i++) {
            productIndexById.put(activeProducts.get(i).id(), i);
        }

        LinearExprBuilder[] neededBuilders = new LinearExprBuilder[numProducts];
        long[] maxPossibleNeed = new long[numProducts];
        for (int i = 0; i < numProducts; i++) {
            neededBuilders[i] = LinearExpr.newBuilder();
        }

        for (int d = 0; d < DAYS; d++) {
            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                long[] maxSlotNeed = new long[numProducts];
                for (int k = 0; k < candidates.length; k++) {
                    for (IngredientData ing : candidates[k].ingredients()) {
                        Integer prodIdx = productIndexById.get(ing.productId());
                        if (prodIdx != null) {
                            neededBuilders[prodIdx].addTerm(x[d][s][k], ing.amountG());
                            if (ing.amountG() > maxSlotNeed[prodIdx]) {
                                maxSlotNeed[prodIdx] = ing.amountG();
                            }
                        }
                    }
                }
                for (int i = 0; i < numProducts; i++) {
                    maxPossibleNeed[i] += maxSlotNeed[i];
                }
            }
        }

        // Decision variables p[i] for packages to buy (at least [0..50], expanded safely for small loose steps)
        IntVar[] p = new IntVar[numProducts];
        long[] maxPkgsPerProduct = new long[numProducts];
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            long minNeededUpper = (maxPossibleNeed[i] + prod.packageSizeG() - 1) / prod.packageSizeG();
            long maxPkgs = Math.max(MAX_PACKAGES_PER_PRODUCT, minNeededUpper);
            maxPkgsPerProduct[i] = maxPkgs;
            p[i] = model.newIntVar(0, maxPkgs, "p_" + prod.id());
        }

        LinearExpr[] neededExprs = new LinearExpr[numProducts];
        IntVar[] deficitVars = new IntVar[numProducts];

        // Hard constraint 2: Packaging & Pantry
        // deficit[i] = max(0, needed[i] - pantry[i]); p[i] * package_size_g[i] >= deficit[i]
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            long pantryG = Math.max(0, pantryMap.getOrDefault(prod.id(), 0));
            neededExprs[i] = neededBuilders[i].build();

            if (!enforceBudgetAndFullObjective) {
                LinearExpr supply = LinearExpr.newBuilder()
                        .addTerm(p[i], prod.packageSizeG())
                        .add(pantryG)
                        .build();
                model.addGreaterOrEqual(supply, neededExprs[i]);
            } else {
                long upperDeficit = Math.max(0L, maxPossibleNeed[i] - pantryG);
                if (pantryG == 0L) {
                    LinearExpr supply = LinearExpr.newBuilder()
                            .addTerm(p[i], prod.packageSizeG())
                            .build();
                    model.addGreaterOrEqual(supply, neededExprs[i]);
                } else {
                    deficitVars[i] = model.newIntVar(0, upperDeficit, "def_" + prod.id());
                    LinearExpr neededMinusPantry = LinearExpr.newBuilder()
                            .add(neededExprs[i])
                            .add(-pantryG)
                            .build();
                    model.addMaxEquality(
                            deficitVars[i],
                            new LinearArgument[]{LinearExpr.constant(0), neededMinusPantry}
                    );
                    model.addGreaterOrEqual(
                            LinearExpr.newBuilder().addTerm(p[i], prod.packageSizeG()).build(),
                            deficitVars[i]
                    );
                }
            }
        }

        // Precompute daily & weekly calorie expressions and daily total cook-time expressions
        LinearExpr[] dayCalExprs = new LinearExpr[DAYS];
        LinearExpr[] dayCookTimeExprs = new LinearExpr[DAYS];
        LinearExprBuilder weeklyCalBuilder = LinearExpr.newBuilder();
        long minDailyCal = (long) Math.floor(input.targetCalories() * DAILY_CALORIE_MIN_RATIO);
        long maxDailyCal = (long) Math.ceil(input.targetCalories() * DAILY_CALORIE_MAX_RATIO);
        long minWeeklyCal = (long) Math.floor(DAYS * input.targetCalories() * WEEKLY_CALORIE_MIN_RATIO);
        long maxWeeklyCal = (long) Math.ceil(DAYS * input.targetCalories() * WEEKLY_CALORIE_MAX_RATIO);

        for (int d = 0; d < DAYS; d++) {
            LinearExprBuilder dayCal = LinearExpr.newBuilder();
            LinearExprBuilder dayCookTime = LinearExpr.newBuilder();
            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    RecipeNutrition nut = nutritionByRecipeId.get(candidates[k].id());
                    dayCal.addTerm(x[d][s][k], nut.caloriesInt());
                    dayCookTime.addTerm(x[d][s][k], candidates[k].cookTimeMin());
                }
            }
            dayCalExprs[d] = dayCal.build();
            dayCookTimeExprs[d] = dayCookTime.build();
            weeklyCalBuilder.add(dayCalExprs[d]);

            if (enforceCalorieCorridor) {
                model.addGreaterOrEqual(dayCalExprs[d], minDailyCal);
                model.addLessOrEqual(dayCalExprs[d], maxDailyCal);
            }
            if (enforceDailyCookTimeLimit) {
                // Hard daily cook-time ceiling: sum(cook_time_min for day d) <= maxCookTimeMin
                // (also guarantees every single dish on day d has cook_time_min <= maxCookTimeMin)
                model.addLessOrEqual(dayCookTimeExprs[d], input.maxCookTimeMin());
            }
        }
        LinearExpr weeklyCalExpr = weeklyCalBuilder.build();
        if (enforceCalorieCorridor) {
            model.addGreaterOrEqual(weeklyCalExpr, minWeeklyCal);
            model.addLessOrEqual(weeklyCalExpr, maxWeeklyCal);
        }

        // Total cart cost expression in kopiyky
        LinearExprBuilder totalCostBuilder = LinearExpr.newBuilder();
        for (int i = 0; i < numProducts; i++) {
            totalCostBuilder.addTerm(p[i], activeProducts.get(i).priceKop());
        }
        LinearExpr totalCostKopExpr = totalCostBuilder.build();

        if (!enforceBudgetAndFullObjective) {
            // Diagnostic mode: NO budget constraint, minimize ONLY total cart cost
            model.minimize(totalCostKopExpr);
            return new SolveContext(model, x, slotCandidates, p, activeProducts);
        }

        // Hard constraint 3: Weekly Budget
        long maxWeeklyBudgetKop = input.maxWeeklyBudgetUah()
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        model.addLessOrEqual(totalCostKopExpr, maxWeeklyBudgetKop);

        // Build multi-objective weighted sum. Base weights are balanced for the neutral profile
        // (all user priorities = 3); each soft criterion is then scaled by the user's priority 1..5
        // via PriorityWeights (x0.25 .. x4): cost, calorie/macro accuracy, cook time, variety.
        // Hard constraints and shelf-life leftover penalties are NOT affected by priorities.
        // Base order: 1) Calorie & macro accuracy -> 2) Perishable leftovers -> 3) Cost & variety/time
        LinearExprBuilder objective = LinearExpr.newBuilder();

        // 1) Cost penalty (secondary to calorie precision and fresh leftovers, since weekly budget is a hard cap):
        // Saving 20-50 UAH must never pull daily calories down toward the lower corridor bound.
        long budgetRef = Math.max(10_000L, maxWeeklyBudgetKop);
        long costWeightPerKop = PriorityWeights.scale(Math.max(1L, 350_000L / budgetRef), input.priorityCost());
        objective.addWeightedSum(new LinearArgument[]{totalCostKopExpr}, new long[]{costWeightPerKop});

        // 2) Three-tier shelf-life leftover & distinct-SKU consolidation penalties (fixed weights, independent
        // of user priorities: protection against throwing food away):
        // Packaged SHORT products also get a strict soft cap at 40% of one package (with massive violation penalty)
        // so the solver never buys a 600g chilled meat pack just to use 170g and waste 430g when alternatives exist.
        long shortMicroPenaltyPerGram = 20L;
        long shortBasePenaltyPerGram = 550L;
        long shortExcessPenaltyPerGram = 750L;
        long shortOver40FixedPenalty = 2_500_000L;
        long shortOver40PerGramPenalty = 4_000L;
        long shortSkuPenalty = 95_000L;
        long mediumPerGramPenalty = 60L;
        long longPerGramPenalty = 5L;

        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            ShelfLifeCategory shelfLife = effectiveShelfLife(prod);
            LinearExprBuilder leftoverBuilder = LinearExpr.newBuilder()
                    .addTerm(p[i], prod.packageSizeG());
            if (deficitVars[i] != null) {
                leftoverBuilder.addTerm(deficitVars[i], -1);
            } else {
                leftoverBuilder.addTerm(neededExprs[i], -1);
            }
            LinearExpr leftoverExpr = leftoverBuilder.build();

            if (shelfLife == ShelfLifeCategory.SHORT) {
                long maxLeftover = maxPkgsPerProduct[i] * (long) prod.packageSizeG();
                boolean isPieceUnit = "шт".equals(prod.displayUnit());
                int microBase = isPieceUnit
                        ? 0
                        : Math.min(50, (int) Math.floor(0.15 * prod.packageSizeG()));
                int highThreshold = Math.max(microBase, (int) Math.round(0.30 * prod.packageSizeG()));

                IntVar leftoverVar = model.newIntVar(0, maxLeftover, "left_" + prod.id());
                model.addEquality(leftoverVar, leftoverExpr);

                IntVar excessAboveMicro = model.newIntVar(0, maxLeftover, "exMicro_" + prod.id());
                if (isPieceUnit) {
                    model.addEquality(excessAboveMicro, leftoverVar);
                } else {
                    // Absorbable micro-leftover threshold is min(50g, 15% of totalPurchasedGrams):
                    // excessAboveMicro >= max(0, leftover - 50, leftover - 0.15 * packageSizeG * p[i])
                    model.addGreaterOrEqual(
                            excessAboveMicro,
                            LinearExpr.newBuilder().add(leftoverVar).add(-50).build()
                    );
                    model.addGreaterOrEqual(
                            LinearExpr.term(excessAboveMicro, 100),
                            LinearExpr.newBuilder()
                                    .addTerm(leftoverVar, 100)
                                    .addTerm(p[i], -15L * prod.packageSizeG())
                                    .build()
                    );
                }

                IntVar excessAbove30Pct = model.newIntVar(0, maxLeftover, "exHigh_" + prod.id());
                model.addGreaterOrEqual(
                        excessAbove30Pct,
                        LinearExpr.newBuilder().add(leftoverVar).add(-highThreshold).build()
                );

                objective.addTerm(leftoverVar, shortMicroPenaltyPerGram);
                objective.addTerm(excessAboveMicro, shortBasePenaltyPerGram);
                objective.addTerm(excessAbove30Pct, shortExcessPenaltyPerGram);

                BoolVar usedPerishable = model.newBoolVar("usedPerish_" + prod.id());
                model.addLessOrEqual(p[i], LinearExpr.term(usedPerishable, maxPkgsPerProduct[i]));
                model.addGreaterOrEqual(p[i], 1).onlyEnforceIf(usedPerishable);
                model.addEquality(p[i], 0).onlyEnforceIf(usedPerishable.not());
                objective.addTerm(usedPerishable, shortSkuPenalty);

                if (!prod.isWeighted()) {
                    int cap40Threshold = (int) Math.round(0.40 * prod.packageSizeG());
                    IntVar excessAbove40Pct = model.newIntVar(0, maxLeftover, "ex40_" + prod.id());
                    model.addGreaterOrEqual(
                            excessAbove40Pct,
                            LinearExpr.newBuilder().add(leftoverVar).add(-cap40Threshold).build()
                    ).onlyEnforceIf(usedPerishable);

                    BoolVar violated40Pct = model.newBoolVar("viol40_" + prod.id());
                    model.addLessOrEqual(excessAbove40Pct, LinearExpr.term(violated40Pct, maxLeftover));

                    objective.addTerm(violated40Pct, shortOver40FixedPenalty);
                    objective.addTerm(excessAbove40Pct, shortOver40PerGramPenalty);
                }
            } else if (shelfLife == ShelfLifeCategory.MEDIUM) {
                objective.addTerm(leftoverExpr, mediumPerGramPenalty);
            } else {
                objective.addTerm(leftoverExpr, longPerGramPenalty);
            }
        }

        // 3) Calories & Macros daily penalties (top priority at neutral settings, scaled by priorityMacros
        // both in daily and weekly calorie deviation terms):
        // Strong penalty on |dayCal - targetCalories| and |weeklyCal - 7*targetCalories| so the solver
        // targets exact targetCalories instead of clinging to the lower bound for minor cost savings,
        // while still strictly respecting P/F/C corridor bounds whenever feasible.
        int pMacros = input.priorityMacros();
        long calWeight = PriorityWeights.scale(Math.max(1L, 45_000_000L / (DAYS * Math.max(200L, input.targetCalories()))), pMacros);
        long protWeight = PriorityWeights.scale(Math.max(1L, 48_000_000L / (DAYS * Math.max(30L, input.maxProtein()))), pMacros);
        long fatWeight = PriorityWeights.scale(Math.max(1L, 48_000_000L / (DAYS * Math.max(20L, input.maxFat()))), pMacros);
        long carbsWeight = PriorityWeights.scale(Math.max(1L, 38_000_000L / (DAYS * Math.max(50L, input.maxCarbs()))), pMacros);

        IntVar weeklyCalDev = model.newIntVar(0, 140_000, "weeklyCalDev");
        long targetWeeklyCal = (long) DAYS * input.targetCalories();
        model.addGreaterOrEqual(weeklyCalDev, LinearExpr.newBuilder().add(weeklyCalExpr).add(-targetWeeklyCal).build());
        model.addGreaterOrEqual(weeklyCalDev, LinearExpr.newBuilder().add(targetWeeklyCal).addTerm(weeklyCalExpr, -1).build());
        objective.addTerm(weeklyCalDev, calWeight);

        for (int d = 0; d < DAYS; d++) {
            LinearExprBuilder dayProt = LinearExpr.newBuilder();
            LinearExprBuilder dayFat = LinearExpr.newBuilder();
            LinearExprBuilder dayCarbs = LinearExpr.newBuilder();

            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    RecipeNutrition nut = nutritionByRecipeId.get(candidates[k].id());
                    dayProt.addTerm(x[d][s][k], nut.proteinInt());
                    dayFat.addTerm(x[d][s][k], nut.fatInt());
                    dayCarbs.addTerm(x[d][s][k], nut.carbsInt());
                }
            }

            LinearExpr dayCalExpr = dayCalExprs[d];
            LinearExpr dayProtExpr = dayProt.build();
            LinearExpr dayFatExpr = dayFat.build();
            LinearExpr dayCarbsExpr = dayCarbs.build();

            IntVar calDev = model.newIntVar(0, 20_000, "calDev_d" + d);
            model.addGreaterOrEqual(calDev, LinearExpr.newBuilder().add(dayCalExpr).add(-input.targetCalories()).build());
            model.addGreaterOrEqual(calDev, LinearExpr.newBuilder().add(input.targetCalories()).addTerm(dayCalExpr, -1).build());
            objective.addTerm(calDev, calWeight);

            IntVar protUnder = model.newIntVar(0, 2_000, "protUnder_d" + d);
            IntVar protOver = model.newIntVar(0, 2_000, "protOver_d" + d);
            model.addGreaterOrEqual(protUnder, LinearExpr.newBuilder().add(input.minProtein()).addTerm(dayProtExpr, -1).build());
            model.addGreaterOrEqual(protOver, LinearExpr.newBuilder().add(dayProtExpr).add(-input.maxProtein()).build());
            objective.addTerm(protUnder, protWeight);
            objective.addTerm(protOver, protWeight);

            IntVar fatUnder = model.newIntVar(0, 2_000, "fatUnder_d" + d);
            IntVar fatOver = model.newIntVar(0, 2_000, "fatOver_d" + d);
            model.addGreaterOrEqual(fatUnder, LinearExpr.newBuilder().add(input.minFat()).addTerm(dayFatExpr, -1).build());
            model.addGreaterOrEqual(fatOver, LinearExpr.newBuilder().add(dayFatExpr).add(-input.maxFat()).build());
            objective.addTerm(fatUnder, fatWeight);
            objective.addTerm(fatOver, fatWeight);

            IntVar carbsUnder = model.newIntVar(0, 2_000, "carbsUnder_d" + d);
            IntVar carbsOver = model.newIntVar(0, 2_000, "carbsOver_d" + d);
            model.addGreaterOrEqual(carbsUnder, LinearExpr.newBuilder().add(input.minCarbs()).addTerm(dayCarbsExpr, -1).build());
            model.addGreaterOrEqual(carbsOver, LinearExpr.newBuilder().add(dayCarbsExpr).add(-input.maxCarbs()).build());
            objective.addTerm(carbsUnder, carbsWeight);
            objective.addTerm(carbsOver, carbsWeight);
        }

        // 4) Daily cook-time preference scaled by priorityTime (daily ceiling is already a hard constraint).
        // Base numerator is explained at TIME_WEIGHT_NUMERATOR.
        long maxTimeRef = Math.max(15L, input.maxCookTimeMin());
        long gentleTimeWeight = PriorityWeights.scale(
                Math.max(1L, TIME_WEIGHT_NUMERATOR / (DAYS * numSlots * maxTimeRef)), input.priorityTime());
        for (int d = 0; d < DAYS; d++) {
            objective.addWeightedSum(new LinearArgument[]{dayCookTimeExprs[d]}, new long[]{gentleTimeWeight});
        }

        // 5) Variety penalties scaled by priorityVariety (at neutral settings subordinate to calorie accuracy
        // & perishable leftovers):
        // (a) penalize repeating the same recipe more than twice per week
        // (b) soft penalty for scheduling the same recipe on 2 consecutive days
        long repeatPenalty = PriorityWeights.scale(30_000L, input.priorityVariety());
        long consecutiveDayPenalty = PriorityWeights.scale(15_000L, input.priorityVariety());

        Map<Long, List<BoolVar>> varsByRecipeId = new LinkedHashMap<>();
        Map<Long, List<List<BoolVar>>> varsByRecipeAndDay = new LinkedHashMap<>();
        for (RecipeData r : eligibleRecipes) {
            varsByRecipeId.put(r.id(), new ArrayList<>());
            List<List<BoolVar>> perDay = new ArrayList<>(DAYS);
            for (int d = 0; d < DAYS; d++) {
                perDay.add(new ArrayList<>());
            }
            varsByRecipeAndDay.put(r.id(), perDay);
        }
        for (int d = 0; d < DAYS; d++) {
            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    Long rId = candidates[k].id();
                    varsByRecipeId.get(rId).add(x[d][s][k]);
                    varsByRecipeAndDay.get(rId).get(d).add(x[d][s][k]);
                }
            }
        }
        for (Map.Entry<Long, List<BoolVar>> entry : varsByRecipeId.entrySet()) {
            List<BoolVar> usageVars = entry.getValue();
            if (usageVars.size() > 2) {
                IntVar repeatExcess = model.newIntVar(0, usageVars.size(), "repExcess_r" + entry.getKey());
                LinearExprBuilder usageSum = LinearExpr.newBuilder();
                for (BoolVar bv : usageVars) {
                    usageSum.add(bv);
                }
                usageSum.add(-2);
                model.addGreaterOrEqual(repeatExcess, usageSum.build());
                objective.addTerm(repeatExcess, repeatPenalty);
            }

            List<List<BoolVar>> perDay = varsByRecipeAndDay.get(entry.getKey());
            for (int d = 0; d < DAYS - 1; d++) {
                List<BoolVar> todayVars = perDay.get(d);
                List<BoolVar> nextDayVars = perDay.get(d + 1);
                if (!todayVars.isEmpty() && !nextDayVars.isEmpty()) {
                    BoolVar consecutive = model.newBoolVar("consec_d" + d + "_r" + entry.getKey());
                    for (BoolVar u : todayVars) {
                        for (BoolVar v : nextDayVars) {
                            model.addGreaterOrEqual(
                                    consecutive,
                                    LinearExpr.newBuilder().add(u).add(v).add(-1).build()
                            );
                        }
                    }
                    objective.addTerm(consecutive, consecutiveDayPenalty);
                }
            }
        }

        model.minimize(objective.build());
        return new SolveContext(model, x, slotCandidates, p, activeProducts);
    }

    private DietOptimizationResult extractFeasibleResult(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            SolveContext ctx,
            CpSolver solver,
            Map<Long, RecipeNutrition> nutritionByRecipeId
    ) {
        record ChosenSlot(int dayOfWeek, MealType mealType, int slotIndex, RecipeData recipe) {}
        List<ChosenSlot> chosenSlots = new ArrayList<>();
        List<PlanWarningDto> warnings = new ArrayList<>();
        Map<Long, Integer> neededByProductId = new LinkedHashMap<>();

        BigDecimal totalCal = BigDecimal.ZERO;
        BigDecimal totalProt = BigDecimal.ZERO;
        BigDecimal totalFat = BigDecimal.ZERO;
        BigDecimal totalCarbs = BigDecimal.ZERO;
        BigDecimal totalFiber = BigDecimal.ZERO;
        int totalCookTime = 0;

        for (int d = 0; d < DAYS; d++) {
            int dayCookTime = 0;
            for (int s = 0; s < slotTypes.size(); s++) {
                RecipeData[] candidates = ctx.slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    if (solver.value(ctx.x[d][s][k]) == 1L) {
                        RecipeData chosen = candidates[k];
                        chosenSlots.add(new ChosenSlot(d + 1, slotTypes.get(s), s, chosen));
                        dayCookTime += chosen.cookTimeMin();
                        totalCookTime += chosen.cookTimeMin();

                        RecipeNutrition nut = nutritionByRecipeId.get(chosen.id());
                        totalCal = totalCal.add(nut.caloriesExact());
                        totalProt = totalProt.add(nut.proteinExact());
                        totalFat = totalFat.add(nut.fatExact());
                        totalCarbs = totalCarbs.add(nut.carbsExact());
                        totalFiber = totalFiber.add(nut.fiberExact());

                        for (IngredientData ing : chosen.ingredients()) {
                            neededByProductId.merge(ing.productId(), ing.amountG(), Integer::sum);
                        }
                        break;
                    }
                }
            }
            if (dayCookTime > input.maxCookTimeMin()) {
                warnings.add(new PlanWarningDto(
                        "COOK_TIME_EXCEEDED",
                        String.format("День %d: сумарний час готування %d хв перевищує денний ліміт (%d хв/день).",
                                d + 1, dayCookTime, input.maxCookTimeMin()),
                        d + 1,
                        null,
                        null
                ));
            }
        }

        Map<Long, Integer> pantryMap = input.pantryGramsByProductId() == null ? Map.of() : input.pantryGramsByProductId();
        Map<Integer, Map<Long, Integer>> adjustmentsBySlotIdx = new HashMap<>();
        List<CartLine> cartLines = new ArrayList<>();
        List<String> staleProductNames = new ArrayList<>();
        BigDecimal totalCartCost = BigDecimal.ZERO;
        BigDecimal hundred = BigDecimal.valueOf(100);

        for (int i = 0; i < ctx.activeProducts.size(); i++) {
            ProductData prod = ctx.activeProducts.get(i);
            int totalNeeded = neededByProductId.getOrDefault(prod.id(), 0);
            if (totalNeeded <= 0) {
                continue;
            }
            int pantryAvailable = Math.max(0, pantryMap.getOrDefault(prod.id(), 0));
            int pantryUsed = Math.min(totalNeeded, pantryAvailable);
            int deficit = totalNeeded - pantryUsed;

            int minRequiredPackages = deficit == 0 ? 0 : (deficit + prod.packageSizeG() - 1) / prod.packageSizeG();
            int solverPackages = (int) solver.value(ctx.p[i]);
            int packagesToBuy = Math.max(minRequiredPackages, prod.priceKop() == 0 ? minRequiredPackages : solverPackages);

            int totalPurchasedGrams = packagesToBuy * prod.packageSizeG();
            int totalProvided = totalPurchasedGrams + pantryUsed;
            int leftover = totalProvided - totalNeeded;
            ShelfLifeCategory shelfLife = effectiveShelfLife(prod);

            // Post-processing: auto-absorb micro-leftovers (0 < leftover <= 50g AND <= 15% of totalPurchasedGrams)
            // for SHORT shelf-life products not measured in discrete pieces ('шт').
            if (shelfLife == ShelfLifeCategory.SHORT
                    && !"шт".equals(prod.displayUnit())
                    && leftover > 0
                    && leftover <= 50
                    && leftover * 100 <= 15 * totalPurchasedGrams) {
                int bestSlotIdx = -1;
                int bestPortionWeight = -1;
                int bestIngredientAmount = -1;
                for (int idx = 0; idx < chosenSlots.size(); idx++) {
                    RecipeData recipe = chosenSlots.get(idx).recipe();
                    int ingAmt = 0;
                    for (IngredientData ing : recipe.ingredients()) {
                        if (ing.productId().equals(prod.id())) {
                            ingAmt = ing.amountG();
                            break;
                        }
                    }
                    if (ingAmt > 0) {
                        if (recipe.portionWeightG() > bestPortionWeight
                                || (recipe.portionWeightG() == bestPortionWeight && ingAmt > bestIngredientAmount)) {
                            bestSlotIdx = idx;
                            bestPortionWeight = recipe.portionWeightG();
                            bestIngredientAmount = ingAmt;
                        }
                    }
                }
                if (bestSlotIdx >= 0) {
                    adjustmentsBySlotIdx
                            .computeIfAbsent(bestSlotIdx, k -> new LinkedHashMap<>())
                            .merge(prod.id(), leftover, Integer::sum);

                    BigDecimal factor = BigDecimal.valueOf(leftover).divide(hundred, 6, RoundingMode.HALF_UP);
                    BigDecimal extraProt = prod.proteinPer100g().multiply(factor);
                    BigDecimal extraFat = prod.fatPer100g().multiply(factor);
                    BigDecimal extraCarbs = prod.carbsPer100g().multiply(factor);
                    BigDecimal extraFiber = prod.effectiveFiberPer100g().multiply(factor);
                    BigDecimal extraCal = NutritionCalculator.calculateCaloriesExact(extraProt, extraFat, extraCarbs, extraFiber);

                    totalCal = totalCal.add(extraCal);
                    totalProt = totalProt.add(extraProt);
                    totalFat = totalFat.add(extraFat);
                    totalCarbs = totalCarbs.add(extraCarbs);
                    totalFiber = totalFiber.add(extraFiber);

                    totalNeeded += leftover;
                    leftover = 0;
                }
            }

            BigDecimal lineCost = prod.priceUah()
                    .multiply(BigDecimal.valueOf(packagesToBuy))
                    .setScale(2, RoundingMode.HALF_UP);
            totalCartCost = totalCartCost.add(lineCost);

            cartLines.add(new CartLine(
                    prod.id(),
                    packagesToBuy,
                    totalNeeded,
                    pantryUsed,
                    leftover,
                    lineCost,
                    prod.isPriceStale(),
                    shelfLife == ShelfLifeCategory.SHORT,
                    shelfLife
            ));

            if (prod.isPriceStale() && packagesToBuy > 0) {
                staleProductNames.add(prod.name());
            }
        }

        List<SelectedMeal> selectedMeals = new ArrayList<>(chosenSlots.size());
        for (int idx = 0; idx < chosenSlots.size(); idx++) {
            ChosenSlot cs = chosenSlots.get(idx);
            Map<Long, Integer> adj = adjustmentsBySlotIdx.getOrDefault(idx, Map.of());
            selectedMeals.add(new SelectedMeal(
                    cs.dayOfWeek(),
                    cs.mealType(),
                    cs.slotIndex(),
                    cs.recipe().id(),
                    adj.isEmpty() ? Map.of() : Map.copyOf(adj)
            ));
        }

        if (!staleProductNames.isEmpty()) {
            warnings.add(buildConsolidatedStalePriceWarning(staleProductNames));
        }

        BigDecimal daysBd = BigDecimal.valueOf(DAYS);
        BigDecimal avgCalories = totalCal.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgProtein = totalProt.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgFat = totalFat.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgCarbs = totalCarbs.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgDailyFiberG = totalFiber.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgDailyTefKcal = NutritionCalculator.calculateTefKcal(avgProtein, avgFat, avgCarbs, avgDailyFiberG);
        BigDecimal avgDailyEffectiveKcal = NutritionCalculator.calculateEffectiveKcal(avgCalories, avgDailyTefKcal);

        return new DietOptimizationResult(
                PlanStatus.FEASIBLE,
                totalCartCost.setScale(2, RoundingMode.HALF_UP),
                avgCalories,
                avgProtein,
                avgFat,
                avgCarbs,
                avgDailyFiberG,
                avgDailyTefKcal,
                avgDailyEffectiveKcal,
                totalCookTime,
                selectedMeals,
                cartLines,
                warnings,
                null
        );
    }

    private static ShelfLifeCategory effectiveShelfLife(ProductData prod) {
        if (prod.shelfLifeCategory() != null) {
            return prod.shelfLifeCategory();
        }
        return prod.isPerishable() ? ShelfLifeCategory.SHORT : ShelfLifeCategory.LONG;
    }

    private Optional<BigDecimal> solveMinCostWithoutBudget(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            boolean enforceCalorieCorridor,
            boolean enforceDailyCookTimeLimit
    ) {
        SolveContext diag = buildModel(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId,
                false, enforceCalorieCorridor, enforceDailyCookTimeLimit
        );

        CpSolver diagSolver = new CpSolver();
        configure(diagSolver, DIAGNOSTIC_TIME_LIMIT_SEC);

        CpSolverStatus diagStatus = diagSolver.solve(diag.model);
        log.info("Diagnostic CP-SAT solve (no budget limit, kcalCorridor={}, dailyCookLimit={}) finished with status={}",
                enforceCalorieCorridor, enforceDailyCookTimeLimit, diagStatus);

        if (diagStatus != CpSolverStatus.OPTIMAL && diagStatus != CpSolverStatus.FEASIBLE) {
            return Optional.empty();
        }

        long minCostKop = 0L;
        for (int i = 0; i < diag.activeProducts.size(); i++) {
            minCostKop += diagSolver.value(diag.p[i]) * diag.activeProducts.get(i).priceKop();
        }
        return Optional.of(BigDecimal.valueOf(minCostKop).movePointLeft(2).setScale(2, RoundingMode.HALF_UP));
    }

    private InfeasibilityReportDto diagnoseInfeasibility(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId
    ) {
        BigDecimal userBudget = input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP);
        List<String> secondaryFactors = collectSecondaryFactors(input);
        List<String> suggestions = new ArrayList<>();

        // 1. Check if removing ONLY weekly budget makes the full target (kcal corridor + daily cook time) feasible
        Optional<BigDecimal> minBudgetStrict = solveMinCostWithoutBudget(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, true, true
        );
        if (minBudgetStrict.isPresent()) {
            BigDecimal estimatedMinBudget = minBudgetStrict.get();
            BigDecimal suggestedBudget = estimatedMinBudget
                    .multiply(BigDecimal.valueOf(1.10))
                    .setScale(0, RoundingMode.CEILING);

            String primaryReason = String.format(
                    "Тижневого бюджету %s ₴ недостатньо для досягнення цільової калорійності (%d ккал/день) у межах ліміту готування (%d хв/день). Мінімальний орієнтовний бюджет — %s ₴.",
                    userBudget, input.targetCalories(), input.maxCookTimeMin(), estimatedMinBudget
            );
            suggestions.add(String.format(
                    "Збільште тижневий бюджет щонайменше до %s ₴ (рекомендовано ~%s ₴ для кращого балансу КБЖВ та різноманітності).",
                    estimatedMinBudget, suggestedBudget
            ));
            addContextualSuggestions(input, suggestions);
            return new InfeasibilityReportDto(primaryReason, estimatedMinBudget, userBudget, secondaryFactors, suggestions);
        }

        // 2. Check if relaxing daily cook time limit makes the calorie corridor feasible
        Optional<BigDecimal> minBudgetNoCookLimit = solveMinCostWithoutBudget(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, true, false
        );
        if (minBudgetNoCookLimit.isPresent()) {
            BigDecimal estimatedMinBudget = minBudgetNoCookLimit.get();
            boolean budgetAlsoTight = estimatedMinBudget.compareTo(userBudget) > 0;
            String primaryReason = budgetAlsoTight
                    ? String.format(
                            "Денний ліміт часу готування (%d хв/день) та бюджет (%s ₴) занадто жорсткі для цілі %d ккал/день. Без обмеження часу мінімальний бюджет — %s ₴.",
                            input.maxCookTimeMin(), userBudget, input.targetCalories(), estimatedMinBudget
                    )
                    : String.format(
                            "Денного ліміту часу готування (%d хв/день) недостатньо, щоб скласти меню на %d ккал/день із поточними фільтрами.",
                            input.maxCookTimeMin(), input.targetCalories()
                    );
            suggestions.add("Збільште ліміт «Час готування на день» (наприклад, до 45–60 хв/день) або дозвольте «Готову їжу» та «Напівфабрикати».");
            if (budgetAlsoTight) {
                suggestions.add(String.format("Також збільште тижневий бюджет щонайменше до %s ₴.", estimatedMinBudget));
            }
            addContextualSuggestions(input, suggestions);
            return new InfeasibilityReportDto(
                    primaryReason,
                    budgetAlsoTight ? estimatedMinBudget : null,
                    userBudget,
                    secondaryFactors,
                    suggestions
            );
        }

        // 3. Even without budget or cook-time limit, calorie corridor (±8% daily / ±3% weekly) cannot be met
        Optional<BigDecimal> minBudgetUnconstrained = solveMinCostWithoutBudget(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, false, false
        );
        String primaryReason = String.format(
                "Не вдалося точно досягти цільової калорійності (%d ккал/день, допуск ±8%% за день і ±3%% за тиждень) із поточними фільтрами та кількістю прийомів їжі (%d/день).",
                input.targetCalories(), input.mealsPerDay()
        );
        suggestions.add("Змініть кількість прийомів їжі на день (3–5) або скоригуйте цільову калорійність.");
        addContextualSuggestions(input, suggestions);

        return new InfeasibilityReportDto(
                primaryReason,
                minBudgetUnconstrained.filter(b -> b.compareTo(userBudget) > 0).orElse(null),
                userBudget,
                secondaryFactors,
                suggestions
        );
    }

    private InfeasibilityReportDto buildFilterInfeasibilityReport(
            DietOptimizationInput input,
            List<MealType> missingMealTypes
    ) {
        String missingNames = missingMealTypes.stream()
                .map(DietOptimizationSolver::mealTypeUk)
                .collect(Collectors.joining(", "));
        String primaryReason = "Не залишилося жодного придатного рецепта для прийомів їжі: " + missingNames
                + " після застосування фільтрів виключених продуктів і типів приготування.";

        List<String> secondaryFactors = collectSecondaryFactors(input);
        List<String> suggestions = new ArrayList<>();
        addContextualSuggestions(input, suggestions);
        if (suggestions.isEmpty()) {
            suggestions.add("Зменште список виключених продуктів або дозвольте всі типи приготування (Готова їжа, Напівфабрикати, Приготування з нуля).");
        }

        return new InfeasibilityReportDto(
                primaryReason,
                null,
                input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP),
                secondaryFactors,
                suggestions
        );
    }

    private List<String> collectSecondaryFactors(DietOptimizationInput input) {
        List<String> factors = new ArrayList<>();
        if (input.excludedProductIds() != null && !input.excludedProductIds().isEmpty()) {
            factors.add("Виключено продуктів: " + input.excludedProductIds().size() + ", що звужує вибір доступних страв.");
        }
        Set<PrepType> allowed = input.allowedPrepTypes() == null ? Set.of() : input.allowedPrepTypes();
        if (allowed.size() < PrepType.values().length) {
            List<String> disallowed = Arrays.stream(PrepType.values())
                    .filter(pt -> !allowed.contains(pt))
                    .map(DietOptimizationSolver::prepTypeUk)
                    .toList();
            factors.add("Обмежено типи приготування (вимкнено: " + String.join(", ", disallowed) + ").");
        }
        if (input.maxCookTimeMin() < 45) {
            factors.add("Жорсткий ліміт часу готування (" + input.maxCookTimeMin() + " хв/день) обмежує вибір домашніх страв.");
        }
        if (input.mealsPerDay() >= 5) {
            factors.add("Велика кількість прийомів їжі на день (" + input.mealsPerDay() + ") підвищує тижневу потребу в продуктах.");
        }
        return factors;
    }

    private void addContextualSuggestions(DietOptimizationInput input, List<String> suggestions) {
        Set<PrepType> allowed = input.allowedPrepTypes() == null ? Set.of() : input.allowedPrepTypes();
        if (!allowed.contains(PrepType.FROM_SCRATCH)) {
            suggestions.add("Дозвольте тип «Приготування з нуля» — домашні страви зазвичай помітно дешевші.");
        }
        if (!allowed.contains(PrepType.SEMI_FINISHED) || !allowed.contains(PrepType.READY_MADE)) {
            suggestions.add("Дозвольте «Напівфабрикати» та «Готову їжу», щоб розширити перелік доступних рецептів.");
        }
        if (input.excludedProductIds() != null && !input.excludedProductIds().isEmpty()) {
            suggestions.add("Перегляньте список виключених продуктів, щоб відкрити більше базових рецептів.");
        }
        if (input.mealsPerDay() > 3) {
            suggestions.add("Спробуйте зменшити кількість прийомів їжі на день з " + input.mealsPerDay() + " до " + (input.mealsPerDay() - 1) + ".");
        }
        if (input.pantryGramsByProductId() == null || input.pantryGramsByProductId().isEmpty()) {
            suggestions.add("Додайте наявні вдома продукти в розділ «Домашні запаси», щоб зменшити вартість кошика.");
        }
    }

    public static PlanWarningDto buildConsolidatedStalePriceWarning(List<String> staleProductNames) {
        int count = staleProductNames.size();
        String word;
        if (count % 10 == 1 && count % 100 != 11) {
            word = "товар";
        } else if (count % 10 >= 2 && count % 10 <= 4 && (count % 100 < 12 || count % 100 > 14)) {
            word = "товари";
        } else {
            word = "товарів";
        }
        String prefix = count == 1 ? "Ціна на 1 товар не оновлювалася понад 7 днів: "
                : String.format("Ціни на %d %s не оновлювалися понад 7 днів: ", count, word);
        String msg = prefix + String.join(", ", staleProductNames) + ".";
        return new PlanWarningDto("STALE_PRICE", msg, null, null, null);
    }

    public static String mealTypeUk(MealType mealType) {
        return switch (mealType) {
            case BREAKFAST -> "Сніданок";
            case LUNCH -> "Обід";
            case DINNER -> "Вечеря";
            case SNACK -> "Перекус";
        };
    }

    public static String prepTypeUk(PrepType prepType) {
        return switch (prepType) {
            case READY_MADE -> "Готова їжа";
            case SEMI_FINISHED -> "Напівфабрикати";
            case FROM_SCRATCH -> "Приготування з нуля";
        };
    }

    private RecipeNutrition computeRecipeNutrition(RecipeData recipe, Map<Long, ProductData> productById) {
        BigDecimal prot = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carbs = BigDecimal.ZERO;
        BigDecimal fiber = BigDecimal.ZERO;
        BigDecimal hundred = BigDecimal.valueOf(100);

        for (IngredientData ing : recipe.ingredients()) {
            ProductData prod = productById.get(ing.productId());
            if (prod == null) continue;
            BigDecimal factor = BigDecimal.valueOf(ing.amountG()).divide(hundred, 6, RoundingMode.HALF_UP);
            prot = prot.add(prod.proteinPer100g().multiply(factor));
            fat = fat.add(prod.fatPer100g().multiply(factor));
            carbs = carbs.add(prod.carbsPer100g().multiply(factor));
            fiber = fiber.add(prod.effectiveFiberPer100g().multiply(factor));
        }

        BigDecimal cal = NutritionCalculator.calculateCaloriesExact(prot, fat, carbs, fiber);

        return new RecipeNutrition(
                cal.setScale(2, RoundingMode.HALF_UP),
                prot.setScale(2, RoundingMode.HALF_UP),
                fat.setScale(2, RoundingMode.HALF_UP),
                carbs.setScale(2, RoundingMode.HALF_UP),
                fiber.setScale(2, RoundingMode.HALF_UP),
                cal.setScale(0, RoundingMode.HALF_UP).longValue(),
                prot.setScale(0, RoundingMode.HALF_UP).longValue(),
                fat.setScale(0, RoundingMode.HALF_UP).longValue(),
                carbs.setScale(0, RoundingMode.HALF_UP).longValue()
        );
    }

    private record RecipeNutrition(
            BigDecimal caloriesExact,
            BigDecimal proteinExact,
            BigDecimal fatExact,
            BigDecimal carbsExact,
            BigDecimal fiberExact,
            long caloriesInt,
            long proteinInt,
            long fatInt,
            long carbsInt
    ) {}

    private record SolveContext(
            CpModel model,
            BoolVar[][][] x,
            RecipeData[][] slotCandidates,
            IntVar[] p,
            List<ProductData> activeProducts
    ) {}
}

package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.PlanWarningDto;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.PrepType;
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
    private static final long NORM_SCALE = 1_000_000L;

    private static final AtomicBoolean NATIVE_LOADED = new AtomicBoolean(false);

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
            default -> throw new IllegalArgumentException("mealsPerDay must be between 3 and 5, got: " + mealsPerDay);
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

        // Build & solve primary CP-SAT model
        SolveContext primary = buildModel(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, true
        );

        CpSolver solver = new CpSolver();
        solver.getParameters().setMaxTimeInSeconds(PRIMARY_TIME_LIMIT_SEC);
        solver.getParameters().setNumSearchWorkers(4);

        CpSolverStatus status = solver.solve(primary.model);
        log.info("Primary CP-SAT solve finished with status={} in {}s", status, solver.wallTime());

        if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) {
            return extractFeasibleResult(input, slotTypes, primary, solver, productById, nutritionByRecipeId);
        }

        // Infeasibility diagnosis: run second fast solve without weekly budget hard constraint
        InfeasibilityReportDto report = diagnoseInfeasibility(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, status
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
            boolean enforceBudgetAndFullObjective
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

        // Decision variables p[i] in [0..50] for packages to buy
        int numProducts = activeProducts.size();
        IntVar[] p = new IntVar[numProducts];
        Map<Long, Integer> productIndexById = new HashMap<>();
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            productIndexById.put(prod.id(), i);
            p[i] = model.newIntVar(0, MAX_PACKAGES_PER_PRODUCT, "p_" + prod.id());
        }

        // Precompute ingredient usage expressions per product
        LinearExprBuilder[] neededBuilders = new LinearExprBuilder[numProducts];
        for (int i = 0; i < numProducts; i++) {
            neededBuilders[i] = LinearExpr.newBuilder();
        }

        for (int d = 0; d < DAYS; d++) {
            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    for (IngredientData ing : candidates[k].ingredients()) {
                        Integer prodIdx = productIndexById.get(ing.productId());
                        if (prodIdx != null) {
                            neededBuilders[prodIdx].addTerm(x[d][s][k], ing.amountG());
                        }
                    }
                }
            }
        }

        // Hard constraint 2: Packaging & Pantry
        // p[i] * package_size_g[i] + pantry_g[i] >= sum_{d,s,k}(x[d][s][k] * amount_g[r][i])
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            long pantryG = Math.max(0, pantryMap.getOrDefault(prod.id(), 0));
            LinearExpr supply = LinearExpr.newBuilder()
                    .addTerm(p[i], prod.packageSizeG())
                    .add(pantryG)
                    .build();
            model.addGreaterOrEqual(supply, neededBuilders[i].build());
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
            return new SolveContext(model, x, slotCandidates, p, activeProducts, totalCostKopExpr);
        }

        // Hard constraint 3: Weekly Budget
        long maxWeeklyBudgetKop = input.maxWeeklyBudgetUah()
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        model.addLessOrEqual(totalCostKopExpr, maxWeeklyBudgetKop);

        // Build multi-objective weighted sum of normalized integer penalties
        LinearExprBuilder objective = LinearExpr.newBuilder();

        // 1) Cost penalty (priority_cost 1..5)
        long budgetRef = Math.max(10_000L, maxWeeklyBudgetKop);
        long costWeightPerKop = Math.max(1L, (input.priorityCost() * NORM_SCALE) / budgetRef);
        objective.addWeightedSum(new LinearArgument[]{totalCostKopExpr}, new long[]{costWeightPerKop});

        // 2) Calories & Macros daily penalties (priority_macros 1..5)
        long calWeight = Math.max(1L, (input.priorityMacros() * NORM_SCALE) / (DAYS * Math.max(200L, input.targetCalories())));
        long protWeight = Math.max(1L, (input.priorityMacros() * NORM_SCALE * 2) / (DAYS * Math.max(30L, input.maxProtein())));
        long fatWeight = Math.max(1L, (input.priorityMacros() * NORM_SCALE * 2) / (DAYS * Math.max(20L, input.maxFat())));
        long carbsWeight = Math.max(1L, (input.priorityMacros() * NORM_SCALE * 2) / (DAYS * Math.max(50L, input.maxCarbs())));

        for (int d = 0; d < DAYS; d++) {
            LinearExprBuilder dayCal = LinearExpr.newBuilder();
            LinearExprBuilder dayProt = LinearExpr.newBuilder();
            LinearExprBuilder dayFat = LinearExpr.newBuilder();
            LinearExprBuilder dayCarbs = LinearExpr.newBuilder();

            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    RecipeNutrition nut = nutritionByRecipeId.get(candidates[k].id());
                    dayCal.addTerm(x[d][s][k], nut.caloriesInt());
                    dayProt.addTerm(x[d][s][k], nut.proteinInt());
                    dayFat.addTerm(x[d][s][k], nut.fatInt());
                    dayCarbs.addTerm(x[d][s][k], nut.carbsInt());
                }
            }

            LinearExpr dayCalExpr = dayCal.build();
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

        // 3) Cook time penalty (priority_time 1..5):
        // heavily penalize recipes where cook_time_min > max_cook_time_min, and gently minimize total cook time
        long maxTimeRef = Math.max(10L, input.maxCookTimeMin());
        long gentleTimeWeight = Math.max(1L, (input.priorityTime() * 150_000L) / (DAYS * numSlots * maxTimeRef));
        long excessTimeWeight = Math.max(1L, (input.priorityTime() * 1_500_000L) / (DAYS * numSlots * maxTimeRef));
        long fixedCookViolationPenalty = input.priorityTime() * 200_000L;

        for (int d = 0; d < DAYS; d++) {
            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    int cookMin = candidates[k].cookTimeMin();
                    long slotPenalty = cookMin * gentleTimeWeight;
                    if (cookMin > input.maxCookTimeMin()) {
                        int excess = cookMin - input.maxCookTimeMin();
                        slotPenalty += fixedCookViolationPenalty + excess * excessTimeWeight;
                    }
                    if (slotPenalty > 0) {
                        objective.addTerm(x[d][s][k], slotPenalty);
                    }
                }
            }
        }

        // 4) Variety penalty (priority_variety 1..5): penalize repeating the same recipe more than twice per week
        long repeatPenalty = input.priorityVariety() * 180_000L;
        Map<Long, List<BoolVar>> varsByRecipeId = new LinkedHashMap<>();
        for (RecipeData r : eligibleRecipes) {
            varsByRecipeId.put(r.id(), new ArrayList<>());
        }
        for (int d = 0; d < DAYS; d++) {
            for (int s = 0; s < numSlots; s++) {
                RecipeData[] candidates = slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    varsByRecipeId.get(candidates[k].id()).add(x[d][s][k]);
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
        }

        model.minimize(objective.build());
        return new SolveContext(model, x, slotCandidates, p, activeProducts, totalCostKopExpr);
    }

    private DietOptimizationResult extractFeasibleResult(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            SolveContext ctx,
            CpSolver solver,
            Map<Long, ProductData> productById,
            Map<Long, RecipeNutrition> nutritionByRecipeId
    ) {
        List<SelectedMeal> selectedMeals = new ArrayList<>();
        List<PlanWarningDto> warnings = new ArrayList<>();
        Map<Long, Integer> neededByProductId = new LinkedHashMap<>();

        BigDecimal totalCal = BigDecimal.ZERO;
        BigDecimal totalProt = BigDecimal.ZERO;
        BigDecimal totalFat = BigDecimal.ZERO;
        BigDecimal totalCarbs = BigDecimal.ZERO;
        int totalCookTime = 0;

        for (int d = 0; d < DAYS; d++) {
            for (int s = 0; s < slotTypes.size(); s++) {
                RecipeData[] candidates = ctx.slotCandidates[s];
                for (int k = 0; k < candidates.length; k++) {
                    if (solver.value(ctx.x[d][s][k]) == 1L) {
                        RecipeData chosen = candidates[k];
                        selectedMeals.add(new SelectedMeal(d + 1, slotTypes.get(s), s, chosen.id()));
                        totalCookTime += chosen.cookTimeMin();

                        RecipeNutrition nut = nutritionByRecipeId.get(chosen.id());
                        totalCal = totalCal.add(nut.caloriesExact());
                        totalProt = totalProt.add(nut.proteinExact());
                        totalFat = totalFat.add(nut.fatExact());
                        totalCarbs = totalCarbs.add(nut.carbsExact());

                        if (chosen.cookTimeMin() > input.maxCookTimeMin()) {
                            warnings.add(new PlanWarningDto(
                                    "COOK_TIME_EXCEEDED",
                                    String.format("Day %d (%s): '%s' takes %d min (limit %d min).",
                                            d + 1, slotTypes.get(s), chosen.name(),
                                            chosen.cookTimeMin(), input.maxCookTimeMin()),
                                    d + 1,
                                    chosen.id(),
                                    null
                            ));
                        }

                        for (IngredientData ing : chosen.ingredients()) {
                            neededByProductId.merge(ing.productId(), ing.amountG(), Integer::sum);
                        }
                        break;
                    }
                }
            }
        }

        Map<Long, Integer> pantryMap = input.pantryGramsByProductId() == null ? Map.of() : input.pantryGramsByProductId();
        List<CartLine> cartLines = new ArrayList<>();
        BigDecimal totalCartCost = BigDecimal.ZERO;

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
            // For zero-price products solver could pick > minRequiredPackages; clamp safely to minRequiredPackages
            int packagesToBuy = Math.max(minRequiredPackages, prod.priceKop() == 0 ? minRequiredPackages : solverPackages);

            int totalProvided = packagesToBuy * prod.packageSizeG() + pantryUsed;
            int leftover = totalProvided - totalNeeded;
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
                    prod.isPriceStale()
            ));

            if (prod.isPriceStale() && packagesToBuy > 0) {
                warnings.add(new PlanWarningDto(
                        "STALE_PRICE",
                        String.format("Price for '%s' is older than 7 days and may be outdated.", prod.name()),
                        null,
                        null,
                        prod.id()
                ));
            }
        }

        BigDecimal daysBd = BigDecimal.valueOf(DAYS);
        return new DietOptimizationResult(
                PlanStatus.FEASIBLE,
                totalCartCost.setScale(2, RoundingMode.HALF_UP),
                totalCal.divide(daysBd, 2, RoundingMode.HALF_UP),
                totalProt.divide(daysBd, 2, RoundingMode.HALF_UP),
                totalFat.divide(daysBd, 2, RoundingMode.HALF_UP),
                totalCarbs.divide(daysBd, 2, RoundingMode.HALF_UP),
                totalCookTime,
                selectedMeals,
                cartLines,
                warnings,
                null
        );
    }

    private InfeasibilityReportDto diagnoseInfeasibility(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            CpSolverStatus primaryStatus
    ) {
        // Second fast solve without the weekly budget constraint, minimizing ONLY total cart cost
        SolveContext diag = buildModel(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, false
        );

        CpSolver diagSolver = new CpSolver();
        diagSolver.getParameters().setMaxTimeInSeconds(DIAGNOSTIC_TIME_LIMIT_SEC);
        diagSolver.getParameters().setNumSearchWorkers(4);

        CpSolverStatus diagStatus = diagSolver.solve(diag.model);
        log.info("Diagnostic CP-SAT solve (no budget limit) finished with status={}", diagStatus);

        List<String> secondaryFactors = collectSecondaryFactors(input);
        List<String> suggestions = new ArrayList<>();

        if (diagStatus == CpSolverStatus.OPTIMAL || diagStatus == CpSolverStatus.FEASIBLE) {
            long minCostKop = 0L;
            for (int i = 0; i < diag.activeProducts.size(); i++) {
                minCostKop += diagSolver.value(diag.p[i]) * diag.activeProducts.get(i).priceKop();
            }
            BigDecimal estimatedMinBudget = BigDecimal.valueOf(minCostKop)
                    .movePointLeft(2)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal suggestedBudget = estimatedMinBudget
                    .multiply(BigDecimal.valueOf(1.10))
                    .setScale(0, RoundingMode.CEILING);

            String primaryReason = String.format(
                    "Weekly budget of %s UAH is too low to satisfy all meal slots with current filters. Estimated minimum feasible budget is %s UAH.",
                    input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP),
                    estimatedMinBudget
            );

            suggestions.add(String.format(
                    "Increase weekly budget to at least %s UAH (recommended ~%s UAH for better macros and variety).",
                    estimatedMinBudget, suggestedBudget
            ));
            addContextualSuggestions(input, suggestions);

            return new InfeasibilityReportDto(
                    primaryReason,
                    estimatedMinBudget,
                    input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP),
                    secondaryFactors,
                    suggestions
            );
        }

        String primaryReason = "No feasible 7-day meal plan could be constructed even without a budget limit (solver status: " + primaryStatus + ").";
        suggestions.add("Relax product exclusions or allow more preparation types.");
        addContextualSuggestions(input, suggestions);

        return new InfeasibilityReportDto(
                primaryReason,
                null,
                input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP),
                secondaryFactors,
                suggestions
        );
    }

    private InfeasibilityReportDto buildFilterInfeasibilityReport(
            DietOptimizationInput input,
            List<MealType> missingMealTypes
    ) {
        String missingNames = missingMealTypes.stream()
                .map(Enum::name)
                .collect(Collectors.joining(", "));
        String primaryReason = "No eligible recipes remain for required meal type(s): " + missingNames
                + " after applying excluded products and allowed preparation type filters.";

        List<String> secondaryFactors = collectSecondaryFactors(input);
        List<String> suggestions = new ArrayList<>();
        addContextualSuggestions(input, suggestions);
        if (suggestions.isEmpty()) {
            suggestions.add("Reduce excluded products or enable all preparation types (READY_MADE, SEMI_FINISHED, FROM_SCRATCH).");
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
            factors.add("Excluded " + input.excludedProductIds().size() + " product(s), reducing affordable recipe options.");
        }
        Set<PrepType> allowed = input.allowedPrepTypes() == null ? Set.of() : input.allowedPrepTypes();
        if (allowed.size() < PrepType.values().length) {
            List<String> disallowed = Arrays.stream(PrepType.values())
                    .filter(pt -> !allowed.contains(pt))
                    .map(Enum::name)
                    .toList();
            factors.add("Restricted preparation types (disallowed: " + String.join(", ", disallowed) + ").");
        }
        if (input.maxCookTimeMin() < 20) {
            factors.add("Strict cooking time limit (" + input.maxCookTimeMin() + " min) limits lower-cost home-cooked dishes.");
        }
        if (input.mealsPerDay() >= 5) {
            factors.add("High number of meals per day (" + input.mealsPerDay() + ") increases total weekly ingredient demand.");
        }
        return factors;
    }

    private void addContextualSuggestions(DietOptimizationInput input, List<String> suggestions) {
        Set<PrepType> allowed = input.allowedPrepTypes() == null ? Set.of() : input.allowedPrepTypes();
        if (!allowed.contains(PrepType.FROM_SCRATCH)) {
            suggestions.add("Allow FROM_SCRATCH recipes — home-cooked meals are typically more budget-friendly.");
        }
        if (!allowed.contains(PrepType.SEMI_FINISHED) || !allowed.contains(PrepType.READY_MADE)) {
            suggestions.add("Allow SEMI_FINISHED and READY_MADE options to expand available recipes.");
        }
        if (input.excludedProductIds() != null && !input.excludedProductIds().isEmpty()) {
            suggestions.add("Review excluded products to make more low-cost staple recipes eligible.");
        }
        if (input.mealsPerDay() > 3) {
            suggestions.add("Consider reducing mealsPerDay from " + input.mealsPerDay() + " to " + (input.mealsPerDay() - 1) + ".");
        }
        if (input.pantryGramsByProductId() == null || input.pantryGramsByProductId().isEmpty()) {
            suggestions.add("Add existing ingredients you already have at home to your pantry to lower cart cost.");
        }
    }

    private RecipeNutrition computeRecipeNutrition(RecipeData recipe, Map<Long, ProductData> productById) {
        BigDecimal cal = BigDecimal.ZERO;
        BigDecimal prot = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carbs = BigDecimal.ZERO;
        BigDecimal hundred = BigDecimal.valueOf(100);

        for (IngredientData ing : recipe.ingredients()) {
            ProductData prod = productById.get(ing.productId());
            if (prod == null) continue;
            BigDecimal factor = BigDecimal.valueOf(ing.amountG()).divide(hundred, 6, RoundingMode.HALF_UP);
            cal = cal.add(prod.caloriesPer100g().multiply(factor));
            prot = prot.add(prod.proteinPer100g().multiply(factor));
            fat = fat.add(prod.fatPer100g().multiply(factor));
            carbs = carbs.add(prod.carbsPer100g().multiply(factor));
        }

        return new RecipeNutrition(
                cal.setScale(2, RoundingMode.HALF_UP),
                prot.setScale(2, RoundingMode.HALF_UP),
                fat.setScale(2, RoundingMode.HALF_UP),
                carbs.setScale(2, RoundingMode.HALF_UP),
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
            List<ProductData> activeProducts,
            LinearExpr totalCostKopExpr
    ) {}
}

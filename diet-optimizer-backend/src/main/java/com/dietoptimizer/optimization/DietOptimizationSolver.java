package com.dietoptimizer.optimization;

import com.dietoptimizer.dto.plan.InfeasibilityReportDto;
import com.dietoptimizer.dto.plan.PlanWarningDto;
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
    private static final double PRIMARY_TIME_LIMIT_SEC = 15.0;
    private static final double DIAGNOSTIC_TIME_LIMIT_SEC = 5.0;
    /**
     * Загальний ліміт основного і запасного (без ліміту повторів) розв'язків: генерація плану має
     * вкладатися в 30 с (без очікування зовнішніх сервісів), тому запасний розв'язок отримує лише залишок.
     */
    private static final double TOTAL_TIME_LIMIT_SEC = 28.0;
    private static final double MIN_RELAXED_TIME_LIMIT_SEC = 3.0;
    /**
     * Двофазний пошук (для будь-якого пріоритету «Різноманітність», коли ліміт повторів справді обмежує вибір):
     * фаза 1 шукає будь-який розв'язок із лімітом повторів, мінімізуючи лише вартість (швидко потрапляє в
     * область, де виконується бюджет), фаза 2 — основна ціль із розв'язком фази 1 як підказкою.
     */
    private static final double PHASE1_TIME_LIMIT_SEC = 10.0;
    /** Крайній випадок: пошук найдешевшого тижня без бюджету й ліміту повторів, с. */
    private static final double LAST_RESORT_COST_SEC = 6.0;
    /** Ліміт часу фази 1 на кожному кроці поступового послаблення ліміту повторів. */
    private static final double RELAX_STEP_TIME_LIMIT_SEC = 4.0;
    private static final double MIN_PHASE2_TIME_LIMIT_SEC = 10.0;
    private static final double DAILY_CALORIE_MIN_RATIO = 0.92;
    private static final double DAILY_CALORIE_MAX_RATIO = 1.08;
    private static final double WEEKLY_CALORIE_MIN_RATIO = 0.97;
    private static final double WEEKLY_CALORIE_MAX_RATIO = 1.03;
    private static final long NORM_SCALE = 1_000_000L;

    static final String VARIETY_SUGGESTION =
            "Зменште пріоритет «Різноманітність» або дозвольте більше типів приготування.";
    /** Пріоритет «Різноманітність» уже мінімальний: зменшувати нічого. */
    static final String VARIETY_SUGGESTION_AT_MIN = "Дозвольте більше типів приготування.";

    static String varietySuggestion(int priorityVariety) {
        return priorityVariety <= 1 ? VARIETY_SUGGESTION_AT_MIN : VARIETY_SUGGESTION;
    }

    private static final AtomicBoolean NATIVE_LOADED = new AtomicBoolean(false);

    /** Кількість потоків CP-SAT для основного розв'язку (у тестах — 1 для відтворюваності). */
    private final int numSearchWorkers;
    /** Фіксоване зерно генератора CP-SAT (null — стандартне). */
    private final Integer randomSeed;
    /** Ліміт часу основного розв'язку, с. */
    private final double primaryTimeLimitSec;

    /**
     * 8 потоків CP-SAT: на реальному каталозі з 4 потоками фаза 1 профілю 3/3/3/3 інколи не знаходила
     * розв'язку з лімітом повторів 3 за 5 с; з 8 — знаходить за 2–3 с (experiments/priority_user1_*.md).
     */
    static final int DEFAULT_WORKERS = 8;

    public DietOptimizationSolver() {
        this(DEFAULT_WORKERS, null, PRIMARY_TIME_LIMIT_SEC);
    }

    /** Конструктор для тестів: дозволяє зробити пошук детермінованим (1 потік, фіксоване зерно). */
    DietOptimizationSolver(int numSearchWorkers, Integer randomSeed) {
        this(numSearchWorkers, randomSeed, PRIMARY_TIME_LIMIT_SEC);
    }

    /** Конструктор для тестів і експериментів з іншим лімітом часу основного розв'язку. */
    public DietOptimizationSolver(int numSearchWorkers, Integer randomSeed, double primaryTimeLimitSec) {
        this.numSearchWorkers = numSearchWorkers;
        this.randomSeed = randomSeed;
        this.primaryTimeLimitSec = primaryTimeLimitSec;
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

        Prepared prep = prepare(input);
        if (prep.missingMealTypes() != null) {
            return DietOptimizationResult.infeasible(buildFilterInfeasibilityReport(input, prep.missingMealTypes()));
        }
        List<MealType> slotTypes = prep.slotTypes();
        Map<MealType, List<RecipeData>> recipesByMealType = prep.recipesByMealType();
        List<RecipeData> eligibleRecipes = prep.eligibleRecipes();
        List<ProductData> activeProducts = prep.activeProducts();
        Map<Long, RecipeNutrition> nutritionByRecipeId = prep.nutritionByRecipeId();

        int baseRepeatLimit = VarietyLimits.baseLimit(input.priorityVariety());
        if (repeatLimitBinds(baseRepeatLimit, slotTypes, recipesByMealType)) {
            return solveTwoPhase(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts,
                    nutritionByRecipeId, baseRepeatLimit);
        }

        // Ліміт повторів нічого не обмежує (мало рецептів): один основний розв'язок з повною ціллю
        // - Hard weekly budget
        // - Hard daily calorie corridor [0.92..1.08] * targetCalories & 7-day avg [0.97..1.03] * targetCalories
        // - Hard daily total cook-time limit: sum(cook_time_min per day) <= maxCookTimeMin
        SolveContext primary = buildModel(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId,
                true, true, true, baseRepeatLimit
        );
        CpSolver solver = new CpSolver();
        configure(solver, primaryTimeLimitSec);

        CpSolverStatus status = solver.solve(primary.model);
        log.info("Primary CP-SAT solve (daily ±8% kcal, weekly avg ±3% kcal, daily cookTime <= {} min) finished with status={} in {}s",
                input.maxCookTimeMin(), status, solver.wallTime());

        if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) {
            return extractFeasibleResult(input, slotTypes, primary, solver, nutritionByRecipeId, List.of())
                    .withSolverDiagnostics(status.name(), solver.wallTime());
        }
        return solveWithoutRepeatLimit(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts,
                nutritionByRecipeId, solver.wallTime(), baseRepeatLimit);
    }

    /** Відфільтровані рецепти, активні продукти й поживність рецептів — спільна підготовка моделей. */
    private record Prepared(List<MealType> slotTypes, Map<MealType, List<RecipeData>> recipesByMealType,
                            List<RecipeData> eligibleRecipes, List<ProductData> activeProducts,
                            Map<Long, RecipeNutrition> nutritionByRecipeId, List<MealType> missingMealTypes) {}

    private Prepared prepare(DietOptimizationInput input) {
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
            return new Prepared(slotTypes, null, null, null, null, missingMealTypes);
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

        return new Prepared(slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, null);
    }

    /** Мінімальна вартість кошика та статус CP-SAT (OPTIMAL — доведений мінімум). */
    public record MinCost(String status, BigDecimal costUah, BigDecimal lowerBoundUah, double timeSec) {}

    /**
     * Найдешевший тиждень без обмеження бюджету (коридор калорій і ліміт часу — жорсткі, КБЖВ не враховується):
     * для оцінки реального мінімального бюджету в експериментах.
     *
     * @param repeatLimit жорсткий ліміт повторів (null — без нього, тобто нижня межа)
     */
    public MinCost minCartCost(DietOptimizationInput input, Integer repeatLimit, double timeLimitSec) {
        ensureNativeLoaded();
        Prepared prep = prepare(input);
        if (prep.missingMealTypes() != null) {
            return new MinCost("INFEASIBLE", null, null, 0);
        }
        DietOptimizationInput unlimited = new DietOptimizationInput(input.targetCalories(), input.minProtein(),
                input.maxProtein(), input.minFat(), input.maxFat(), input.minCarbs(), input.maxCarbs(),
                new BigDecimal("1000000"), input.maxCookTimeMin(), input.mealsPerDay(), input.allowedPrepTypes(),
                input.excludedProductIds(), input.priorityCost(), input.priorityMacros(), input.priorityTime(),
                input.priorityVariety(), input.products(), input.recipes(), input.pantryGramsByProductId(),
                input.offers(), input.pantryUsableDaysByProductId());
        SolveContext ctx = buildModel(unlimited, prep.slotTypes(), prep.recipesByMealType(), prep.eligibleRecipes(),
                prep.activeProducts(), prep.nutritionByRecipeId(), true, true, true, repeatLimit, true);
        CpSolver solver = new CpSolver();
        configure(solver, timeLimitSec);
        CpSolverStatus status = solver.solve(ctx.model);
        BigDecimal cost = status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE
                ? kopToUah(cartCostKop(ctx, solver)) : null;
        BigDecimal bound = status == CpSolverStatus.INFEASIBLE ? null
                : kopToUah((long) Math.ceil(solver.bestObjectiveBound()));
        return new MinCost(status.name(), cost, bound, solver.wallTime());
    }

    /**
     * Двофазний основний розв'язок (коли ліміт повторів справді обмежує вибір — {@link #repeatLimitBinds}).
     * <p>Фаза 1: ті самі жорсткі обмеження (бюджет, калорійність, час, ліміт повторів), ціль — лише вартість;
     * лише вартість знаходить допустимий розв'язок біля межі бюджету значно швидше за повну ціль.
     * Якщо за {@link #PHASE1_TIME_LIMIT_SEC} розв'язку немає — ліміт послаблюється поступово
     * ({@link #relaxationLadder}: ліміт + 1, далі до 4 разів), по {@link #RELAX_STEP_TIME_LIMIT_SEC} на крок.
     * <p>Фаза 2 (решта основного ліміту, не менше 10 с): повна ціль із тим самим лімітом, розв'язок фази 1 (x і q)
     * — підказка {@code addHint}. Якщо фаза 2 нічого не знайшла — розв'язок фази 1.
     * <p>Лише якщо жоден крок не дав розв'язку — запасний режим без ліміту повторів.
     */
    private DietOptimizationResult solveTwoPhase(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            int baseRepeatLimit
    ) {
        double spentSec = 0.0;
        SolveContext costOnly = null;
        CpSolver phase1 = null;
        CpSolverStatus phase1Status = null;
        Integer usedLimit = null;
        List<Integer> ladder = relaxationLadder(baseRepeatLimit);
        for (int step = 0; step < ladder.size(); step++) {
            int limit = ladder.get(step);
            costOnly = buildModel(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts,
                    nutritionByRecipeId, true, true, true, limit, true);
            phase1 = new CpSolver();
            double stepLimit = Math.min(step == 0 ? PHASE1_TIME_LIMIT_SEC : RELAX_STEP_TIME_LIMIT_SEC, primaryTimeLimitSec);
            configure(phase1, stepLimit);
            // Фазі 1 потрібен лише перший допустимий розв'язок: оптимізує фаза 2 (повна ціль, підказка)
            phase1.getParameters().setStopAfterFirstSolution(true);
            phase1Status = phase1.solve(costOnly.model);
            spentSec += phase1.wallTime();
            log.info("Two-phase CP-SAT, phase 1 (repeat limit {}{}, minimize cost only) finished with status={} in {}s",
                    limit, limit == baseRepeatLimit ? "" : " relaxed from " + baseRepeatLimit, phase1Status,
                    phase1.wallTime());
            if (phase1Status == CpSolverStatus.OPTIMAL || phase1Status == CpSolverStatus.FEASIBLE) {
                usedLimit = limit;
                break;
            }
        }
        if (usedLimit == null) {
            return solveWithoutRepeatLimit(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts,
                    nutritionByRecipeId, spentSec, baseRepeatLimit);
        }
        List<PlanWarningDto> warnings = usedLimit > baseRepeatLimit
                ? List.of(varietyRelaxedWarning(baseRepeatLimit, usedLimit, input.priorityVariety()))
                : List.of();

        SolveContext primary = buildModel(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts,
                nutritionByRecipeId, true, true, true, usedLimit);
        // Підказка: вибір страв і упаковок із фази 1 (моделі однакові, змінні збігаються за індексами)
        hint(primary, costOnly, phase1);

        double phase2Limit = Math.min(TOTAL_TIME_LIMIT_SEC - spentSec,
                Math.max(MIN_PHASE2_TIME_LIMIT_SEC, primaryTimeLimitSec - spentSec));
        CpSolver phase2 = new CpSolver();
        configure(phase2, phase2Limit);
        CpSolverStatus phase2Status = phase2.solve(primary.model);
        double totalSec = spentSec + phase2.wallTime();
        log.info("Two-phase CP-SAT, phase 2 (full objective, repeat limit {}, hinted) finished with status={} in {}s (limit {}s), total {}s",
                usedLimit, phase2Status, phase2.wallTime(), phase2Limit, totalSec);
        String limitNote = usedLimit > baseRepeatLimit ? ", ліміт повторів " + usedLimit : "";
        if (phase2Status == CpSolverStatus.OPTIMAL || phase2Status == CpSolverStatus.FEASIBLE) {
            return extractFeasibleResult(input, slotTypes, primary, phase2, nutritionByRecipeId, warnings)
                    .withSolverDiagnostics(phase2Status.name() + " (2 фази" + limitNote + ")", totalSec);
        }
        // Фаза 2 не встигла навіть з підказкою: розв'язок фази 1 допустимий для всіх жорстких обмежень
        return extractFeasibleResult(input, slotTypes, costOnly, phase1, nutritionByRecipeId, warnings)
                .withSolverDiagnostics(phase1Status.name() + " (фаза 1" + limitNote + ")", totalSec);
    }

    /** Попередження про послаблений ліміт повторів (код VARIETY_RELAXED). */
    private static PlanWarningDto varietyRelaxedWarning(int baseLimit, Integer relaxedLimit, int priorityVariety) {
        String detail = relaxedLimit != null
                ? String.format("тому ліміт послаблено до %d разів на тиждень", relaxedLimit)
                : "тому деякі страви повторюються частіше";
        return new PlanWarningDto(
                "VARIETY_RELAXED",
                String.format(
                        "Не вдалося обмежити повтори (не частіше %d разів одна страва на тиждень) разом із бюджетом, лімітом часу та калорійністю, %s. %s",
                        baseLimit, detail, varietySuggestion(priorityVariety)),
                null, null, null
        );
    }

    /**
     * Крайній випадок — без жорсткого ліміту повторів (м'які штрафи за повтори лишаються).
     * <ol>
     *   <li>Модель діагностики (без бюджету, без ліміту повторів, ціль — лише вартість; коридор калорій і час
     *       готування — жорсткі), до {@link #LAST_RESORT_COST_SEC} с: найдешевший тиждень знаходиться за 1–3 с,
     *       а обмеження бюджету — найважча частина пошуку.</li>
     *   <li>Найдешевший тиждень у межах бюджету — допустимий план: він стає підказкою для повної цілі з бюджетом
     *       на залишок {@link #TOTAL_TIME_LIMIT_SEC}; якщо повна ціль не встигла — повертається він сам.</li>
     *   <li>Вартість OPTIMAL &gt; бюджету — нерозв'язність доведена (навіть без ліміту повторів і без КБЖВ):
     *       чесна діагностика бюджету.</li>
     *   <li>Інакше (UNKNOWN / FEASIBLE дорожче за бюджет) — «не встигли знайти план», а не «плану немає».</li>
     * </ol>
     */
    private DietOptimizationResult solveWithoutRepeatLimit(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            double spentSec,
            int baseRepeatLimit
    ) {
        long budgetKop = input.maxWeeklyBudgetUah().movePointRight(2).setScale(0, RoundingMode.FLOOR).longValueExact();
        SolveContext cheapest = buildModel(
                input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId,
                false, true, true, null
        );
        CpSolver cheapestSolver = new CpSolver();
        double cheapestLimit = Math.max(MIN_RELAXED_TIME_LIMIT_SEC,
                Math.min(LAST_RESORT_COST_SEC, TOTAL_TIME_LIMIT_SEC - spentSec - MIN_RELAXED_TIME_LIMIT_SEC));
        configure(cheapestSolver, cheapestLimit);
        CpSolverStatus cheapestStatus = cheapestSolver.solve(cheapest.model);
        double spent = spentSec + cheapestSolver.wallTime();
        Long cheapestKop = null;
        if (cheapestStatus == CpSolverStatus.OPTIMAL || cheapestStatus == CpSolverStatus.FEASIBLE) {
            cheapestKop = cartCostKop(cheapest, cheapestSolver);
        }
        log.info("Last resort, cheapest week without repeat limit and budget: status={}, cost={} kop, budget={} kop, in {}s",
                cheapestStatus, cheapestKop, budgetKop, cheapestSolver.wallTime());

        if (cheapestKop != null && cheapestKop <= budgetKop) {
            PlanWarningDto varietyWarning = varietyRelaxedWarning(baseRepeatLimit, null, input.priorityVariety());
            SolveContext relaxed = buildModel(
                    input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId,
                    true, true, true, null
            );
            hint(relaxed, cheapest, cheapestSolver);
            CpSolver relaxedSolver = new CpSolver();
            double relaxedLimit = Math.max(MIN_RELAXED_TIME_LIMIT_SEC, TOTAL_TIME_LIMIT_SEC - spent);
            configure(relaxedSolver, relaxedLimit);
            CpSolverStatus relaxedStatus = relaxedSolver.solve(relaxed.model);
            double total = spent + relaxedSolver.wallTime();
            log.info("Last resort, full objective without repeat limit (hinted) finished with status={} in {}s (limit {}s), total {}s",
                    relaxedStatus, relaxedSolver.wallTime(), relaxedLimit, total);
            if (relaxedStatus == CpSolverStatus.OPTIMAL || relaxedStatus == CpSolverStatus.FEASIBLE) {
                return extractFeasibleResult(input, slotTypes, relaxed, relaxedSolver, nutritionByRecipeId,
                        List.of(varietyWarning))
                        .withSolverDiagnostics(relaxedStatus.name() + " (без ліміту повторів)", total);
            }
            return extractFeasibleResult(input, slotTypes, cheapest, cheapestSolver, nutritionByRecipeId,
                    List.of(varietyWarning))
                    .withSolverDiagnostics(cheapestStatus.name() + " (найдешевший тиждень, без ліміту повторів)", total);
        }

        if (cheapestKop != null) {
            // Знайдено найдешевший тиждень (без КБЖВ і різноманітності), але він дорожчий за бюджет: «Бюджет
            // замалий». Тиждень уже готовий, тож користувач може взяти його з BUDGET_EXCEEDED або підняти бюджет.
            // OPTIMAL: це доведений мінімум; FEASIBLE: найкращий знайдений за час, мінімум може бути трохи нижчим.
            InfeasibilityReportDto report = cheapestStatus == CpSolverStatus.OPTIMAL
                    ? diagnoseInfeasibility(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts,
                            nutritionByRecipeId, cheapestKop)
                    : budgetTooSmallReport(input, kopToUah(cheapestKop));
            DietOptimizationResult week = extractFeasibleResult(input, slotTypes, cheapest, cheapestSolver,
                    nutritionByRecipeId, List.of(varietyRelaxedWarning(baseRepeatLimit, null, input.priorityVariety())));
            week = week.withExtraWarning(budgetExceededWarning(week.totalCostUah(), input.maxWeeklyBudgetUah()));
            return DietOptimizationResult.infeasible(report)
                    .withCheapestWeek(week)
                    .withSolverDiagnostics(cheapestStatus.name() + " (найдешевший тиждень дорожчий за бюджет)", spent);
        }

        if (cheapestStatus == CpSolverStatus.INFEASIBLE) {
            // Доведено: коридор калорій / час нездійсненні навіть без бюджету
            InfeasibilityReportDto report = diagnoseInfeasibility(
                    input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId, null);
            return DietOptimizationResult.infeasible(report)
                    .withSolverDiagnostics(CpSolverStatus.INFEASIBLE.name(), spent);
        }

        // Справді не встигли: жодного тижня не знайдено, нерозв'язність не доведена
        BigDecimal userBudget = input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP);
        String retryHint = input.priorityVariety() <= 1
                ? "Якщо повториться, трохи збільште бюджет."
                : "Якщо повториться, трохи збільште бюджет або зменште пріоритет «Різноманітність».";
        InfeasibilityReportDto timeout = new InfeasibilityReportDto(
                "Не встигли знайти план за відведений час. Спробуйте ще раз.",
                null, userBudget, List.of(),
                List.of("Спробуйте згенерувати план ще раз.", retryHint),
                true);
        return DietOptimizationResult.infeasible(timeout)
                .withSolverDiagnostics(CpSolverStatus.UNKNOWN.name() + " (не встигли)", spent);
    }

    /** «Бюджет замалий» за найкращим знайденим (не доведеним) найдешевшим тижнем. */
    static InfeasibilityReportDto budgetTooSmallReport(DietOptimizationInput input, BigDecimal cheapestUah) {
        BigDecimal userBudget = input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP);
        String reason = String.format(
                "Бюджет замалий: найдешевший знайдений тиждень (без урахування КБЖВ і різноманітності) коштує %s ₴ при бюджеті %s ₴.",
                cheapestUah, userBudget);
        return new InfeasibilityReportDto(reason, cheapestUah, userBudget, List.of(), List.of());
    }

    /** BUDGET_EXCEEDED для найдешевшого тижня, взятого понад бюджет. */
    static PlanWarningDto budgetExceededWarning(BigDecimal costUah, BigDecimal budgetUah) {
        return new PlanWarningDto("BUDGET_EXCEEDED",
                String.format("Вартість кошика (%s ₴) перевищує тижневий бюджет (%s ₴). Це найдешевший тиждень, без оптимізації КБЖВ і різноманітності.",
                        costUah.setScale(2, RoundingMode.HALF_UP), budgetUah.setScale(2, RoundingMode.HALF_UP)),
                null, null, null);
    }

    private static long cartCostKop(SolveContext ctx, CpSolver solver) {
        long kop = 0L;
        for (int i = 0; i < ctx.activeProducts.size(); i++) {
            for (int o = 0; o < ctx.q[i].length; o++) {
                kop += solver.value(ctx.q[i][o]) * ctx.offers.get(i).get(o).priceKop();
            }
        }
        return kop;
    }

    private static BigDecimal kopToUah(long kop) {
        return BigDecimal.valueOf(kop).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
    }

    /** Підказка: вибір страв і упаковок з іншої моделі (змінні збігаються за індексами). */
    private static void hint(SolveContext target, SolveContext source, CpSolver sourceSolver) {
        for (int d = 0; d < target.x.length; d++) {
            for (int sIdx = 0; sIdx < target.x[d].length; sIdx++) {
                for (int k = 0; k < target.x[d][sIdx].length; k++) {
                    target.model.addHint(target.x[d][sIdx][k], sourceSolver.booleanValue(source.x[d][sIdx][k]) ? 1 : 0);
                }
            }
        }
        for (int i = 0; i < target.q.length; i++) {
            for (int o = 0; o < target.q[i].length; o++) {
                target.model.addHint(target.q[i][o], sourceSolver.value(source.q[i][o]));
            }
        }
    }

    /**
     * Математична модель CP-SAT (тиждень D = 7 днів, S прийомів їжі на день).
     *
     * <pre>
     * Змінні
     *   x[d][s][r] ∈ {0,1}  — рецепт r у слоті s дня d;
     *   q[o] ∈ ℤ, 0 ≤ q[o] ≤ max(1, ⌈maxNeed_i / size_o⌉ + 1) — кількість упаковок пропозиції o продукту i
     *                         (пропозиції — реальні товари Сільпо; без них — одна резервна упаковка каталогу);
     *   supply_i = Σ_o q[o]·size_o  — куплені грами продукту i.
     *
     * Жорсткі обмеження
     *   Σ_r x[d][s][r] = 1;  у межах дня рецепт одного типу не повторюється;
     *   need_i = Σ x[d][s][r]·amount_{r,i};   supply_i ≥ max(0, need_i − pantry_i);
     *   Σ_i Σ_o q[o]·price_o ≤ Budget;
     *   0.92·T ≤ kcal_d ≤ 1.08·T,  0.97·7T ≤ Σ_d kcal_d ≤ 1.03·7T;  Σ cook_d ≤ maxCook;
     *   Σ_{d,s} x[d][s][r] ≤ repeatLimit (пріоритет «Різноманітність»).
     *
     * Ціль (гривневий еквівалент, ObjectiveRates; пріоритети множать ваги через PriorityWeights)
     *   min  w_cost·Σ q[o]·price_o
     *      + Σ_i Σ_o l[o]·price_o/size_o·k_shelf          (залишок за ціною купленої пропозиції,
     *                                                     Σ_o l[o] = leftover_i, l[o] ≤ q[o]·size_o)
     *      + 5 ₴·[supply_i > 0] для SHORT  + 4 ₴·max(0, Σ_o [q[o] > 0] − 1)  (додатковий бренд/розмір)
     *      + w_kbzhv·(відхилення ккал за день і тиждень, Б/Ж/В поза коридором)
     *      + w_time·Σ cook  + w_variety·(повтори понад 2, та сама страва два дні поспіль).
     * </pre>
     */
    private SolveContext buildModel(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            boolean enforceBudgetAndFullObjective,
            boolean enforceCalorieCorridor,
            boolean enforceDailyCookTimeLimit,
            Integer repeatLimit
    ) {
        return buildModel(input, slotTypes, recipesByMealType, eligibleRecipes, activeProducts, nutritionByRecipeId,
                enforceBudgetAndFullObjective, enforceCalorieCorridor, enforceDailyCookTimeLimit, repeatLimit,
                false);
    }

    /**
     * @param repeatLimit       базовий жорсткий ліміт повторів однієї страви за тиждень (null — без ліміту);
     *                          для типів прийому їжі з малою кількістю рецептів автоматично піднімається
     * @param costOnlyObjective усі жорсткі обмеження (з бюджетом), але ціль — лише вартість (фаза 1). */
    private SolveContext buildModel(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            boolean enforceBudgetAndFullObjective,
            boolean enforceCalorieCorridor,
            boolean enforceDailyCookTimeLimit,
            Integer repeatLimit,
            boolean costOnlyObjective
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
        // Потреба в дні, коли запас продукту вже непридатний (дні після терміну E): запас їх не покриває
        LinearExprBuilder[] neededAfterExpiryBuilders = new LinearExprBuilder[numProducts];
        int[] pantryUsableDays = new int[numProducts];
        long[] maxPossibleNeed = new long[numProducts];
        for (int i = 0; i < numProducts; i++) {
            neededBuilders[i] = LinearExpr.newBuilder();
            long pantryG = Math.max(0, pantryMap.getOrDefault(activeProducts.get(i).id(), 0));
            pantryUsableDays[i] = input.pantryUsableDays(activeProducts.get(i).id());
            if (pantryG > 0 && pantryUsableDays[i] < DAYS) {
                neededAfterExpiryBuilders[i] = LinearExpr.newBuilder();
            }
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
                            if (neededAfterExpiryBuilders[prodIdx] != null && d >= pantryUsableDays[prodIdx]) {
                                neededAfterExpiryBuilders[prodIdx].addTerm(x[d][s][k], ing.amountG());
                            }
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

        // Offers of each product: real store offers from the input, or one synthetic catalog offer
        List<List<OfferData>> offers = effectiveOffers(input, activeProducts);

        // Decision variables q[i][o] = packages of offer o of product i,
        // q in [0, max(1, ceil(maxPossibleNeed / packageSize) + 1)], and q <= stock of the offer (maxPackages)
        // when the store reported it: never more packages than the branch has;
        // supply[i] = sum_o q[i][o] * packageSize[o] (grams bought)
        IntVar[][] q = new IntVar[numProducts][];
        long[] maxSupply = new long[numProducts];
        long[] maxPackagesTotal = new long[numProducts];
        LinearExpr[] supplyExprs = new LinearExpr[numProducts];
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            List<OfferData> productOffers = offers.get(i);
            q[i] = new IntVar[productOffers.size()];
            LinearExprBuilder supply = LinearExpr.newBuilder();
            for (int o = 0; o < productOffers.size(); o++) {
                int size = productOffers.get(o).packageSizeG();
                long maxPkgs = Math.max(1L, (maxPossibleNeed[i] + size - 1) / size + 1);
                Integer stockPkgs = productOffers.get(o).maxPackages();
                if (stockPkgs != null) {
                    maxPkgs = Math.min(maxPkgs, Math.max(0, stockPkgs));
                }
                q[i][o] = model.newIntVar(0, maxPkgs, "q_" + prod.id() + "_" + o);
                supply.addTerm(q[i][o], size);
                maxSupply[i] += maxPkgs * size;
                maxPackagesTotal[i] += maxPkgs;
            }
            supplyExprs[i] = supply.build();
        }

        LinearExpr[] neededExprs = new LinearExpr[numProducts];
        IntVar[] deficitVars = new IntVar[numProducts];

        // Hard constraint 2: Packaging & Pantry
        // deficit[i] = max(0, needed[i] - pantry[i]); supply[i] >= deficit[i]
        // Запас із терміном E списується лише на страви днів до E включно:
        //   pantryUsed[i] = min(pantry[i], needed_{d<=E}[i])  =>  deficit[i] = max(0, needed[i] - pantry[i], needed_{d>E}[i])
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            long pantryG = Math.max(0, pantryMap.getOrDefault(prod.id(), 0));
            neededExprs[i] = neededBuilders[i].build();
            LinearExpr neededAfterExpiry = neededAfterExpiryBuilders[i] != null ? neededAfterExpiryBuilders[i].build() : null;

            if (!enforceBudgetAndFullObjective) {
                model.addGreaterOrEqual(
                        LinearExpr.newBuilder().add(supplyExprs[i]).add(pantryG).build(),
                        neededExprs[i]);
                if (neededAfterExpiry != null) {
                    model.addGreaterOrEqual(supplyExprs[i], neededAfterExpiry);
                }
            } else {
                long upperDeficit = neededAfterExpiry != null
                        ? maxPossibleNeed[i]
                        : Math.max(0L, maxPossibleNeed[i] - pantryG);
                if (pantryG == 0L) {
                    model.addGreaterOrEqual(supplyExprs[i], neededExprs[i]);
                } else {
                    deficitVars[i] = model.newIntVar(0, upperDeficit, "def_" + prod.id());
                    LinearExpr neededMinusPantry = LinearExpr.newBuilder()
                            .add(neededExprs[i])
                            .add(-pantryG)
                            .build();
                    model.addMaxEquality(
                            deficitVars[i],
                            neededAfterExpiry != null
                                    ? new LinearArgument[]{LinearExpr.constant(0), neededMinusPantry, neededAfterExpiry}
                                    : new LinearArgument[]{LinearExpr.constant(0), neededMinusPantry}
                    );
                    model.addGreaterOrEqual(supplyExprs[i], deficitVars[i]);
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

        // Total cart cost expression in kopiyky: sum over offers q[o] * price[o]
        LinearExprBuilder totalCostBuilder = LinearExpr.newBuilder();
        for (int i = 0; i < numProducts; i++) {
            for (int o = 0; o < q[i].length; o++) {
                totalCostBuilder.addTerm(q[i][o], offers.get(i).get(o).priceKop());
            }
        }
        LinearExpr totalCostKopExpr = totalCostBuilder.build();

        if (!enforceBudgetAndFullObjective) {
            // Diagnostic mode: NO budget constraint, minimize ONLY total cart cost
            model.minimize(totalCostKopExpr);
            return new SolveContext(model, x, slotCandidates, q, offers, activeProducts);
        }

        // Hard constraint 3: Weekly Budget
        long maxWeeklyBudgetKop = input.maxWeeklyBudgetUah()
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        model.addLessOrEqual(totalCostKopExpr, maxWeeklyBudgetKop);

        // Objective in "hryvnia equivalent": every soft criterion is priced as "how many UAH we would pay
        // to avoid it" (rates for neutral priority 3 are in ObjectiveRates, 1 kop = 100 points).
        // User priorities 1..5 scale cost, calorie/macro accuracy, cook time and variety via PriorityWeights
        // (x0.25 .. x4). Leftovers are wasted money and are NOT scaled by priorities. Hard constraints
        // (budget, calorie corridor, daily cook time, packages, pantry, repeat limit) are separate.
        LinearExprBuilder objective = LinearExpr.newBuilder();

        // 1) Cost: 1 UAH = 1 UAH
        long costWeightPerKop = PriorityWeights.scale(ObjectiveRates.POINTS_PER_KOP, input.priorityCost());
        objective.addTerm(totalCostKopExpr, costWeightPerKop);

        // 2) Leftovers = price of the purchased grams that will be thrown away x spoil share
        // (SHORT 1.0, MEDIUM 0.3, LONG 0.05). The price per gram is the one of the BOUGHT offer: the leftover
        // is split into parts l[o] <= q[o] * size[o] and every part is priced by its offer. With one bought
        // offer (typical) this is exactly its price per gram; with several the solver assigns the leftover to
        // the cheaper-per-gram bought offer (a lower bound of the average price per gram, which is nonlinear).
        // Micro-leftovers of SHORT products (<= 50 g and <= 15 % of the purchase) are absorbed into dishes
        // after solving and therefore are not penalized.
        for (int i = 0; i < numProducts; i++) {
            ProductData prod = activeProducts.get(i);
            List<OfferData> productOffers = offers.get(i);
            ShelfLifeCategory shelfLife = effectiveShelfLife(prod);
            long[] wastePerGram = new long[productOffers.size()];
            boolean anyWaste = false;
            for (int o = 0; o < productOffers.size(); o++) {
                OfferData offer = productOffers.get(o);
                wastePerGram[o] = ObjectiveRates.wastePointsPerGram(offer.priceKop(), offer.packageSizeG(), shelfLife);
                anyWaste |= wastePerGram[o] > 0L;
            }

            // 2a) Extra brand / size of the same product: u[o] = offer used, extra >= sum(u) - 1
            if (productOffers.size() > 1) {
                LinearExprBuilder usedOffers = LinearExpr.newBuilder();
                for (int o = 0; o < productOffers.size(); o++) {
                    BoolVar used = model.newBoolVar("useOffer_" + prod.id() + "_" + o);
                    model.addLessOrEqual(q[i][o], LinearExpr.term(used, q[i][o].getDomain().max()));
                    usedOffers.add(used);
                }
                IntVar extraOffers = model.newIntVar(0, productOffers.size() - 1, "extraOffers_" + prod.id());
                model.addGreaterOrEqual(extraOffers, usedOffers.add(-1).build());
                objective.addTerm(extraOffers, ObjectiveRates.EXTRA_OFFER);
            }

            if (!anyWaste) {
                continue;
            }
            LinearExprBuilder leftoverBuilder = LinearExpr.newBuilder().add(supplyExprs[i]);
            if (deficitVars[i] != null) {
                leftoverBuilder.addTerm(deficitVars[i], -1);
            } else {
                leftoverBuilder.addTerm(neededExprs[i], -1);
            }
            LinearExpr leftoverExpr = leftoverBuilder.build();

            if (shelfLife == ShelfLifeCategory.SHORT) {
                long maxLeftover = maxSupply[i];
                IntVar leftoverVar = model.newIntVar(0, maxLeftover, "left_" + prod.id());
                model.addEquality(leftoverVar, leftoverExpr);

                IntVar excessAboveMicro = model.newIntVar(0, maxLeftover, "exMicro_" + prod.id());
                if ("шт".equals(prod.displayUnit())) {
                    // Piece products are never auto-absorbed: every leftover gram counts
                    model.addEquality(excessAboveMicro, leftoverVar);
                } else {
                    // excessAboveMicro >= max(0, leftover - 50, leftover - 0.15 * purchasedGrams)
                    model.addGreaterOrEqual(
                            excessAboveMicro,
                            LinearExpr.newBuilder().add(leftoverVar).add(-50).build()
                    );
                    LinearExprBuilder fifteenPct = LinearExpr.newBuilder().addTerm(leftoverVar, 100);
                    for (int o = 0; o < productOffers.size(); o++) {
                        fifteenPct.addTerm(q[i][o], -15L * productOffers.get(o).packageSizeG());
                    }
                    model.addGreaterOrEqual(LinearExpr.term(excessAboveMicro, 100), fifteenPct.build());
                }
                addWasteByOffer(model, objective, excessAboveMicro, q[i], productOffers, wastePerGram, prod.id());

                // Small consolidation penalty per opened perishable product (ties -> reuse opened packs)
                BoolVar usedPerishable = model.newBoolVar("usedPerish_" + prod.id());
                model.addLessOrEqual(LinearExpr.sum(q[i]), LinearExpr.term(usedPerishable, maxPackagesTotal[i]));
                objective.addTerm(usedPerishable, ObjectiveRates.SHORT_SKU);
            } else if (productOffers.size() == 1) {
                objective.addTerm(leftoverExpr, wastePerGram[0]);
            } else {
                IntVar leftoverVar = model.newIntVar(0, maxSupply[i], "left_" + prod.id());
                model.addEquality(leftoverVar, leftoverExpr);
                addWasteByOffer(model, objective, leftoverVar, q[i], productOffers, wastePerGram, prod.id());
            }
        }

        // 3) Calories & macros (daily and weekly calorie deviation, P/F/C outside the corridor)
        int pMacros = input.priorityMacros();
        long calWeight = PriorityWeights.scale(ObjectiveRates.KCAL_DAY, pMacros);
        long weeklyCalWeight = PriorityWeights.scale(ObjectiveRates.KCAL_WEEK, pMacros);
        long protWeight = PriorityWeights.scale(ObjectiveRates.PROTEIN_G_DAY, pMacros);
        long fatWeight = PriorityWeights.scale(ObjectiveRates.FAT_G_DAY, pMacros);
        long carbsWeight = PriorityWeights.scale(ObjectiveRates.CARBS_G_DAY, pMacros);

        IntVar weeklyCalDev = model.newIntVar(0, 140_000, "weeklyCalDev");
        long targetWeeklyCal = (long) DAYS * input.targetCalories();
        model.addGreaterOrEqual(weeklyCalDev, LinearExpr.newBuilder().add(weeklyCalExpr).add(-targetWeeklyCal).build());
        model.addGreaterOrEqual(weeklyCalDev, LinearExpr.newBuilder().add(targetWeeklyCal).addTerm(weeklyCalExpr, -1).build());
        objective.addTerm(weeklyCalDev, weeklyCalWeight);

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

        // 4) Cook time: 1 min = 0.5 UAH (daily ceiling is a hard constraint)
        long timeWeight = PriorityWeights.scale(ObjectiveRates.COOK_MIN, input.priorityTime());
        for (int d = 0; d < DAYS; d++) {
            objective.addTerm(dayCookTimeExprs[d], timeWeight);
        }

        // 5) Variety: hard weekly repeat limit (VarietyLimits) + soft penalties on top of it:
        // (a) each use of a recipe beyond 2 per week, (b) the same recipe on 2 consecutive days
        long repeatPenalty = PriorityWeights.scale(ObjectiveRates.EXTRA_REPEAT, input.priorityVariety());
        long consecutiveDayPenalty = PriorityWeights.scale(ObjectiveRates.CONSECUTIVE_DAY, input.priorityVariety());
        Map<MealType, Integer> repeatLimitByMealType = repeatLimit != null
                ? repeatLimits(repeatLimit, slotTypes, recipesByMealType)
                : Map.of();
        Map<Long, MealType> mealTypeByRecipeId = new HashMap<>();
        for (RecipeData r : eligibleRecipes) {
            mealTypeByRecipeId.put(r.id(), r.mealType());
        }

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
            Integer hardLimit = repeatLimitByMealType.get(mealTypeByRecipeId.get(entry.getKey()));
            if (hardLimit != null && usageVars.size() > hardLimit) {
                // Hard constraint 4: recipe used at most `limit` times per week
                model.addLessOrEqual(LinearExpr.sum(usageVars.toArray(new BoolVar[0])), hardLimit);
            }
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

        // Фаза 1 двофазного пошуку: ті самі жорсткі обмеження (у т. ч. ліміт повторів), ціль — лише вартість
        model.minimize(costOnlyObjective ? totalCostKopExpr : objective.build());
        return new SolveContext(model, x, slotCandidates, q, offers, activeProducts);
    }

    /**
     * Effective offers of each active product: available store offers from the input with a positive size
     * and price; a product without them is bought by one synthetic catalog offer (products.package_size_g /
     * price_uah).
     */
    static List<List<OfferData>> effectiveOffers(DietOptimizationInput input, List<ProductData> activeProducts) {
        Map<Long, List<OfferData>> byProduct = new HashMap<>();
        if (input.offers() != null) {
            for (OfferData offer : input.offers()) {
                if (offer.productId() != null && offer.packageSizeG() > 0
                        && offer.priceUah() != null && offer.priceUah().signum() > 0) {
                    byProduct.computeIfAbsent(offer.productId(), k -> new ArrayList<>()).add(offer);
                }
            }
        }
        List<List<OfferData>> result = new ArrayList<>(activeProducts.size());
        for (ProductData prod : activeProducts) {
            List<OfferData> real = byProduct.get(prod.id());
            result.add(real == null || real.isEmpty() ? List.of(OfferData.catalogFallback(prod)) : List.copyOf(real));
        }
        return result;
    }

    /**
     * Penalizes {@code wasteGrams} at the price per gram of the bought offers: wasteGrams = sum l[o],
     * l[o] <= q[o] * size[o], penalty sum l[o] * waste[o]. With one offer it is wasteGrams * waste[0].
     */
    private static void addWasteByOffer(CpModel model, LinearExprBuilder objective, IntVar wasteGrams,
                                        IntVar[] q, List<OfferData> productOffers, long[] wastePerGram, Long productId) {
        if (productOffers.size() == 1) {
            objective.addTerm(wasteGrams, wastePerGram[0]);
            return;
        }
        LinearExprBuilder parts = LinearExpr.newBuilder();
        for (int o = 0; o < productOffers.size(); o++) {
            int size = productOffers.get(o).packageSizeG();
            IntVar part = model.newIntVar(0, q[o].getDomain().max() * size, "waste_" + productId + "_" + o);
            model.addLessOrEqual(part, LinearExpr.term(q[o], size));
            parts.add(part);
            objective.addTerm(part, wastePerGram[o]);
        }
        model.addEquality(wasteGrams, parts.build());
    }

    /** Effective hard repeat limit per meal type (auto-relaxed when too few eligible recipes). */
    private static Map<MealType, Integer> repeatLimits(
            int baseLimit,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType
    ) {
        Map<MealType, Integer> limits = new EnumMap<>(MealType.class);
        for (MealType mt : EnumSet.copyOf(slotTypes)) {
            int slotsPerWeek = DAYS * (int) slotTypes.stream().filter(t -> t == mt).count();
            limits.put(mt, VarietyLimits.effectiveLimitForBase(baseLimit, slotsPerWeek, recipesByMealType.get(mt).size()));
        }
        return limits;
    }

    /**
     * Ліміт повторів справді обмежує вибір, якщо хоча б для одного типу прийому їжі ефективний ліміт менший
     * за кількість його слотів на тиждень (інакше одна страва й так могла б стояти в усіх слотах).
     */
    static boolean repeatLimitBinds(int baseLimit, List<MealType> slotTypes,
                                    Map<MealType, List<RecipeData>> recipesByMealType) {
        for (Map.Entry<MealType, Integer> e : repeatLimits(baseLimit, slotTypes, recipesByMealType).entrySet()) {
            int slotsPerWeek = DAYS * (int) slotTypes.stream().filter(t -> t == e.getKey()).count();
            if (e.getValue() < slotsPerWeek) {
                return true;
            }
        }
        return false;
    }

    /** Поступове послаблення: базовий ліміт, ліміт + 1, далі не більше {@link VarietyLimits#MAX_RELAXED_LIMIT}. */
    static List<Integer> relaxationLadder(int baseLimit) {
        LinkedHashSet<Integer> ladder = new LinkedHashSet<>();
        ladder.add(baseLimit);
        ladder.add(baseLimit + 1);
        ladder.add(Math.max(VarietyLimits.MAX_RELAXED_LIMIT, baseLimit + 1));
        return List.copyOf(ladder);
    }

    private DietOptimizationResult extractFeasibleResult(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            SolveContext ctx,
            CpSolver solver,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            List<PlanWarningDto> extraWarnings
    ) {
        record ChosenSlot(int dayOfWeek, MealType mealType, int slotIndex, RecipeData recipe) {}
        List<ChosenSlot> chosenSlots = new ArrayList<>();
        List<PlanWarningDto> warnings = new ArrayList<>(extraWarnings);
        Map<Long, Integer> neededByProductId = new LinkedHashMap<>();
        // Потреба в дні, коли запас продукту ще придатний: лише її покриває запас
        Map<Long, Integer> neededWhilePantryUsable = new HashMap<>();

        BigDecimal totalCal = BigDecimal.ZERO;
        BigDecimal totalProt = BigDecimal.ZERO;
        BigDecimal totalFat = BigDecimal.ZERO;
        BigDecimal totalCarbs = BigDecimal.ZERO;
        BigDecimal totalFiber = BigDecimal.ZERO;
        int totalCookTime = 0;
        Map<Integer, Integer> cookTimeOverByDay = new TreeMap<>();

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
                            if (d < input.pantryUsableDays(ing.productId())) {
                                neededWhilePantryUsable.merge(ing.productId(), ing.amountG(), Integer::sum);
                            }
                        }
                        break;
                    }
                }
            }
            if (dayCookTime > input.maxCookTimeMin()) {
                cookTimeOverByDay.put(d + 1, dayCookTime);
            }
        }
        if (!cookTimeOverByDay.isEmpty()) {
            warnings.add(buildGroupedCookTimeWarning(cookTimeOverByDay, input.maxCookTimeMin()));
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
            int pantryUsed = Math.min(neededWhilePantryUsable.getOrDefault(prod.id(), 0), pantryAvailable);
            int deficit = totalNeeded - pantryUsed;

            // Chosen offers and packages; purchased grams = supply
            List<OfferData> productOffers = ctx.offers.get(i);
            int[] packagesByOffer = new int[productOffers.size()];
            int totalPurchasedGrams = 0;
            for (int o = 0; o < productOffers.size(); o++) {
                packagesByOffer[o] = (int) solver.value(ctx.q[i][o]);
                totalPurchasedGrams += packagesByOffer[o] * productOffers.get(o).packageSizeG();
            }
            if (totalPurchasedGrams < deficit) {
                // Safety net (should not happen: supply >= deficit is a hard constraint)
                OfferData smallest = productOffers.stream()
                        .min(Comparator.comparingInt(OfferData::packageSizeG)).orElseThrow();
                int idx = productOffers.indexOf(smallest);
                packagesByOffer[idx] += (deficit - totalPurchasedGrams + smallest.packageSizeG() - 1) / smallest.packageSizeG();
                totalPurchasedGrams = 0;
                for (int o = 0; o < productOffers.size(); o++) {
                    totalPurchasedGrams += packagesByOffer[o] * productOffers.get(o).packageSizeG();
                }
            }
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

            List<CartOfferLine> offerLines = new ArrayList<>();
            BigDecimal lineCost = BigDecimal.ZERO;
            int packagesToBuy = 0;
            boolean lineStale = false;
            for (int o = 0; o < productOffers.size(); o++) {
                if (packagesByOffer[o] <= 0) {
                    continue;
                }
                OfferData offer = productOffers.get(o);
                BigDecimal offerCost = offer.priceUah()
                        .multiply(BigDecimal.valueOf(packagesByOffer[o]))
                        .setScale(2, RoundingMode.HALF_UP);
                offerLines.add(new CartOfferLine(offer.offerId(), offer.title(), offer.packageSizeG(),
                        offer.priceUah(), offer.oldPriceUah(), offer.isWeighted(), packagesByOffer[o], offerCost,
                        offer.isPriceStale(), offer.isCatalogFallback()));
                lineCost = lineCost.add(offerCost);
                packagesToBuy += packagesByOffer[o];
                lineStale |= offer.isPriceStale();
            }
            totalCartCost = totalCartCost.add(lineCost);

            cartLines.add(new CartLine(
                    prod.id(),
                    packagesToBuy,
                    totalNeeded,
                    pantryUsed,
                    leftover,
                    lineCost.setScale(2, RoundingMode.HALF_UP),
                    lineStale,
                    shelfLife == ShelfLifeCategory.SHORT,
                    shelfLife,
                    totalPurchasedGrams,
                    List.copyOf(offerLines)
            ));

            if (lineStale && packagesToBuy > 0) {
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
                false, enforceCalorieCorridor, enforceDailyCookTimeLimit, null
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
            for (int o = 0; o < diag.q[i].length; o++) {
                minCostKop += diagSolver.value(diag.q[i][o]) * diag.offers.get(i).get(o).priceKop();
            }
        }
        return Optional.of(BigDecimal.valueOf(minCostKop).movePointLeft(2).setScale(2, RoundingMode.HALF_UP));
    }

    private InfeasibilityReportDto diagnoseInfeasibility(
            DietOptimizationInput input,
            List<MealType> slotTypes,
            Map<MealType, List<RecipeData>> recipesByMealType,
            List<RecipeData> eligibleRecipes,
            List<ProductData> activeProducts,
            Map<Long, RecipeNutrition> nutritionByRecipeId,
            Long provenMinCostKop
    ) {
        BigDecimal userBudget = input.maxWeeklyBudgetUah().setScale(2, RoundingMode.HALF_UP);
        List<String> secondaryFactors = collectSecondaryFactors(input);
        List<String> suggestions = new ArrayList<>();

        // 1. Доведено (CP-SAT OPTIMAL): найдешевший тиждень із коридором калорій і лімітом часу, але без ліміту
        // повторів і без урахування КБЖВ, дорожчий за бюджет. Це нижня межа: реальний мінімум ще вищий.
        if (provenMinCostKop != null) {
            BigDecimal minCost = kopToUah(provenMinCostKop);
            BigDecimal suggestedBudget = InfeasibilityReportDto.suggestedBudget(minCost);
            String primaryReason = String.format(
                    "Тижневого бюджету %s ₴ недостатньо: навіть найдешевший тиждень на %d ккал/день у межах ліміту готування (%d хв/день) коштує %s ₴. Це нижня межа без урахування КБЖВ і ліміту повторів; реальний план дорожчий.",
                    userBudget, input.targetCalories(), input.maxCookTimeMin(), minCost
            );
            suggestions.add(String.format(
                    "Збільште тижневий бюджет: щонайменше понад %s ₴, рекомендовано %s ₴ для балансу КБЖВ і різноманітності.",
                    minCost, suggestedBudget
            ));
            addContextualSuggestions(input, suggestions);
            return new InfeasibilityReportDto(primaryReason, minCost, userBudget, secondaryFactors, suggestions);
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
                            "Денний ліміт часу готування (%d хв/день) та бюджет (%s ₴) занадто жорсткі для цілі %d ккал/день. Без обмеження часу мінімальний бюджет: %s ₴.",
                            input.maxCookTimeMin(), userBudget, input.targetCalories(), estimatedMinBudget
                    )
                    : String.format(
                            "Денного ліміту часу готування (%d хв/день) недостатньо, щоб скласти меню на %d ккал/день із поточними фільтрами.",
                            input.maxCookTimeMin(), input.targetCalories()
                    );
            suggestions.add("Збільште ліміт «Час готування на день» (наприклад, до 45-60 хв/день) або дозвольте «Готову їжу» та «Напівфабрикати».");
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
        suggestions.add("Змініть кількість прийомів їжі на день (3-5) або скоригуйте цільову калорійність.");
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
            suggestions.add("Дозвольте тип «Приготування з нуля»: домашні страви зазвичай помітно дешевші.");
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

    /**
     * Одне попередження про час на весь тиждень замість окремого на кожен день:
     * «Час готування перевищує ліміт 45 хв/день: дні 1, 4, 5, 7 (62, 50, 55, 48 хв).»
     * {@code dayOfWeek} задано лише коли день один.
     */
    public static PlanWarningDto buildGroupedCookTimeWarning(Map<Integer, Integer> minutesByDay, int limitMin) {
        List<Integer> days = new ArrayList<>(new TreeMap<>(minutesByDay).keySet());
        String dayList = days.stream().map(String::valueOf).collect(Collectors.joining(", "));
        String minutes = days.stream().map(d -> String.valueOf(minutesByDay.get(d))).collect(Collectors.joining(", "));
        String msg = String.format("Час готування перевищує ліміт %d хв/день: %s %s (%s хв).",
                limitMin, days.size() == 1 ? "день" : "дні", dayList, minutes);
        return new PlanWarningDto("COOK_TIME_EXCEEDED", msg, days.size() == 1 ? days.get(0) : null, null, null);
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
            IntVar[][] q,
            List<List<OfferData>> offers,
            List<ProductData> activeProducts
    ) {}
}

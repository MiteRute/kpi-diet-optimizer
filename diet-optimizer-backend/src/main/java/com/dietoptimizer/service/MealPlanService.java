package com.dietoptimizer.service;

import com.dietoptimizer.config.ApiException;
import com.dietoptimizer.dto.plan.*;
import com.dietoptimizer.dto.plan.SwapPreviewResponse.DailyMacrosDto;
import com.dietoptimizer.model.*;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.OfferData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.CartOfferLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import com.dietoptimizer.optimization.DietOptimizationSolver;
import com.dietoptimizer.optimization.NutritionCalculator;
import com.dietoptimizer.optimization.OfferSelector;
import com.dietoptimizer.optimization.OfferSelector.Pick;
import com.dietoptimizer.optimization.OfferSelector.Selection;
import com.dietoptimizer.price.PriceProvider;
import com.dietoptimizer.price.ProductOfferSyncService;
import com.dietoptimizer.price.ProductOfferSyncService.OfferSyncResult;
import com.dietoptimizer.repository.*;
import com.dietoptimizer.service.CatalogService.MacroTotals;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class MealPlanService {

    private static final int DAYS = 7;
    /**
     * Залишок менше 20 г (20 мл) у запаси не пишемо: це здебільшого крок вагового товару (морква 90 г
     * купується як 2 × 50 г і лишає 10 г) або дрібниця, яку ніхто не облікує. У кошику «залишок» лишається.
     */
    static final int MIN_PANTRY_LEFTOVER_G = 20;

    /**
     * «Ціни змінилися: було 2321.00 ₴, стало 2867.33 ₴, понад ліміт 2500.00 ₴ (найбільші зміни: …, зі знаком).
     * Перерахувати меню тижня в межах бюджету? Ручні заміни страв буде скинуто.»
     */
    static String replanProposal(BigDecimal before, BigDecimal afterSync, BigDecimal budget, String topDeltas) {
        return String.format("Ціни змінилися: було %s ₴, стало %s ₴, понад ліміт %s ₴%s. "
                        + "Перерахувати меню тижня в межах бюджету? Ручні заміни страв буде скинуто.",
                before, afterSync, budget,
                topDeltas == null || topDeltas.isEmpty() ? "" : " (найбільші зміни: " + topDeltas + ")");
    }

    /** Віртуальні потоки для синхронізації Сільпо з обмеженням часу під час генерації плану. */
    private static final ExecutorService SYNC_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private static final Comparator<ShoppingCartItemResponse> CART_ITEM_RESPONSE_COMPARATOR =
            Comparator.comparingInt((ShoppingCartItemResponse item) -> shelfLifeSortOrder(item.shelfLifeCategory()))
                    .thenComparing(ShoppingCartItemResponse::productName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(ShoppingCartItemResponse::productId);

    private static int shelfLifeSortOrder(ShelfLifeCategory category) {
        if (category == null) return 0;
        return switch (category) {
            case SHORT -> 0;
            case MEDIUM -> 1;
            case LONG -> 2;
        };
    }

    private static ShelfLifeCategory effectiveShelfLife(Product product) {
        return PantryShelfLife.category(product);
    }

    private final MealPlanRepository mealPlanRepository;
    private final MealPlanItemRepository mealPlanItemRepository;
    private final NutritionProfileRepository profileRepository;
    private final PantryItemRepository pantryItemRepository;
    private final ProductRepository productRepository;
    private final RecipeRepository recipeRepository;
    private final UserRepository userRepository;
    private final DietOptimizationSolver solver;
    private final PriceProvider priceProvider;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;
    private final ProductOfferRepository productOfferRepository;
    private final ProductOfferSyncService offerSyncService;
    private final PantryMovementRepository pantryMovementRepository;

    /** Код відмови: план позначено «Я купив(ла)», меню змінювати не можна. */
    public static final String ERROR_CODE_PLAN_PURCHASED = "PLAN_PURCHASED";
    /** Код відмови: пізніший куплений тиждень використав залишки цього плану. */
    public static final String ERROR_CODE_LATER_WEEK_PURCHASED = "LATER_WEEK_PURCHASED";
    public static final String LATER_WEEK_PURCHASED_MESSAGE = "Спочатку зніміть позначку з наступних тижнів";
    /** Попередження плану: кошик перераховано за зміненими запасами (було X ₴, стало Y ₴). */
    public static final String PANTRY_RECALCULATED = "PANTRY_RECALCULATED";
    /** Код відмови: тиждень у минулому або далі ніж на два тижні вперед. */
    public static final String ERROR_CODE_WEEK_OUT_OF_RANGE = "WEEK_OUT_OF_RANGE";
    public static final String PLAN_PURCHASED_MESSAGE = "Зніміть позначку «Я купив(ла)», щоб змінити меню";

    /** Тиждень, позначений «Я купив(ла)», не перескладається: спершу треба зняти позначку (409). */
    @Transactional
    public MealPlanResponse generatePlan(Long userId, LocalDate requestedStartDate) {
        return doGeneratePlan(userId, requestedStartDate, true);
    }

    /** Заміна страв і перескладання купленого плану заборонені: запаси вже змінено за цим меню. */
    private static void requireNotPurchased(MealPlan plan) {
        if (plan.getPurchasedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, ERROR_CODE_PLAN_PURCHASED, PLAN_PURCHASED_MESSAGE,
                    Map.of("planId", plan.getId(), "startDate", String.valueOf(plan.getStartDate())));
        }
    }

    /**
     * @param syncOffers false: не синхронізувати пропозиції (перерахунок після «Оновити ціни»
     *                   іде на щойно оновлених пропозиціях)
     */
    private MealPlanResponse doGeneratePlan(Long userId, LocalDate requestedStartDate, boolean syncOffers) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
        // Plan week is always Monday..Sunday (PlanWeek): requested date -> its Monday, no date -> default rule
        LocalDate today = LocalDate.now(PlanWeek.PLAN_ZONE);
        LocalDate startDate = PlanWeek.resolveStart(requestedStartDate, today);
        if (!PlanWeek.isAllowedStart(startDate, today)) {
            // Минулі тижні лише для перегляду; далі ніж на два тижні вперед ціни й запаси ще невідомі
            throw new ApiException(HttpStatus.BAD_REQUEST, ERROR_CODE_WEEK_OUT_OF_RANGE,
                    "Меню можна скласти на поточний тиждень або до двох тижнів уперед",
                    Map.of("startDate", startDate.toString(),
                            "minStartDate", PlanWeek.minStart(today).toString(),
                            "maxStartDate", PlanWeek.maxStart(today).toString()));
        }
        // Перевіряємо до решателя: куплений тиждень не перескладається
        mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(existing -> existing.getPurchasedAt() != null
                        && existing.getStatus() != PlanStatus.INFEASIBLE
                        && PlanWeek.sameWeek(existing.getStartDate(), startDate))
                .findFirst()
                .ifPresent(MealPlanService::requireNotPurchased);
        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Спочатку необхідно налаштувати профіль харчування"));

        List<Product> products = productRepository.findAllByOrderByIdAsc();
        if (syncOffers) {
            syncOffersWithinBudget(products);
        }
        OfferCatalog offerCatalog = loadOffers(products);
        List<Recipe> recipes = recipeRepository.findAllWithIngredients();
        // Прострочені запаси (PantryShelfLife) у розрахунок не йдуть
        LocalDateTime pantryNow = LocalDateTime.now();
        List<PantryItem> pantryItems = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .filter(pi -> !PantryShelfLife.isExpired(pi, pantryNow))
                .toList();

        Map<Long, Product> productById = products.stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, Recipe> recipeById = recipes.stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity()));
        PantryStock pantry = PantryStock.of(pantryItems, startDate);

        DietOptimizationInput input = buildSolverInput(profile, products, offerCatalog, recipes, pantry);
        logSolverInput(userId, input, pantryItems.size());

        DietOptimizationResult result = solver.solve(input);

        if (result.status() == PlanStatus.INFEASIBLE) {
            InfeasibilityReportDto report = result.infeasibilityReport();
            if (result.cheapestWeek() != null && report != null) {
                // «Бюджет замалий»: найдешевший тиждень уже знайдено, зберігаємо його прихованим (INFEASIBLE не
                // показується в списках і видаляється наступною генерацією), щоб «Взяти найдешевший тиждень»
                // не запускало решатель знову
                List<MealPlan> staleCandidates = mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                        .filter(existing -> existing.getStatus() == PlanStatus.INFEASIBLE)
                        .toList();
                if (!staleCandidates.isEmpty()) {
                    mealPlanRepository.deleteAll(staleCandidates);
                    mealPlanRepository.flush();
                }
                MealPlan candidate = mealPlanRepository.save(buildPlan(user, startDate, profile, result.cheapestWeek(),
                        PlanStatus.INFEASIBLE, offerCatalog, productById, recipeById));
                report = report.withCheapestPlanId(candidate.getId());
            }
            return new MealPlanResponse(
                    null,
                    startDate,
                    PlanStatus.INFEASIBLE,
                    BigDecimal.ZERO,
                    profile.getMaxWeeklyBudgetUah(),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    0,
                    List.of(),
                    report,
                    List.of(),
                    List.of(),
                    List.of(),
                    null,
                    null,
                    offerSyncService.priceSourceLabel(),
                    false
            );
        }

        // Replace only the user's plans of the same week (same Monday; legacy plans that started mid-week
        // count by their Monday) plus stale INFEASIBLE entries, preserving plans of all other weeks
        List<MealPlan> plansToReplace = mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(existing -> existing.getStatus() == PlanStatus.INFEASIBLE
                        || PlanWeek.sameWeek(existing.getStartDate(), startDate))
                .toList();
        if (!plansToReplace.isEmpty()) {
            mealPlanRepository.deleteAll(plansToReplace);
            mealPlanRepository.flush();
        }

        MealPlan saved = mealPlanRepository.save(
                buildPlan(user, startDate, profile, result, PlanStatus.FEASIBLE, offerCatalog, productById, recipeById));
        return toPlanResponse(saved, null);
    }

    /** Сутність плану з результату решателя: страви, кошик і вибрані пропозиції. */
    private MealPlan buildPlan(User user, LocalDate startDate, NutritionProfile profile, DietOptimizationResult result,
                               PlanStatus status, OfferCatalog offerCatalog, Map<Long, Product> productById,
                               Map<Long, Recipe> recipeById) {
        MealPlan plan = MealPlan.builder()
                .user(user)
                .startDate(startDate)
                .totalCostUah(result.totalCostUah())
                .budgetLimitUah(profile.getMaxWeeklyBudgetUah())
                .avgCalories(result.avgCalories())
                .avgProtein(result.avgProtein())
                .avgFat(result.avgFat())
                .avgCarbs(result.avgCarbs())
                .totalCookTimeMin(result.totalCookTimeMin())
                .status(status)
                .warningsJson(serializeWarnings(result.warnings()))
                .build();

        for (SelectedMeal meal : result.selectedMeals()) {
            plan.getItems().add(MealPlanItem.builder()
                    .plan(plan)
                    .dayOfWeek(meal.dayOfWeek())
                    .mealType(meal.mealType())
                    .slotIndex(meal.slotIndex())
                    .recipe(recipeById.get(meal.recipeId()))
                    .adjustmentsJson(serializeAdjustments(meal.ingredientAdjustments()))
                    .build());
        }

        for (CartLine line : result.cartLines()) {
            ShoppingCartItem cartItem = ShoppingCartItem.builder()
                    .plan(plan)
                    .product(productById.get(line.productId()))
                    .packagesToBuy(line.packagesToBuy())
                    .totalNeededG(line.totalNeededG())
                    .pantryUsedG(line.pantryUsedG())
                    .leftoverG(line.leftoverG())
                    .totalCostUah(line.totalCostUah())
                    .isPriceStale(line.isPriceStale())
                    .build();
            for (CartOfferLine offerLine : line.offers()) {
                cartItem.getOfferLines().add(ShoppingCartOfferLine.builder()
                        .cartItem(cartItem)
                        .offer(offerLine.offerId() != null ? offerCatalog.entities().get(offerLine.offerId()) : null)
                        .title(offerLine.title())
                        .packageSizeG(offerLine.packageSizeG())
                        .unitPriceUah(offerLine.unitPriceUah())
                        .oldPriceUah(offerLine.oldPriceUah())
                        .isWeighted(offerLine.isWeighted())
                        .packagesToBuy(offerLine.packagesToBuy())
                        .totalCostUah(offerLine.totalCostUah())
                        .isPriceStale(offerLine.isPriceStale())
                        .build());
            }
            plan.getCartItems().add(cartItem);
        }
        plan.syncTotalWithCart();

        return plan;
    }

    static final String CHEAPEST_GONE_MESSAGE = "Найдешевший тиждень уже недоступний, складіть меню ще раз";

    /**
     * «Взяти найдешевший тиждень»: прихований план, збережений разом із «Бюджет замалий», стає планом тижня
     * з попередженням BUDGET_EXCEEDED. Інші плани цього тижня замінюються, як при генерації; куплений тиждень
     * не замінюється (409 PLAN_PURCHASED).
     */
    @Transactional
    public MealPlanResponse acceptCheapest(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        if (plan.getStatus() != PlanStatus.INFEASIBLE || plan.getItems().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, CHEAPEST_GONE_MESSAGE);
        }
        List<MealPlan> others = mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(existing -> !Objects.equals(existing.getId(), plan.getId()))
                .toList();
        others.stream()
                .filter(existing -> existing.getPurchasedAt() != null && existing.getStatus() != PlanStatus.INFEASIBLE
                        && PlanWeek.sameWeek(existing.getStartDate(), plan.getStartDate()))
                .findFirst()
                .ifPresent(MealPlanService::requireNotPurchased);
        List<MealPlan> toReplace = others.stream()
                .filter(existing -> existing.getStatus() == PlanStatus.INFEASIBLE
                        || PlanWeek.sameWeek(existing.getStartDate(), plan.getStartDate()))
                .toList();
        if (!toReplace.isEmpty()) {
            mealPlanRepository.deleteAll(toReplace);
            mealPlanRepository.flush();
        }
        plan.setStatus(PlanStatus.FEASIBLE);
        plan.setAcceptedOverBudget(true);
        MealPlan saved = mealPlanRepository.save(plan);
        log.info("User {} took the cheapest week over budget [plan={}, cost={}]", userId, saved.getId(), saved.getTotalCostUah());
        return toPlanResponse(saved, null);
    }

    @Transactional(readOnly = true)
    public List<MealPlanSummaryResponse> listPlans(Long userId) {
        return mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(userId, PlanStatus.INFEASIBLE).stream()
                .map(p -> new MealPlanSummaryResponse(
                        p.getId(),
                        p.getStartDate(),
                        p.getStatus(),
                        p.cartTotalUah(),
                        p.getAvgCalories(),
                        p.getAvgProtein(),
                        p.getAvgFat(),
                        p.getAvgCarbs(),
                        p.getTotalCookTimeMin(),
                        p.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public MealPlanResponse getPlan(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        syncCartWithPantry(userId, plan);
        return toPlanResponse(plan, null);
    }

    /**
     * План тижня, до якого належить дата: спершу позначений «Я купив(ла)», інакше найновіший.
     * Порожньо, якщо на тиждень плану немає (Android показує «Скласти меню на цю неділю»).
     */
    @Transactional
    public Optional<MealPlanResponse> getPlanForWeek(Long userId, LocalDate anyDayOfWeek) {
        LocalDate monday = PlanWeek.mondayOf(anyDayOfWeek);
        List<MealPlan> weekPlans = mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(userId, PlanStatus.INFEASIBLE)
                .stream()
                .filter(p -> PlanWeek.sameWeek(p.getStartDate(), monday))
                .toList();
        return weekPlans.stream().filter(p -> p.getPurchasedAt() != null).findFirst()
                .or(() -> weekPlans.stream().findFirst())
                .map(p -> {
                    syncCartWithPantry(userId, p);
                    return toPlanResponse(p, null);
                });
    }

    @Transactional(readOnly = true)
    public List<MealPlanResponse> getAllPlansForExport(Long userId) {
        return mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(userId, PlanStatus.INFEASIBLE).stream()
                .map(plan -> toPlanResponse(plan, null))
                .toList();
    }

    @Transactional
    public void deletePlan(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        boolean purchased = plan.getPurchasedAt() != null;
        if (purchased) {
            requireNoLaterPurchaseUsingLeftovers(userId, plan);
            // Спершу повертаємо запаси за журналом, щоб видалення плану не лишило списаних грамів
            revertPurchaseKeepingLaterOnes(userId, plan);
        }
        mealPlanRepository.delete(plan);
        if (purchased) {
            mealPlanRepository.flush();
            syncCartsWithPantry(userId);
        }
    }

    @Transactional(readOnly = true)
    public SwapPreviewResponse previewSwap(Long userId, Long planId, Long itemId, Long newRecipeId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        requireNotPurchased(plan);
        MealPlanItem targetItem = mealPlanItemRepository.findByIdAndPlanId(itemId, plan.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Позицію плану харчування не знайдено"));
        Recipe newRecipe = recipeRepository.findByIdWithIngredients(newRecipeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Рецепт не знайдено: " + newRecipeId));

        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);
        PantryStock pantryMap = loadPantry(userId, plan.getStartDate());

        int day = targetItem.getDayOfWeek();
        Recipe currentRecipe = targetItem.getRecipe();

        DailyMacrosDto currentDayMacros = computeDayMacros(plan.getItems(), day, null, null);
        DailyMacrosDto newDayMacros = computeDayMacros(plan.getItems(), day, targetItem.getId(), newRecipe);
        DailyMacrosDto deltaDayMacros = new DailyMacrosDto(
                newDayMacros.calories().subtract(currentDayMacros.calories()).setScale(2, RoundingMode.HALF_UP),
                newDayMacros.protein().subtract(currentDayMacros.protein()).setScale(2, RoundingMode.HALF_UP),
                newDayMacros.fat().subtract(currentDayMacros.fat()).setScale(2, RoundingMode.HALF_UP),
                newDayMacros.carbs().subtract(currentDayMacros.carbs()).setScale(2, RoundingMode.HALF_UP)
        );

        CartCalculation currentCart = recalculateCart(plan.getItems(), null, null, pantryMap);
        CartCalculation projectedCart = recalculateCart(plan.getItems(), targetItem.getId(), newRecipe, pantryMap);

        BigDecimal deltaWeeklyCost = projectedCart.totalCostUah()
                .subtract(currentCart.totalCostUah())
                .setScale(2, RoundingMode.HALF_UP);
        int deltaLeftover = projectedCart.totalLeftoverG() - currentCart.totalLeftoverG();
        int perishableDelta = projectedCart.perishableLeftoverG() - currentCart.perishableLeftoverG();
        boolean exceedsBudget = profile != null
                && projectedCart.totalCostUah().compareTo(profile.getMaxWeeklyBudgetUah()) > 0;

        List<ShoppingCartItemResponse> projectedCartResponses = projectedCart.items().stream()
                .map(c -> toCartItemResponse(toCartItem(null, c, projectedCart.offerEntities())))
                .sorted(CART_ITEM_RESPONSE_COMPARATOR)
                .toList();

        List<PlanWarningDto> violations = new ArrayList<>();
        if (profile != null) {
            PlanChecks.dayCalories(day, newDayMacros.calories().doubleValue(), profile.getTargetCalories())
                    .ifPresent(violations::add);
            int newDayCookTime = plan.getItems().stream()
                    .filter(i -> i.getDayOfWeek() == day)
                    .mapToInt(i -> (i.getId() != null && i.getId().equals(targetItem.getId()) ? newRecipe : i.getRecipe())
                            .getCookTimeMin())
                    .sum();
            PlanChecks.dayCookTime(day, newDayCookTime, profile.getMaxCookTimeMin()).ifPresent(violations::add);
            if (!newRecipe.getId().equals(currentRecipe.getId())) {
                long newRecipeCount = plan.getItems().stream()
                        .filter(i -> i.getId() == null || !i.getId().equals(targetItem.getId()))
                        .filter(i -> i.getRecipe().getId().equals(newRecipe.getId()))
                        .count() + 1;
                int limit = PlanChecks.repeatLimit(profile.getPriorityVariety(), deserializeWarnings(plan.getWarningsJson()));
                PlanChecks.recipeRepeats(newRecipe.getId(), newRecipe.getName(), (int) newRecipeCount, limit)
                        .ifPresent(violations::add);
            }
        }

        return new SwapPreviewResponse(
                targetItem.getId(),
                day,
                currentRecipe.getId(),
                currentRecipe.getName(),
                newRecipe.getId(),
                newRecipe.getName(),
                currentDayMacros,
                newDayMacros,
                deltaDayMacros,
                currentCart.totalCostUah(),
                projectedCart.totalCostUah(),
                deltaWeeklyCost,
                currentCart.totalLeftoverG(),
                projectedCart.totalLeftoverG(),
                deltaLeftover,
                projectedCart.perishableLeftoverG(),
                perishableDelta,
                exceedsBudget,
                projectedCartResponses,
                violations
        );
    }

    @Transactional
    public MealPlanResponse confirmSwap(Long userId, Long planId, Long itemId, Long newRecipeId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        requireNotPurchased(plan);
        MealPlanItem targetItem = mealPlanItemRepository.findByIdAndPlanId(itemId, plan.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Позицію плану харчування не знайдено"));
        Recipe newRecipe = recipeRepository.findByIdWithIngredients(newRecipeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Рецепт не знайдено: " + newRecipeId));

        targetItem.setRecipe(newRecipe);
        targetItem.setAdjustmentsJson(null);

        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);
        PantryStock pantryMap = loadPantry(userId, plan.getStartDate());

        // Recalculate macros & cook time across all 7 days
        BigDecimal totalCal = BigDecimal.ZERO;
        BigDecimal totalProt = BigDecimal.ZERO;
        BigDecimal totalFat = BigDecimal.ZERO;
        BigDecimal totalCarbs = BigDecimal.ZERO;
        int totalCookTime = 0;
        Map<Integer, Integer> cookTimeByDay = new TreeMap<>();
        List<PlanWarningDto> warnings = new ArrayList<>();

        for (MealPlanItem item : plan.getItems()) {
            Recipe r = item.getRecipe();
            Map<Long, Integer> adj = deserializeAdjustments(item.getAdjustmentsJson());
            MacroTotals macros = catalogService.computeRecipeMacros(r, adj);
            totalCal = totalCal.add(macros.calories());
            totalProt = totalProt.add(macros.protein());
            totalFat = totalFat.add(macros.fat());
            totalCarbs = totalCarbs.add(macros.carbs());
            totalCookTime += r.getCookTimeMin();
            cookTimeByDay.merge(item.getDayOfWeek(), r.getCookTimeMin(), Integer::sum);
        }

        List<PlanWarningDto> previousWarnings = deserializeWarnings(plan.getWarningsJson());
        // План складено з послабленим лімітом повторів: це лишається правдою й після заміни
        previousWarnings.stream().filter(w -> "VARIETY_RELAXED".equals(w.code())).forEach(warnings::add);
        if (profile != null) {
            Map<Long, Integer> repeats = new LinkedHashMap<>();
            Map<Long, String> recipeNames = new HashMap<>();
            for (MealPlanItem item : plan.getItems()) {
                repeats.merge(item.getRecipe().getId(), 1, Integer::sum);
                recipeNames.put(item.getRecipe().getId(), item.getRecipe().getName());
            }
            warnings.addAll(PlanChecks.varietyExceeded(recipeNames, repeats,
                    PlanChecks.repeatLimit(profile.getPriorityVariety(), previousWarnings)));
            PlanChecks.weeklyCalories(totalCal.doubleValue() / DAYS, profile.getTargetCalories())
                    .ifPresent(warnings::add);
            Map<Integer, Integer> cookTimeOverByDay = new TreeMap<>();
            cookTimeByDay.forEach((day, minutes) -> {
                if (minutes > profile.getMaxCookTimeMin()) {
                    cookTimeOverByDay.put(day, minutes);
                }
            });
            if (!cookTimeOverByDay.isEmpty()) {
                // Одне попередження на тиждень: «… дні 1, 4, 5, 7 (62, 50, 55, 48 хв)»
                warnings.add(DietOptimizationSolver.buildGroupedCookTimeWarning(
                        cookTimeOverByDay, profile.getMaxCookTimeMin()));
            }
        }

        // Recalculate shopping cart packages, pantry usage, leftovers, and cost
        CartCalculation recalculated = recalculateCart(plan.getItems(), null, null, pantryMap);
        plan.getCartItems().clear();
        List<String> staleProductNames = new ArrayList<>();
        for (CalculatedCartLine line : recalculated.items()) {
            plan.getCartItems().add(toCartItem(plan, line, recalculated.offerEntities()));

            if (line.isPriceStale() && line.packagesToBuy() > 0) {
                staleProductNames.add(line.product().getName());
            }
        }
        if (!staleProductNames.isEmpty()) {
            warnings.add(DietOptimizationSolver.buildConsolidatedStalePriceWarning(staleProductNames));
        }

        if (profile != null && recalculated.totalCostUah().compareTo(profile.getMaxWeeklyBudgetUah()) > 0) {
            warnings.add(new PlanWarningDto(
                    "BUDGET_EXCEEDED",
                    String.format("Оновлена вартість кошика (%s ₴) перевищує тижневий бюджет (%s ₴).",
                            recalculated.totalCostUah(), profile.getMaxWeeklyBudgetUah()),
                    null,
                    null,
                    null
            ));
        }

        BigDecimal daysBd = BigDecimal.valueOf(DAYS);
        plan.syncTotalWithCart();
        plan.setAvgCalories(totalCal.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setAvgProtein(totalProt.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setAvgFat(totalFat.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setAvgCarbs(totalCarbs.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setTotalCookTimeMin(totalCookTime);
        plan.setWarningsJson(serializeWarnings(warnings));

        MealPlan saved = mealPlanRepository.save(plan);
        return toPlanResponse(saved, null);
    }

    /**
     * «Оновити ціни»: синхронізує пропозиції продуктів кошика й заново підбирає упаковки ({@link OfferSelector})
     * для тих самих потреб: меню не змінюється. Якщо нова вартість перевищує бюджет, меню <b>не</b>
     * перераховується мовчки: кошик оновлюється, додається BUDGET_EXCEEDED, а у відповіді
     * {@code replanProposed=true} і текст із цифрами: користувач сам вирішує ({@link #replanWeek}).
     * Для купленого плану ({@code purchased_at}) оновлюються лише ціни, які показуємо, для тих самих
     * збережених упаковок; план, кошик і сума в БД не змінюються.
     */
    @Transactional
    public RefreshPricesResponse refreshCartPrices(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);

        BigDecimal previousTotal = plan.cartTotalUah();
        List<Product> cartProducts = plan.getCartItems().stream()
                .map(ShoppingCartItem::getProduct)
                .distinct()
                .toList();

        OfferSyncResult refreshResult = offerSyncService.syncOffers(cartProducts);
        OfferCatalog offerCatalog = loadOffers(cartProducts);
        if (plan.getPurchasedAt() != null) {
            return refreshPurchasedPrices(plan, profile, refreshResult, offerCatalog);
        }

        // «З запасів»: за поточними запасами (запаси могли змінитися після складання плану)
        Map<Long, Integer> pantryUse = pantryUseFor(plan.getItems(), null, null, loadPantry(userId, plan.getStartDate()));
        boolean pantryChanged = false;
        // Спершу лише рахуємо новий підбір, план змінюємо після перевірки бюджету
        Map<ShoppingCartItem, CalculatedCartLine> newLines = new LinkedHashMap<>();
        BigDecimal newTotal = BigDecimal.ZERO;
        List<String> packageChanges = new ArrayList<>();
        Map<String, BigDecimal> deltaByProduct = new LinkedHashMap<>();
        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            Product product = cartItem.getProduct();
            int needed = cartItem.getTotalNeededG() != null ? cartItem.getTotalNeededG() : 0;
            int storedPantryUsed = cartItem.getPantryUsedG() != null ? cartItem.getPantryUsedG() : 0;
            int pantryUsed = plan.getItems().isEmpty() ? storedPantryUsed : pantryUse.getOrDefault(product.getId(), 0);
            pantryChanged |= pantryUsed != storedPantryUsed;
            CalculatedCartLine line = calculateLine(product, needed, pantryUsed, offerCatalog);
            newLines.put(cartItem, line);
            newTotal = newTotal.add(line.totalCostUah());
            BigDecimal costBefore = cartItem.getTotalCostUah() != null ? cartItem.getTotalCostUah() : BigDecimal.ZERO;
            deltaByProduct.merge(product.getName(), line.totalCostUah().subtract(costBefore), BigDecimal::add);

            String before = describePackages(storedOfferLines(cartItem));
            String after = describePackages(line.picks().stream()
                    .map(pick -> new PackageCount(pick.offer().packageSizeG(), pick.packages()))
                    .toList());
            if (!before.equals(after)) {
                packageChanges.add(product.getName() + ": " + before + " → " + after);
            }
        }
        newTotal = newTotal.setScale(2, RoundingMode.HALF_UP);

        BigDecimal maxBudget = profile != null ? profile.getMaxWeeklyBudgetUah() : null;
        boolean exceedsBudget = maxBudget != null && newTotal.compareTo(maxBudget) > 0;
        // Було = стало: ні підсумок, ні ціни, ні упаковки не змінилися. Діалог «Перерахувати меню?» не потрібен,
        // червоний банер з «Перерахувати» лишається
        boolean unchanged = previousTotal.compareTo(newTotal) == 0 && packageChanges.isEmpty()
                && deltaByProduct.values().stream().allMatch(d -> d.signum() == 0);
        String topDeltas = deltaByProduct.entrySet().stream()
                .filter(e -> e.getValue().signum() != 0)
                // Найбільші зміни за модулем, зі знаком: і подорожчання, і здешевлення
                .sorted(Comparator.comparing((Map.Entry<String, BigDecimal> e) -> e.getValue().abs()).reversed())
                .limit(5)
                .map(e -> e.getKey() + " " + (e.getValue().signum() > 0 ? "+" : "") + e.getValue().setScale(2, RoundingMode.HALF_UP) + " ₴")
                .collect(Collectors.joining(", "));
        log.info("Refresh prices [plan={}]: before sync {} UAH, after sync on the same menu {} UAH (budget {} UAH, {}); "
                        + "package changes: {}; biggest changes: {}",
                plan.getId(), previousTotal, newTotal, maxBudget, refreshResult.note(), packageChanges.size(),
                topDeltas.isEmpty() ? "none" : topDeltas);

        if (exceedsBudget && !plan.isAcceptedOverBudget()) {
            log.info("Refresh prices [plan={}]: before sync {} UAH -> after sync {} UAH > budget {} UAH -> "
                    + "replan proposed to the user (menu unchanged)", plan.getId(), previousTotal, newTotal, maxBudget);
        }

        boolean hasStaleItems = false;
        for (Map.Entry<ShoppingCartItem, CalculatedCartLine> e : newLines.entrySet()) {
            applyLine(e.getKey(), e.getValue(), offerCatalog.entities());
            if (e.getValue().isPriceStale() && e.getValue().packagesToBuy() > 0) {
                hasStaleItems = true;
            }
        }
        plan.syncTotalWithCart();

        List<PlanWarningDto> warnings = deserializeWarnings(plan.getWarningsJson()).stream()
                .filter(w -> !"STALE_PRICE".equals(w.code()) && !"BUDGET_EXCEEDED".equals(w.code())
                        && !PANTRY_RECALCULATED.equals(w.code()))
                .collect(Collectors.toCollection(ArrayList::new));
        if (pantryChanged && previousTotal.compareTo(newTotal) != 0) {
            warnings.add(new PlanWarningDto(PANTRY_RECALCULATED, String.format(
                    "Запаси змінилися: кошик перераховано (було %s ₴, стало %s ₴)",
                    previousTotal.setScale(2, RoundingMode.HALF_UP), newTotal), null, null, null));
        }

        List<String> staleNames = new ArrayList<>();
        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            if (Boolean.TRUE.equals(cartItem.getIsPriceStale()) && cartItem.getPackagesToBuy() > 0) {
                staleNames.add(cartItem.getProduct().getName());
            }
        }
        if (!staleNames.isEmpty()) {
            warnings.add(DietOptimizationSolver.buildConsolidatedStalePriceWarning(staleNames));
        }

        // Найдешевший тиждень, свідомо взятий понад бюджет: у бюджет не вкластися, тож замість перерахунку
        // пропонуємо збільшити бюджет до нової вартості × 1,15
        boolean overBudgetByChoice = plan.isAcceptedOverBudget() && exceedsBudget;
        BigDecimal suggestedBudget = overBudgetByChoice ? InfeasibilityReportDto.suggestedBudget(newTotal) : null;
        String warningMessage = null;
        if (overBudgetByChoice) {
            warningMessage = String.format(
                    "Ціни оновлено: найдешевший тиждень тепер коштує %s ₴ при бюджеті %s ₴. "
                            + "Меню в межах бюджету не скласти, можна збільшити бюджет до %s ₴.",
                    newTotal, maxBudget, suggestedBudget.setScale(0, RoundingMode.UNNECESSARY));
            warnings.add(new PlanWarningDto("BUDGET_EXCEEDED", String.format(
                    "Вартість кошика (%s ₴) перевищує тижневий бюджет (%s ₴). Це найдешевший тиждень, без оптимізації КБЖВ і різноманітності.",
                    newTotal, maxBudget), null, null, null));
        } else if (exceedsBudget && unchanged) {
            warningMessage = String.format("Ціни не змінилися: кошик %s ₴, понад бюджет %s ₴ на %s ₴.",
                    newTotal, maxBudget, newTotal.subtract(maxBudget).setScale(2, RoundingMode.HALF_UP));
            warnings.add(new PlanWarningDto("BUDGET_EXCEEDED", warningMessage, null, null, null));
        } else if (exceedsBudget) {
            warningMessage = String.format(
                    "Ціни змінилися: було %s ₴, стало %s ₴, понад бюджет %s ₴ на %s ₴.",
                    previousTotal, newTotal, maxBudget, newTotal.subtract(maxBudget).setScale(2, RoundingMode.HALF_UP)
            );
            if (!topDeltas.isEmpty()) {
                warningMessage += " Найбільші зміни: " + topDeltas + ".";
            }
            warnings.add(new PlanWarningDto("BUDGET_EXCEEDED", warningMessage, null, null, null));
        } else if (refreshResult.usedFallback() && hasStaleItems) {
            warningMessage = "Джерело актуальних цін тимчасово недоступне; локальний знімок містить ціни старіші за 7 днів.";
        }

        plan.setWarningsJson(serializeWarnings(warnings));
        mealPlanRepository.save(plan);

        List<ShoppingCartItemResponse> cartResponses = plan.getCartItems().stream()
                .map(this::toCartItemResponse)
                .sorted(CART_ITEM_RESPONSE_COMPARATOR)
                .toList();

        return new RefreshPricesResponse(
                plan.getId(),
                previousTotal,
                newTotal,
                newTotal.subtract(previousTotal).setScale(2, RoundingMode.HALF_UP),
                maxBudget,
                exceedsBudget,
                refreshResult.usedFallback(),
                warningMessage,
                cartResponses,
                packageChanges,
                exceedsBudget && !overBudgetByChoice,
                exceedsBudget && !overBudgetByChoice ? replanProposal(previousTotal, newTotal, maxBudget, topDeltas) : null,
                false,
                suggestedBudget,
                unchanged
        );
    }

    /**
     * «Оновити ціни» для купленого плану: кошик і сума лишаються такими, як куплено («Разом до сплати» і
     * «Підсумок» = сума покупки); у кожному рядку: сьогоднішня ціна тієї ж пропозиції ({@code currentPriceUah}),
     * а сьогоднішня сума тих самих упаковок: лише в повідомленні ({@code newTotalCostUah}). Нічого не зберігає.
     */
    private RefreshPricesResponse refreshPurchasedPrices(MealPlan plan, NutritionProfile profile,
                                                         OfferSyncResult refreshResult, OfferCatalog offerCatalog) {
        BigDecimal paidTotal = plan.cartTotalUah()
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal todayTotal = BigDecimal.ZERO;
        List<ShoppingCartItemResponse> cartResponses = new ArrayList<>();
        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            ShoppingCartItemResponse bought = toCartItemResponse(cartItem);
            List<CartOfferLineResponse> lines = new ArrayList<>();
            for (CartOfferLineResponse line : bought.offers()) {
                ProductOffer current = line.offerId() != null ? offerCatalog.entities().get(line.offerId()) : null;
                BigDecimal todayPrice = current != null ? current.getPriceUah() : null;
                // Пропозиція зникла або це резерв каталогу: рахуємо за ціною покупки
                todayTotal = todayTotal.add((todayPrice != null ? todayPrice : line.unitPriceUah())
                        .multiply(BigDecimal.valueOf(line.packagesToBuy())));
                lines.add(line.withCurrentPrice(todayPrice));
            }
            cartResponses.add(new ShoppingCartItemResponse(bought.id(), bought.productId(), bought.productName(),
                    bought.packageSizeG(), bought.unitPriceUah(), bought.packagesToBuy(), bought.totalNeededG(),
                    bought.pantryUsedG(), bought.leftoverG(), bought.totalCostUah(), bought.isPriceStale(),
                    bought.isPerishable(), bought.shelfLifeCategory(), bought.displayUnit(), bought.unitWeightG(),
                    bought.isWeighted(), bought.purchasedG(), List.copyOf(lines)));
        }
        cartResponses.sort(CART_ITEM_RESPONSE_COMPARATOR);
        todayTotal = todayTotal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal delta = todayTotal.subtract(paidTotal).setScale(2, RoundingMode.HALF_UP);
        BigDecimal maxBudget = profile != null ? profile.getMaxWeeklyBudgetUah() : null;
        String message = String.format(
                "Кошик позначено як куплений: сума покупки %s ₴ не змінюється. "
                        + "Ті самі товари сьогодні коштували б %s ₴ (%s%s ₴).",
                paidTotal, todayTotal, delta.signum() > 0 ? "+" : "", delta);
        log.info("Refresh prices [plan={}, purchased]: paid {} UAH, same packages today {} UAH ({}); nothing saved",
                plan.getId(), paidTotal, todayTotal, refreshResult.note());
        return new RefreshPricesResponse(
                plan.getId(),
                paidTotal,
                todayTotal,
                delta,
                maxBudget,
                maxBudget != null && paidTotal.compareTo(maxBudget) > 0,
                refreshResult.usedFallback(),
                message,
                cartResponses,
                List.of(),
                false,
                null,
                true,
                null,
                delta.signum() == 0
        );
    }

    /**
     * Перерахунок меню тижня після згоди користувача («Перерахувати меню?» → «Так»). Ручні заміни страв
     * скидаються. Куплений план не перераховується (409).
     */
    @Transactional
    public MealPlanResponse replanWeek(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        requireNotPurchased(plan);
        log.info("Replan week [plan={}] confirmed by the user", plan.getId());
        // Сам план не куплений (перевірено вище); інший куплений план того ж тижня однаково захищений
        return doGeneratePlan(userId, plan.getStartDate(), false);
    }

    /**
     * Позначка «Я купив(ла)» в одній транзакції змінює домашні запаси і пише кожну зміну в журнал
     * pantry_movements: списує грами «з запасів» цього плану (PLAN_USED) і додає залишки MEDIUM/LONG
     * (PLAN_LEFTOVER). Зняття позначки застосовує зворотні рухи (PLAN_REVERT), тож грами повертаються точно.
     */
    @Transactional
    public MealPlanResponse setPurchased(Long userId, Long planId, boolean purchased) {
        MealPlan plan = getOwnedPlan(userId, planId);
        if (purchased && plan.getPurchasedAt() == null) {
            LocalDateTime now = LocalDateTime.now();
            applyPurchaseToPantry(userId, plan, now);
            plan.setPurchasedAt(now);
        } else if (!purchased && plan.getPurchasedAt() != null) {
            requireNoLaterPurchaseUsingLeftovers(userId, plan);
            revertPurchaseKeepingLaterOnes(userId, plan);
            plan.setPurchasedAt(null);
        } else {
            return toPlanResponse(plan, null);
        }
        mealPlanRepository.save(plan);
        // Запаси змінилися: кошики некуплених тижнів (і цього плану, якщо позначку знято) за новими запасами
        syncCartsWithPantry(userId);
        return toPlanResponse(plan, null);
    }

    /**
     * Зняти позначку (або видалити куплений план) не можна, поки пізніша покупка використала залишки цього
     * плану: інакше куплений тиждень показував би «з запасів» грами, яких уже немає, а його журнал
     * обрізав би списання до нуля, і наступне зняття позначки не повернуло б ці грами.
     */
    private void requireNoLaterPurchaseUsingLeftovers(Long userId, MealPlan plan) {
        LocalDateTime purchasedAt = plan.getPurchasedAt();
        if (purchasedAt == null) {
            return;
        }
        Set<Long> leftovers = lastPurchaseProducts(plan.getId(), PantryMovement.PLAN_LEFTOVER);
        if (leftovers.isEmpty()) {
            return;
        }
        List<Long> blocking = mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(p -> !Objects.equals(p.getId(), plan.getId()))
                .filter(p -> p.getPurchasedAt() != null && p.getPurchasedAt().isAfter(purchasedAt))
                .filter(p -> lastPurchaseProducts(p.getId(), PantryMovement.PLAN_USED).stream().anyMatch(leftovers::contains))
                .map(MealPlan::getId)
                .toList();
        if (!blocking.isEmpty()) {
            log.info("Unmark plan {} refused: later purchases {} used its leftovers", plan.getId(), blocking);
            throw new ApiException(HttpStatus.CONFLICT, ERROR_CODE_LATER_WEEK_PURCHASED, LATER_WEEK_PURCHASED_MESSAGE,
                    Map.of("planId", plan.getId(), "laterPlanIds", blocking));
        }
    }

    /** Продукти з рухом reason (ненульовим) в останній покупці плану: після останнього PLAN_REVERT. */
    private Set<Long> lastPurchaseProducts(Long planId, String reason) {
        List<PantryMovement> movements = pantryMovementRepository.findByPlanIdOrderByIdAsc(planId);
        int lastRevert = -1;
        for (int i = 0; i < movements.size(); i++) {
            if (PantryMovement.PLAN_REVERT.equals(movements.get(i).getReason())) {
                lastRevert = i;
            }
        }
        Set<Long> products = new HashSet<>();
        for (int i = lastRevert + 1; i < movements.size(); i++) {
            PantryMovement m = movements.get(i);
            if (reason.equals(m.getReason()) && m.getDeltaG() != 0) {
                products.add(m.getProduct().getId());
            }
        }
        return products;
    }

    /**
     * Кошики всіх некуплених планів тижнів, що ще не минули, за поточними запасами (після «Я купив(ла)»,
     * зняття позначки, видалення купленого плану, ручної зміни чи видалення запасу).
     */
    @Transactional
    public void syncCartsWithPantry(Long userId) {
        for (MealPlan plan : mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(userId, PlanStatus.INFEASIBLE)) {
            syncCartWithPantry(userId, plan);
        }
    }

    /**
     * Кошик некупленого плану має відповідати поточним запасам (з урахуванням терміну придатності на день
     * використання). Страви не змінюються: для продуктів, у яких змінилося «з запасів», заново підбираються
     * упаковки, решта рядків лишається як є. Якщо змінився підсумок, у план пишеться PANTRY_RECALCULATED
     * («Запаси змінилися: кошик перераховано (було X ₴, стало Y ₴)»), а понад бюджет: BUDGET_EXCEEDED.
     *
     * @return true: кошик змінено й збережено
     */
    private boolean syncCartWithPantry(Long userId, MealPlan plan) {
        if (plan.getPurchasedAt() != null || plan.getStatus() == PlanStatus.INFEASIBLE
                || plan.getItems() == null || plan.getItems().isEmpty()
                || plan.getCartItems() == null || plan.getCartItems().isEmpty()
                || plan.getStartDate() == null
                || PlanWeek.mondayOf(plan.getStartDate()).plusDays(6).isBefore(LocalDate.now(PlanWeek.PLAN_ZONE))) {
            return false;
        }
        Map<Long, Integer> use = pantryUseFor(plan.getItems(), null, null, loadPantry(userId, plan.getStartDate()));
        List<ShoppingCartItem> changed = plan.getCartItems().stream()
                .filter(c -> (c.getPantryUsedG() != null ? c.getPantryUsedG() : 0)
                        != use.getOrDefault(c.getProduct().getId(), 0))
                .toList();
        if (changed.isEmpty()) {
            return false;
        }
        BigDecimal before = plan.cartTotalUah().setScale(2, RoundingMode.HALF_UP);
        OfferCatalog catalog = loadOffers(changed.stream().map(ShoppingCartItem::getProduct).distinct().toList());
        for (ShoppingCartItem cartItem : changed) {
            int needed = cartItem.getTotalNeededG() != null ? cartItem.getTotalNeededG() : 0;
            applyLine(cartItem, calculateLine(cartItem.getProduct(), needed,
                    use.getOrDefault(cartItem.getProduct().getId(), 0), catalog), catalog.entities());
        }
        plan.syncTotalWithCart();
        BigDecimal after = plan.cartTotalUah().setScale(2, RoundingMode.HALF_UP);
        log.info("Pantry changed [plan={}]: cart recalculated for {} products, {} UAH -> {} UAH",
                plan.getId(), changed.size(), before, after);
        if (before.compareTo(after) != 0) {
            List<PlanWarningDto> warnings = deserializeWarnings(plan.getWarningsJson()).stream()
                    .filter(w -> !PANTRY_RECALCULATED.equals(w.code()))
                    .filter(w -> plan.isAcceptedOverBudget() || !"BUDGET_EXCEEDED".equals(w.code()))
                    .collect(Collectors.toCollection(ArrayList::new));
            warnings.add(new PlanWarningDto(PANTRY_RECALCULATED, String.format(
                    "Запаси змінилися: кошик перераховано (було %s ₴, стало %s ₴)", before, after), null, null, null));
            BigDecimal maxBudget = profileRepository.findByUserId(userId)
                    .map(NutritionProfile::getMaxWeeklyBudgetUah).orElse(null);
            if (!plan.isAcceptedOverBudget() && maxBudget != null && after.compareTo(maxBudget) > 0) {
                warnings.add(new PlanWarningDto("BUDGET_EXCEEDED", String.format(
                        "Вартість кошика (%s ₴) перевищує тижневий бюджет (%s ₴).", after, maxBudget),
                        null, null, null));
            }
            plan.setWarningsJson(serializeWarnings(warnings));
        }
        mealPlanRepository.save(plan);
        return true;
    }

    /**
     * Зняття позначки з плану, після якого куплено інші тижні. Журнал працює як стек: пізніші покупки могли
     * використати залишки цього плану, тож прямий відкат обрізав би грами на нулі й переписав би їхні дати.
     * Тому пізніші покупки тимчасово відкочуємо (від останньої), відкочуємо план, а потім застосовуємо
     * пізніші знову з їхнім початковим часом покупки: вони лишаються купленими з тими самими датами.
     */
    private void revertPurchaseKeepingLaterOnes(Long userId, MealPlan plan) {
        LocalDateTime purchasedAt = plan.getPurchasedAt();
        List<MealPlan> later = purchasedAt == null ? List.of()
                : mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(p -> !Objects.equals(p.getId(), plan.getId()))
                .filter(p -> p.getPurchasedAt() != null && p.getPurchasedAt().isAfter(purchasedAt))
                .sorted(Comparator.comparing(MealPlan::getPurchasedAt))
                .toList();
        for (int i = later.size() - 1; i >= 0; i--) {
            revertPurchaseFromPantry(userId, later.get(i));
        }
        revertPurchaseFromPantry(userId, plan);
        for (MealPlan p : later) {
            applyPurchaseToPantry(userId, p, p.getPurchasedAt());
        }
        if (!later.isEmpty()) {
            log.info("Unmarked plan {}: re-applied later purchases {}", plan.getId(),
                    later.stream().map(MealPlan::getId).toList());
        }
    }

    /** [at]: час покупки; від нього рахується термін придатності залишків. */
    private void applyPurchaseToPantry(Long userId, MealPlan plan, LocalDateTime at) {
        User user = plan.getUser() != null
                ? plan.getUser()
                : userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
        Map<Long, PantryItem> pantryByProductId = new LinkedHashMap<>();
        for (PantryItem pi : pantryItemRepository.findByUserIdOrderByProductNameAsc(userId)) {
            pantryByProductId.put(pi.getProduct().getId(), pi);
        }
        LocalDateTime now = at;
        List<PantryMovement> movements = new ArrayList<>();

        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            Product prod = cartItem.getProduct();
            int used = cartItem.getPantryUsedG() != null ? cartItem.getPantryUsedG() : 0;
            PantryItem row = pantryByProductId.get(prod.getId());
            if (row != null && row.getQuantityG() > 0 && PantryShelfLife.isExpired(row, now)) {
                // Прострочене план не використовував; списуємо його, щоб свіжі залишки не «оновили» старий запас.
                // Рух належить плану, тож зняття позначки поверне запис як був
                movements.add(planMovement(userId, plan, prod, -row.getQuantityG(), PantryMovement.EXPIRED, row.getAddedAt()));
                row.setQuantityG(0);
            }
            if (used > 0 && row != null && row.getQuantityG() > 0) {
                int take = Math.min(used, row.getQuantityG());
                movements.add(planMovement(userId, plan, prod, -take, PantryMovement.PLAN_USED, row.getAddedAt()));
                row.setQuantityG(row.getQuantityG() - take);
            }

            int leftover = cartItem.getLeftoverG() != null ? cartItem.getLeftoverG() : 0;
            ShelfLifeCategory shelfLife = effectiveShelfLife(prod);
            if (leftover >= MIN_PANTRY_LEFTOVER_G
                    && (shelfLife == ShelfLifeCategory.MEDIUM || shelfLife == ShelfLifeCategory.LONG)) {
                if (row == null) {
                    row = PantryItem.builder().user(user).product(prod).quantityG(0).addedAt(now).build();
                    pantryByProductId.put(prod.getId(), row);
                    movements.add(planMovement(userId, plan, prod, leftover, PantryMovement.PLAN_LEFTOVER, null));
                } else {
                    movements.add(planMovement(userId, plan, prod, leftover, PantryMovement.PLAN_LEFTOVER, row.getAddedAt()));
                }
                row.setQuantityG(row.getQuantityG() + leftover);
                row.setAddedAt(now);
            }
        }
        persistPantryRows(pantryByProductId.values());
        pantryMovementRepository.saveAll(movements);
    }

    /**
     * Застосовує до запасів рухи плану з протилежним знаком. Чиста сума рухів плану за продуктом
     * дорівнює тому, що додала остання покупка; added_at повертається до значення перед першим рухом.
     * Якщо користувач уже вручну зменшив запас, кількість не опускається нижче нуля.
     */
    private void revertPurchaseFromPantry(Long userId, MealPlan plan) {
        List<PantryMovement> planMovements = pantryMovementRepository.findByPlanIdOrderByIdAsc(plan.getId());
        if (planMovements.isEmpty()) {
            return;
        }
        int lastRevert = -1;
        for (int i = 0; i < planMovements.size(); i++) {
            if (PantryMovement.PLAN_REVERT.equals(planMovements.get(i).getReason())) {
                lastRevert = i;
            }
        }
        Map<Long, Integer> netByProduct = new LinkedHashMap<>();
        Map<Long, LocalDateTime> addedAtBefore = new HashMap<>();
        Map<Long, Boolean> rowExistedBefore = new HashMap<>();
        Map<Long, Product> productById = new HashMap<>();
        for (int i = lastRevert + 1; i < planMovements.size(); i++) {
            PantryMovement m = planMovements.get(i);
            Long productId = m.getProduct().getId();
            productById.putIfAbsent(productId, m.getProduct());
            netByProduct.merge(productId, m.getDeltaG(), Integer::sum);
            if (!rowExistedBefore.containsKey(productId)) {
                rowExistedBefore.put(productId, m.getAddedAtBefore() != null);
                addedAtBefore.put(productId, m.getAddedAtBefore());
            }
        }
        if (netByProduct.isEmpty()) {
            return;
        }

        User user = plan.getUser() != null ? plan.getUser() : userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
        Map<Long, PantryItem> pantryByProductId = new LinkedHashMap<>();
        for (PantryItem pi : pantryItemRepository.findByUserIdOrderByProductNameAsc(userId)) {
            pantryByProductId.put(pi.getProduct().getId(), pi);
        }
        List<PantryMovement> movements = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : netByProduct.entrySet()) {
            Long productId = e.getKey();
            int net = e.getValue();
            PantryItem row = pantryByProductId.get(productId);
            int current = row != null ? row.getQuantityG() : 0;
            int target = Math.max(0, current - net);
            int delta = target - current;
            if (delta == 0 && row == null) {
                continue;
            }
            if (row == null) {
                row = PantryItem.builder().user(user).product(productById.get(productId)).quantityG(0).build();
                pantryByProductId.put(productId, row);
            }
            if (delta != 0) {
                movements.add(planMovement(userId, plan, productById.get(productId), delta,
                        PantryMovement.PLAN_REVERT, row.getAddedAt()));
            }
            row.setQuantityG(target);
            if (Boolean.TRUE.equals(rowExistedBefore.get(productId)) && addedAtBefore.get(productId) != null) {
                row.setAddedAt(addedAtBefore.get(productId));
            }
        }
        persistPantryRows(pantryByProductId.values());
        pantryMovementRepository.saveAll(movements);
    }

    /** Зберігає змінені рядки запасів; рядок з нулем грамів видаляється. */
    private void persistPantryRows(Collection<PantryItem> rows) {
        List<PantryItem> toSave = new ArrayList<>();
        List<PantryItem> toDelete = new ArrayList<>();
        for (PantryItem row : rows) {
            if (row.getQuantityG() <= 0) {
                if (row.getId() != null) {
                    toDelete.add(row);
                }
            } else {
                toSave.add(row);
            }
        }
        if (!toDelete.isEmpty()) {
            pantryItemRepository.deleteAll(toDelete);
        }
        if (!toSave.isEmpty()) {
            pantryItemRepository.saveAll(toSave);
        }
        pantryItemRepository.flush();
    }

    private static PantryMovement planMovement(Long userId, MealPlan plan, Product product, int deltaG,
                                               String reason, LocalDateTime addedAtBefore) {
        return PantryMovement.builder()
                .userId(userId)
                .planId(plan.getId())
                .product(product)
                .deltaG(deltaG)
                .reason(reason)
                .addedAtBefore(addedAtBefore)
                .build();
    }

    private MealPlan getOwnedPlan(Long userId, Long planId) {
        return mealPlanRepository.findByIdAndUserId(planId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "План харчування не знайдено"));
    }

    /**
     * Домашні запаси для плану тижня з понеділком planStart: грами (без уже прострочених записів) і
     * кількість перших днів плану, у які запас ще придатний (термін рахується від дня використання).
     */
    record PantryStock(Map<Long, Integer> grams, Map<Long, Integer> usableDays) {
        static PantryStock of(List<PantryItem> rows, LocalDate planStart) {
            Map<Long, Integer> grams = new HashMap<>();
            Map<Long, Integer> usableDays = new HashMap<>();
            for (PantryItem pi : rows) {
                Long productId = pi.getProduct().getId();
                grams.merge(productId, pi.getQuantityG(), Integer::sum);
                usableDays.merge(productId, PantryShelfLife.usableDaysInPlan(pi, planStart), Math::min);
            }
            return new PantryStock(grams, usableDays);
        }

        int available(Long productId) {
            return Math.max(0, grams.getOrDefault(productId, 0));
        }

        /** Чи може страва дня dayOfWeek (1..7) брати цей запас. */
        boolean usableOn(Long productId, int dayOfWeek) {
            return dayOfWeek <= usableDays.getOrDefault(productId, 7);
        }
    }

    private PantryStock loadPantry(Long userId, LocalDate planStart) {
        LocalDateTime now = LocalDateTime.now();
        List<PantryItem> rows = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .filter(pi -> !PantryShelfLife.isExpired(pi, now))
                .toList();
        return PantryStock.of(rows, planStart);
    }

    private DailyMacrosDto computeDayMacros(
            List<MealPlanItem> items,
            int dayOfWeek,
            Long overrideItemId,
            Recipe overrideRecipe
    ) {
        BigDecimal cal = BigDecimal.ZERO;
        BigDecimal prot = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carbs = BigDecimal.ZERO;

        for (MealPlanItem item : items) {
            if (item.getDayOfWeek() != dayOfWeek) {
                continue;
            }
            boolean isOverridden = overrideItemId != null && overrideItemId.equals(item.getId());
            Recipe r = isOverridden ? overrideRecipe : item.getRecipe();
            Map<Long, Integer> adj = isOverridden ? Map.of() : deserializeAdjustments(item.getAdjustmentsJson());
            MacroTotals macros = catalogService.computeRecipeMacros(r, adj);
            cal = cal.add(macros.calories());
            prot = prot.add(macros.protein());
            fat = fat.add(macros.fat());
            carbs = carbs.add(macros.carbs());
        }

        return new DailyMacrosDto(
                cal.setScale(2, RoundingMode.HALF_UP),
                prot.setScale(2, RoundingMode.HALF_UP),
                fat.setScale(2, RoundingMode.HALF_UP),
                carbs.setScale(2, RoundingMode.HALF_UP)
        );
    }

    private CartCalculation recalculateCart(
            List<MealPlanItem> items,
            Long overrideItemId,
            Recipe overrideRecipe,
            PantryStock pantry
    ) {
        Map<Long, Integer> neededByProductId = new LinkedHashMap<>();
        Map<Long, Product> productById = new HashMap<>();

        for (MealPlanItem item : items) {
            boolean isOverridden = overrideItemId != null && overrideItemId.equals(item.getId());
            Recipe r = isOverridden ? overrideRecipe : item.getRecipe();
            Map<Long, Integer> adj = isOverridden ? Map.of() : deserializeAdjustments(item.getAdjustmentsJson());
            for (RecipeIngredient ing : r.getIngredients()) {
                Product prod = ing.getProduct();
                productById.put(prod.getId(), prod);
                int extraG = adj.getOrDefault(prod.getId(), 0);
                neededByProductId.merge(prod.getId(), ing.getAmountG() + Math.max(0, extraG), Integer::sum);
            }
        }
        Map<Long, Integer> pantryUse = pantryUseFor(items, overrideItemId, overrideRecipe, pantry);

        OfferCatalog offerCatalog = loadOffers(productById.values());
        List<CalculatedCartLine> lines = new ArrayList<>();
        BigDecimal totalCost = BigDecimal.ZERO;
        int totalLeftover = 0;
        int perishableLeftover = 0;

        List<Long> sortedProductIds = neededByProductId.keySet().stream().sorted().toList();
        for (Long prodId : sortedProductIds) {
            Product prod = productById.get(prodId);
            int totalNeeded = neededByProductId.get(prodId);
            CalculatedCartLine line = calculateLine(prod, totalNeeded, pantryUse.getOrDefault(prodId, 0), offerCatalog);

            totalCost = totalCost.add(line.totalCostUah());
            totalLeftover += line.leftoverG();
            if (effectiveShelfLife(prod) == ShelfLifeCategory.SHORT) {
                perishableLeftover += line.leftoverG();
            }
            lines.add(line);
        }

        return new CartCalculation(totalCost.setScale(2, RoundingMode.HALF_UP), totalLeftover, perishableLeftover,
                lines, offerCatalog.entities());
    }

    /**
     * Скільки грамів кожного продукту меню бере з запасів: лише потреба страв у дні, коли запас ще придатний
     * (термін рахується на день використання), і не більше, ніж є.
     */
    private Map<Long, Integer> pantryUseFor(List<MealPlanItem> items, Long overrideItemId, Recipe overrideRecipe,
                                            PantryStock pantry) {
        Map<Long, Integer> neededWhilePantryUsable = new HashMap<>();
        for (MealPlanItem item : items) {
            boolean isOverridden = overrideItemId != null && overrideItemId.equals(item.getId());
            Recipe r = isOverridden ? overrideRecipe : item.getRecipe();
            Map<Long, Integer> adj = isOverridden ? Map.of() : deserializeAdjustments(item.getAdjustmentsJson());
            for (RecipeIngredient ing : r.getIngredients()) {
                Long productId = ing.getProduct().getId();
                if (pantry.usableOn(productId, item.getDayOfWeek())) {
                    int extraG = adj.getOrDefault(productId, 0);
                    neededWhilePantryUsable.merge(productId, ing.getAmountG() + Math.max(0, extraG), Integer::sum);
                }
            }
        }
        Map<Long, Integer> use = new HashMap<>();
        neededWhilePantryUsable.forEach((productId, needed) -> {
            int taken = Math.min(needed, pantry.available(productId));
            if (taken > 0) {
                use.put(productId, taken);
            }
        });
        return use;
    }

    /** Підбір упаковок для дефіциту продукту тим самим складеним критерієм, що й у решателі. */
    private CalculatedCartLine calculateLine(Product prod, int totalNeeded, int pantryUsed, OfferCatalog offerCatalog) {
        int deficit = Math.max(0, totalNeeded - pantryUsed);
        Selection selection = OfferSelector.selectCheapest(deficit, offersFor(offerCatalog, prod),
                effectiveShelfLife(prod), prod.getDisplayUnit() != null ? prod.getDisplayUnit() : "г");
        int leftover = selection.purchasedG() + pantryUsed - totalNeeded;
        // Нічого купувати (усе із запасів): ціна не важлива, тож і не «неактуальна»
        boolean stale = selection.packages() > 0 && (selection.picks().isEmpty()
                ? isCatalogPriceStale(prod)
                : selection.picks().stream().anyMatch(pick -> pick.offer().isPriceStale()));
        return new CalculatedCartLine(prod, selection.packages(), totalNeeded, pantryUsed, Math.max(0, leftover),
                selection.costUah(), stale, selection.purchasedG(), selection.picks());
    }

    /** Новий рядок кошика з розрахунку (plan = null: лише для попереднього перегляду). */
    private ShoppingCartItem toCartItem(MealPlan plan, CalculatedCartLine line, Map<Long, ProductOffer> offerEntities) {
        ShoppingCartItem item = ShoppingCartItem.builder()
                .plan(plan)
                .product(line.product())
                .build();
        applyLine(item, line, offerEntities);
        return item;
    }

    /** Записує в рядок кошика підбір упаковок і знімки куплених пропозицій. */
    private void applyLine(ShoppingCartItem item, CalculatedCartLine line, Map<Long, ProductOffer> offerEntities) {
        item.setPackagesToBuy(line.packagesToBuy());
        item.setTotalNeededG(line.totalNeededG());
        item.setPantryUsedG(line.pantryUsedG());
        item.setLeftoverG(line.leftoverG());
        item.setTotalCostUah(line.totalCostUah());
        item.setIsPriceStale(line.isPriceStale());
        item.getOfferLines().clear();
        for (Pick pick : line.picks()) {
            OfferData o = pick.offer();
            item.getOfferLines().add(ShoppingCartOfferLine.builder()
                    .cartItem(item)
                    .offer(o.offerId() != null ? offerEntities.get(o.offerId()) : null)
                    .title(o.title())
                    .packageSizeG(o.packageSizeG())
                    .unitPriceUah(o.priceUah())
                    .oldPriceUah(o.oldPriceUah())
                    .isWeighted(o.isWeighted())
                    .packagesToBuy(pick.packages())
                    .totalCostUah(pick.costUah())
                    .isPriceStale(o.isPriceStale())
                    .build());
        }
    }

    /**
     * Синхронізація пропозицій перед генерацією плану: лише продукти без пропозицій або з пропозиціями,
     * старшими за {@code offers-max-age-hours}. Загальний ліміт: {@code plan-sync-budget-seconds}; після нього
     * генерація йде на збережених пропозиціях або резерві каталогу (синхронізація дописує результат у фоні).
     */
    /** Вхід решателя з профілю, каталогу, пропозицій і запасів: однаковий для генерації та експериментів. */
    private DietOptimizationInput buildSolverInput(NutritionProfile profile, List<Product> products,
                                                   OfferCatalog offerCatalog, List<Recipe> recipes,
                                                   PantryStock pantry) {
        List<ProductData> productDataList = products.stream()
                .map(p -> {
                    ShelfLifeCategory shelfLife = effectiveShelfLife(p);
                    BigDecimal fiberPer100g = NutritionCalculator.clampFiber(p.getCarbsPer100g(), p.getFiberPer100g());
                    BigDecimal caloriesPer100g = NutritionCalculator.calculateCalories(
                            p.getProteinPer100g(), p.getFatPer100g(), p.getCarbsPer100g(), fiberPer100g
                    );
                    return new ProductData(
                            p.getId(),
                            p.getName(),
                            p.getPackageSizeG(),
                            p.getPriceUah(),
                            caloriesPer100g,
                            p.getProteinPer100g(),
                            p.getFatPer100g(),
                            p.getCarbsPer100g(),
                            fiberPer100g,
                            isCatalogPriceStale(p),
                            shelfLife == ShelfLifeCategory.SHORT,
                            shelfLife,
                            p.getDisplayUnit() != null ? p.getDisplayUnit() : "г",
                            p.getUnitWeightG() != null && p.getUnitWeightG() > 0 ? p.getUnitWeightG() : 1,
                            p.isWeighted()
                    );
                })
                .toList();

        List<RecipeData> recipeDataList = recipes.stream()
                .map(r -> new RecipeData(
                        r.getId(),
                        r.getName(),
                        r.getMealType(),
                        r.getPrepType(),
                        r.getCookTimeMin(),
                        r.getPortionWeightG(),
                        r.getIngredients().stream()
                                .map(ing -> new IngredientData(ing.getProduct().getId(), ing.getAmountG()))
                                .toList()
                ))
                .toList();

        return new DietOptimizationInput(
                profile.getTargetCalories(),
                profile.getMinProtein(),
                profile.getMaxProtein(),
                profile.getMinFat(),
                profile.getMaxFat(),
                profile.getMinCarbs(),
                profile.getMaxCarbs(),
                profile.getMaxWeeklyBudgetUah(),
                profile.getMaxCookTimeMin(),
                profile.getMealsPerDay(),
                profile.getAllowedPrepTypes(),
                profile.getExcludedProductIds(),
                profile.getPriorityCost(),
                profile.getPriorityMacros(),
                profile.getPriorityTime(),
                profile.getPriorityVariety(),
                productDataList,
                recipeDataList,
                pantry.grams(),
                offerCatalog.storeOffers(),
                pantry.usableDays()
        );
    }

    /**
     * Вхід решателя для користувача точно як у {@link #generatePlan} (без синхронізації Сільпо й без запису):
     * для відтворення генерації застосунку в експериментах.
     */
    @Transactional(readOnly = true)
    public DietOptimizationInput solverInputForUser(Long userId) {
        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Спочатку необхідно налаштувати профіль харчування"));
        List<Product> products = productRepository.findAllByOrderByIdAsc();
        OfferCatalog offerCatalog = loadOffers(products);
        List<Recipe> recipes = recipeRepository.findAllWithIngredients();
        LocalDate start = PlanWeek.defaultStart(LocalDate.now(PlanWeek.PLAN_ZONE));
        return buildSolverInput(profile, products, offerCatalog, recipes, loadPantry(userId, start));
    }

    private static void logSolverInput(Long userId, DietOptimizationInput input, int pantryItemCount) {
        long offersCount = input.offers() == null ? 0 : input.offers().size();
        log.info("Solver input [user={}]: budget={} UAH, kcal={}, P {}-{}, F {}-{}, C {}-{}, cook<={} min/day, meals={}, "
                        + "prep={}, priorities C/M/T/V={}/{}/{}/{}, pantry items={}, excluded products={}, "
                        + "products={}, recipes={}, store offers={}, cpus={}",
                userId, input.maxWeeklyBudgetUah(), input.targetCalories(),
                input.minProtein(), input.maxProtein(), input.minFat(), input.maxFat(),
                input.minCarbs(), input.maxCarbs(), input.maxCookTimeMin(), input.mealsPerDay(),
                input.allowedPrepTypes(), input.priorityCost(), input.priorityMacros(), input.priorityTime(),
                input.priorityVariety(), pantryItemCount,
                input.excludedProductIds() == null ? 0 : input.excludedProductIds().size(),
                input.products().size(), input.recipes().size(), offersCount,
                Runtime.getRuntime().availableProcessors());
    }

    private void syncOffersWithinBudget(List<Product> products) {
        if (!offerSyncService.isEnabled()) {
            return;
        }
        List<Product> due = offerSyncService.productsDueForSync(products);
        if (due == null || due.isEmpty()) {
            return;
        }
        long budgetSec = Math.max(1, offerSyncService.planSyncBudgetSeconds());
        long started = System.nanoTime();
        CompletableFuture<OfferSyncResult> future =
                CompletableFuture.supplyAsync(() -> offerSyncService.syncOffers(due), SYNC_EXECUTOR);
        try {
            OfferSyncResult r = future.get(budgetSec, TimeUnit.SECONDS);
            log.info("Plan generation: Silpo offer sync for {} product(s) took {} ms ({})",
                    due.size(), (System.nanoTime() - started) / 1_000_000, r != null ? r.note() : "-");
        } catch (TimeoutException e) {
            log.warn("Plan generation: Silpo offer sync exceeded {} s for {} product(s); using stored offers / catalog",
                    budgetSec, due.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Plan generation: Silpo offer sync failed ({}); using stored offers / catalog", e.getMessage());
        }
    }

    /**
     * Доступні пропозиції магазину для продуктів. Продукт без них купується резервною упаковкою каталогу
     * ({@code products.package_size_g / price_uah}, див. {@link #offersFor}).
     */
    private OfferCatalog loadOffers(Collection<Product> products) {
        Map<Long, Product> byId = new LinkedHashMap<>();
        products.forEach(p -> byId.put(p.getId(), p));
        List<ProductOffer> entities = byId.isEmpty()
                ? List.of()
                : productOfferRepository.findByProductIdInAndIsAvailableTrue(byId.keySet());
        Map<Long, List<OfferData>> byProduct = new HashMap<>();
        Map<Long, ProductOffer> entityById = new HashMap<>();
        for (ProductOffer o : entities == null ? List.<ProductOffer>of() : entities) {
            if (o.getPackageSizeG() == null || o.getPackageSizeG() <= 0
                    || o.getPriceUah() == null || o.getPriceUah().signum() <= 0) {
                continue;
            }
            Long productId = o.getProduct().getId();
            entityById.put(o.getId(), o);
            byProduct.computeIfAbsent(productId, k -> new ArrayList<>()).add(new OfferData(
                    o.getId(), productId, o.getTitle(), o.getPackageSizeG(), o.getPriceUah(), o.getOldPriceUah(),
                    Boolean.TRUE.equals(o.getIsWeighted()), priceProvider.isStale(o.getPriceUpdatedAt()), false,
                    o.maxPackages()));
        }
        return new OfferCatalog(byProduct, entityById);
    }

    private List<OfferData> offersFor(OfferCatalog catalog, Product p) {
        List<OfferData> offers = catalog.byProduct().get(p.getId());
        if (offers != null && !offers.isEmpty()) {
            return offers;
        }
        // Резервна пропозиція каталогу для продукту без пропозицій магазину
        return List.of(new OfferData(null, p.getId(), p.getName(), p.getPackageSizeG(), p.getPriceUah(), null,
                p.isWeighted(), isCatalogPriceStale(p), true));
    }

    /**
     * Чи неактуальна резервна ціна каталогу. Коли ціни беруться з Сільпо, резерв означає, що товару в магазині
     * не знайдено: «Оновити ціни» цю ціну не змінить, тож рядок позначено «Орієнтовна ціна (каталог)», а не
     * «Ціна неактуальна» (і він не потрапляє в банер «не оновлювалися понад 7 днів»). Без Сільпо каталог:
     * єдине джерело цін, і його давність має значення.
     */
    private boolean isCatalogPriceStale(Product p) {
        return !offerSyncService.isEnabled() && priceProvider.isPriceStale(p);
    }

    /** Збережені упаковки рядка кошика; для старих планів без знімків: упаковки каталогу. */
    private static List<PackageCount> storedOfferLines(ShoppingCartItem item) {
        if (!item.getOfferLines().isEmpty()) {
            return item.getOfferLines().stream()
                    .map(l -> new PackageCount(l.getPackageSizeG(), l.getPackagesToBuy()))
                    .toList();
        }
        int packages = item.getPackagesToBuy() != null ? item.getPackagesToBuy() : 0;
        return packages > 0
                ? List.of(new PackageCount(item.getProduct().getPackageSizeG(), packages))
                : List.of();
    }

    /** «1000 г × 2 + 750 г × 1»; без покупки: «не купуємо». */
    private static String describePackages(List<PackageCount> packages) {
        List<PackageCount> bought = packages.stream().filter(p -> p.count() > 0)
                .sorted(Comparator.comparingInt(PackageCount::sizeG).reversed()).toList();
        if (bought.isEmpty()) {
            return "не купуємо";
        }
        return bought.stream().map(p -> p.sizeG() + " г × " + p.count()).collect(Collectors.joining(" + "));
    }

    private record PackageCount(int sizeG, int count) {}

    /** Пропозиції магазину з БД (без резерву каталогу) і їхні сутності за id. */
    private record OfferCatalog(Map<Long, List<OfferData>> byProduct, Map<Long, ProductOffer> entities) {
        List<OfferData> storeOffers() {
            return byProduct.values().stream().flatMap(List::stream).toList();
        }
    }

    /**
     * Попередження плану за поточними даними (перераховуються при кожному відкритті, це дешево: лише меню плану
     * і профіль). Час готування за днями і середня калорійність тижня перевіряються наново за PlanChecks
     * з поточним профілем; BUDGET_EXCEEDED зникає, якщо кошик уже в межах бюджету, і з'являється, якщо ні.
     * VARIETY_* і STALE_PRICE лишаються як збережені: повтори залежать від ефективного ліміту на момент
     * складання, а застарілість цін від останнього оновлення цін.
     */
    static List<PlanWarningDto> currentWarnings(List<PlanWarningDto> stored, List<MealPlanItemResponse> items,
                                                BigDecimal avgCalories, BigDecimal totalCostUah,
                                                BigDecimal budgetLimitUah, NutritionProfile profile) {
        if (profile == null || items.isEmpty()) {
            return stored;
        }
        List<PlanWarningDto> result = new ArrayList<>();
        PlanWarningDto storedBudget = null;
        for (PlanWarningDto w : stored) {
            switch (w.code()) {
                case "COOK_TIME_EXCEEDED", "CALORIES_OUT_OF_RANGE", "CALORIES_DAY_OUT_OF_RANGE" -> { }
                case "BUDGET_EXCEEDED" -> storedBudget = w;
                default -> result.add(w);
            }
        }
        Integer cookLimit = profile.getMaxCookTimeMin();
        if (cookLimit != null && cookLimit > 0) {
            Map<Integer, Integer> cookTimeByDay = new TreeMap<>();
            for (MealPlanItemResponse item : items) {
                cookTimeByDay.merge(item.dayOfWeek(), item.cookTimeMin() != null ? item.cookTimeMin() : 0, Integer::sum);
            }
            Map<Integer, Integer> overByDay = new TreeMap<>();
            cookTimeByDay.forEach((day, minutes) -> {
                if (minutes > cookLimit) {
                    overByDay.put(day, minutes);
                }
            });
            if (!overByDay.isEmpty()) {
                result.add(DietOptimizationSolver.buildGroupedCookTimeWarning(overByDay, cookLimit));
            }
        }
        if (avgCalories != null) {
            PlanChecks.weeklyCalories(avgCalories.doubleValue(), profile.getTargetCalories()).ifPresent(result::add);
        }
        if (budgetLimitUah != null && totalCostUah != null && totalCostUah.compareTo(budgetLimitUah) > 0) {
            result.add(storedBudget != null ? storedBudget : new PlanWarningDto("BUDGET_EXCEEDED",
                    String.format("Вартість кошика (%s ₴) перевищує тижневий бюджет (%s ₴).",
                            totalCostUah.setScale(2, RoundingMode.HALF_UP), budgetLimitUah.setScale(2, RoundingMode.HALF_UP)),
                    null, null, null));
        }
        return result;
    }

    private MealPlanResponse toPlanResponse(MealPlan plan, InfeasibilityReportDto infeasibilityReport) {
        List<MealPlanItemResponse> itemResponses = plan.getItems().stream()
                .map(item -> {
                    Recipe r = item.getRecipe();
                    Map<Long, Integer> adj = deserializeAdjustments(item.getAdjustmentsJson());
                    int extraWeight = adj.values().stream().mapToInt(Integer::intValue).sum();
                    MacroTotals macros = catalogService.computeRecipeMacros(r, adj);
                    return new MealPlanItemResponse(
                            item.getId(),
                            item.getDayOfWeek(),
                            item.getMealType(),
                            item.getSlotIndex(),
                            r.getId(),
                            r.getName(),
                            r.getPrepType(),
                            r.getCookTimeMin(),
                            r.getPortionWeightG() + extraWeight,
                            macros.calories(),
                            macros.protein(),
                            macros.fat(),
                            macros.carbs(),
                            macros.fiber(),
                            adj
                    );
                })
                .toList();

        List<MealPlanDayResponse> dayResponses = new ArrayList<>();
        BigDecimal totalCal = BigDecimal.ZERO;
        BigDecimal totalProt = BigDecimal.ZERO;
        BigDecimal totalFat = BigDecimal.ZERO;
        BigDecimal totalCarbs = BigDecimal.ZERO;
        BigDecimal totalFiber = BigDecimal.ZERO;

        if (!itemResponses.isEmpty()) {
            Map<Integer, List<MealPlanItemResponse>> itemsByDay = itemResponses.stream()
                    .collect(Collectors.groupingBy(MealPlanItemResponse::dayOfWeek));
            for (int day = 1; day <= DAYS; day++) {
                List<MealPlanItemResponse> dayItems = itemsByDay.getOrDefault(day, List.of());
                BigDecimal dayCal = BigDecimal.ZERO;
                BigDecimal dayProt = BigDecimal.ZERO;
                BigDecimal dayFat = BigDecimal.ZERO;
                BigDecimal dayCarbs = BigDecimal.ZERO;
                BigDecimal dayFiber = BigDecimal.ZERO;
                for (MealPlanItemResponse item : dayItems) {
                    dayCal = dayCal.add(item.calories());
                    dayProt = dayProt.add(item.protein());
                    dayFat = dayFat.add(item.fat());
                    dayCarbs = dayCarbs.add(item.carbs());
                    dayFiber = dayFiber.add(item.fiberG());
                }
                dayResponses.add(new MealPlanDayResponse(
                        day,
                        dayCal.setScale(2, RoundingMode.HALF_UP),
                        dayProt.setScale(2, RoundingMode.HALF_UP),
                        dayFat.setScale(2, RoundingMode.HALF_UP),
                        dayCarbs.setScale(2, RoundingMode.HALF_UP),
                        dayFiber.setScale(2, RoundingMode.HALF_UP)
                ));
                totalCal = totalCal.add(dayCal);
                totalProt = totalProt.add(dayProt);
                totalFat = totalFat.add(dayFat);
                totalCarbs = totalCarbs.add(dayCarbs);
                totalFiber = totalFiber.add(dayFiber);
            }
        }

        BigDecimal daysBd = BigDecimal.valueOf(DAYS);
        BigDecimal avgCalories = itemResponses.isEmpty()
                ? plan.getAvgCalories()
                : totalCal.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgProtein = itemResponses.isEmpty()
                ? plan.getAvgProtein()
                : totalProt.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgFat = itemResponses.isEmpty()
                ? plan.getAvgFat()
                : totalFat.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgCarbs = itemResponses.isEmpty()
                ? plan.getAvgCarbs()
                : totalCarbs.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgDailyFiberG = itemResponses.isEmpty()
                ? BigDecimal.ZERO
                : totalFiber.divide(daysBd, 2, RoundingMode.HALF_UP);
        BigDecimal avgDailyTefKcal = NutritionCalculator.calculateTefKcal(
                avgProtein, avgFat, avgCarbs, avgDailyFiberG
        );
        BigDecimal avgDailyEffectiveKcal = NutritionCalculator.calculateEffectiveKcal(
                avgCalories, avgDailyTefKcal
        );

        List<ShoppingCartItemResponse> cartResponses = plan.getCartItems().stream()
                .map(this::toCartItemResponse)
                .sorted(CART_ITEM_RESPONSE_COMPARATOR)
                .toList();

        NutritionProfile currentProfile = plan.getUser() != null && plan.getUser().getId() != null
                ? profileRepository.findByUserId(plan.getUser().getId()).orElse(null)
                : null;
        BigDecimal budgetLimitUah = plan.getBudgetLimitUah();
        if (budgetLimitUah == null && currentProfile != null) {
            budgetLimitUah = currentProfile.getMaxWeeklyBudgetUah();
        }
        List<PlanWarningDto> warnings = currentWarnings(deserializeWarnings(plan.getWarningsJson()), itemResponses,
                avgCalories, plan.cartTotalUah(), budgetLimitUah, currentProfile);

        return new MealPlanResponse(
                plan.getId(),
                plan.getStartDate(),
                plan.getStatus(),
                plan.cartTotalUah(),
                budgetLimitUah,
                avgCalories,
                avgProtein,
                avgFat,
                avgCarbs,
                avgDailyFiberG,
                avgDailyTefKcal,
                avgDailyEffectiveKcal,
                plan.getTotalCookTimeMin(),
                warnings,
                infeasibilityReport,
                itemResponses,
                dayResponses,
                cartResponses,
                plan.getCreatedAt(),
                plan.getPurchasedAt(),
                offerSyncService.priceSourceLabel(),
                plan.isAcceptedOverBudget()
        );
    }

    private ShoppingCartItemResponse toCartItemResponse(ShoppingCartItem c) {
        Product p = c.getProduct();
        ShelfLifeCategory shelfLife = effectiveShelfLife(p);
        int packages = c.getPackagesToBuy() != null ? c.getPackagesToBuy() : 0;
        List<CartOfferLineResponse> offers;
        if (!c.getOfferLines().isEmpty()) {
            offers = c.getOfferLines().stream()
                    .map(l -> new CartOfferLineResponse(
                            l.getOffer() != null ? l.getOffer().getId() : null,
                            l.getTitle(),
                            l.getPackageSizeG(),
                            l.getUnitPriceUah(),
                            l.getOldPriceUah(),
                            l.getOldPriceUah() != null && l.getOldPriceUah().compareTo(l.getUnitPriceUah()) > 0,
                            l.getPackagesToBuy(),
                            l.getTotalCostUah(),
                            Boolean.TRUE.equals(l.getIsPriceStale()),
                            Boolean.TRUE.equals(l.getIsWeighted()),
                            l.getOffer() != null ? l.getOffer().productUrl() : null,
                            null,
                            l.getOffer() == null))
                    .toList();
        } else if (packages > 0) {
            // Старий план без знімків пропозицій: одна упаковка каталогу
            offers = List.of(new CartOfferLineResponse(null, p.getName(), p.getPackageSizeG(), p.getPriceUah(), null,
                    false, packages, c.getTotalCostUah(), Boolean.TRUE.equals(c.getIsPriceStale()), p.isWeighted(),
                    null, null, true));
        } else {
            offers = List.of();
        }
        int purchasedG = offers.stream().mapToInt(o -> o.packageSizeG() * o.packagesToBuy()).sum();
        // Старі поля: одна пропозиція, з неї; кілька: null; нічого не куплено: упаковка каталогу
        Integer packageSizeG = offers.size() > 1 ? null
                : offers.size() == 1 ? Integer.valueOf(offers.get(0).packageSizeG()) : p.getPackageSizeG();
        BigDecimal unitPriceUah = offers.size() > 1 ? null
                : offers.size() == 1 ? offers.get(0).unitPriceUah() : p.getPriceUah();
        return new ShoppingCartItemResponse(
                c.getId(),
                p.getId(),
                p.getName(),
                packageSizeG,
                unitPriceUah,
                packages,
                c.getTotalNeededG(),
                c.getPantryUsedG(),
                c.getLeftoverG(),
                c.getTotalCostUah(),
                Boolean.TRUE.equals(c.getIsPriceStale()),
                shelfLife == ShelfLifeCategory.SHORT,
                shelfLife,
                p.getDisplayUnit() != null ? p.getDisplayUnit() : "г",
                p.getUnitWeightG() != null && p.getUnitWeightG() > 0 ? p.getUnitWeightG() : 1,
                p.isWeighted(),
                purchasedG,
                offers
        );
    }

    private String serializeAdjustments(Map<Long, Integer> adjustments) {
        if (adjustments == null || adjustments.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(adjustments);
        } catch (Exception e) {
            log.warn("Failed to serialize adjustments", e);
            return null;
        }
    }

    private Map<Long, Integer> deserializeAdjustments(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to deserialize adjustmentsJson", e);
            return Map.of();
        }
    }

    private String serializeWarnings(List<PlanWarningDto> warnings) {
        try {
            return objectMapper.writeValueAsString(warnings == null ? List.of() : warnings);
        } catch (Exception e) {
            log.warn("Failed to serialize warnings", e);
            return "[]";
        }
    }

    private List<PlanWarningDto> deserializeWarnings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to deserialize warningsJson", e);
            return List.of();
        }
    }

    private record CalculatedCartLine(
            Product product,
            int packagesToBuy,
            int totalNeededG,
            int pantryUsedG,
            int leftoverG,
            BigDecimal totalCostUah,
            boolean isPriceStale,
            int purchasedG,
            List<Pick> picks
    ) {}

    private record CartCalculation(
            BigDecimal totalCostUah,
            int totalLeftoverG,
            int perishableLeftoverG,
            List<CalculatedCartLine> items,
            Map<Long, ProductOffer> offerEntities
    ) {}
}

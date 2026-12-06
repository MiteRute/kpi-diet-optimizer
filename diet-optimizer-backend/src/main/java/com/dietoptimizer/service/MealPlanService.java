package com.dietoptimizer.service;

import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.plan.*;
import com.dietoptimizer.dto.plan.SwapPreviewResponse.DailyMacrosDto;
import com.dietoptimizer.model.*;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import com.dietoptimizer.optimization.DietOptimizationSolver;
import com.dietoptimizer.optimization.NutritionCalculator;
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
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class MealPlanService {

    private static final int DAYS = 7;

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
        if (product.getShelfLifeCategory() != null) {
            return product.getShelfLifeCategory();
        }
        return Boolean.TRUE.equals(product.getIsPerishable()) ? ShelfLifeCategory.SHORT : ShelfLifeCategory.LONG;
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

    @Transactional
    public MealPlanResponse generatePlan(Long userId, LocalDate requestedStartDate) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));
        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Спочатку необхідно налаштувати профіль харчування"));

        List<Product> products = productRepository.findAllByOrderByIdAsc();
        List<Recipe> recipes = recipeRepository.findAllWithIngredients();
        List<PantryItem> pantryItems = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId);

        Map<Long, Product> productById = products.stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<Long, Recipe> recipeById = recipes.stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity()));
        Map<Long, Integer> pantryMap = pantryItems.stream()
                .collect(Collectors.toMap(pi -> pi.getProduct().getId(), PantryItem::getQuantityG, Integer::sum));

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
                            priceProvider.isPriceStale(p),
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

        DietOptimizationInput input = new DietOptimizationInput(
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
                pantryMap
        );

        DietOptimizationResult result = solver.solve(input);
        // Plan week is always Monday..Sunday (PlanWeek): requested date -> its Monday, no date -> default rule
        LocalDate startDate = PlanWeek.resolveStart(requestedStartDate, LocalDate.now(PlanWeek.PLAN_ZONE));

        if (result.status() == PlanStatus.INFEASIBLE) {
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
                    false,
                    List.of(),
                    result.infeasibilityReport(),
                    List.of(),
                    List.of(),
                    List.of(),
                    null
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
                .status(PlanStatus.FEASIBLE)
                .leftoversCarriedOver(false)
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
            plan.getCartItems().add(ShoppingCartItem.builder()
                    .plan(plan)
                    .product(productById.get(line.productId()))
                    .packagesToBuy(line.packagesToBuy())
                    .totalNeededG(line.totalNeededG())
                    .pantryUsedG(line.pantryUsedG())
                    .leftoverG(line.leftoverG())
                    .totalCostUah(line.totalCostUah())
                    .isPriceStale(line.isPriceStale())
                    .build());
        }

        MealPlan saved = mealPlanRepository.save(plan);
        return toPlanResponse(saved, null);
    }

    @Transactional(readOnly = true)
    public List<MealPlanSummaryResponse> listPlans(Long userId) {
        return mealPlanRepository.findByUserIdAndStatusNotOrderByCreatedAtDesc(userId, PlanStatus.INFEASIBLE).stream()
                .map(p -> new MealPlanSummaryResponse(
                        p.getId(),
                        p.getStartDate(),
                        p.getStatus(),
                        p.getTotalCostUah(),
                        p.getAvgCalories(),
                        p.getAvgProtein(),
                        p.getAvgFat(),
                        p.getAvgCarbs(),
                        p.getTotalCookTimeMin(),
                        p.getCreatedAt()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public MealPlanResponse getPlan(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        return toPlanResponse(plan, null);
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
        mealPlanRepository.delete(plan);
    }

    @Transactional(readOnly = true)
    public SwapPreviewResponse previewSwap(Long userId, Long planId, Long itemId, Long newRecipeId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        MealPlanItem targetItem = mealPlanItemRepository.findByIdAndPlanId(itemId, plan.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Позицію плану харчування не знайдено"));
        Recipe newRecipe = recipeRepository.findByIdWithIngredients(newRecipeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Рецепт не знайдено: " + newRecipeId));

        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);
        Map<Long, Integer> pantryMap = loadPantryMap(userId);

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
                .map(c -> {
                    Product p = c.product();
                    ShelfLifeCategory shelfLife = effectiveShelfLife(p);
                    return new ShoppingCartItemResponse(
                            null,
                            p.getId(),
                            p.getName(),
                            p.getPackageSizeG(),
                            p.getPriceUah(),
                            c.packagesToBuy(),
                            c.totalNeededG(),
                            c.pantryUsedG(),
                            c.leftoverG(),
                            c.totalCostUah(),
                            c.isPriceStale(),
                            shelfLife == ShelfLifeCategory.SHORT,
                            shelfLife,
                            p.getDisplayUnit() != null ? p.getDisplayUnit() : "г",
                            p.getUnitWeightG() != null && p.getUnitWeightG() > 0 ? p.getUnitWeightG() : 1,
                            p.isWeighted()
                    );
                })
                .sorted(CART_ITEM_RESPONSE_COMPARATOR)
                .toList();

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
                projectedCartResponses
        );
    }

    @Transactional
    public MealPlanResponse confirmSwap(Long userId, Long planId, Long itemId, Long newRecipeId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        MealPlanItem targetItem = mealPlanItemRepository.findByIdAndPlanId(itemId, plan.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Позицію плану харчування не знайдено"));
        Recipe newRecipe = recipeRepository.findByIdWithIngredients(newRecipeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Рецепт не знайдено: " + newRecipeId));

        targetItem.setRecipe(newRecipe);
        targetItem.setAdjustmentsJson(null);

        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);
        Map<Long, Integer> pantryMap = loadPantryMap(userId);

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

        if (profile != null) {
            for (Map.Entry<Integer, Integer> dayEntry : cookTimeByDay.entrySet()) {
                if (dayEntry.getValue() > profile.getMaxCookTimeMin()) {
                    warnings.add(new PlanWarningDto(
                            "COOK_TIME_EXCEEDED",
                            String.format("День %d: сумарний час готування %d хв перевищує денний ліміт (%d хв/день).",
                                    dayEntry.getKey(), dayEntry.getValue(), profile.getMaxCookTimeMin()),
                            dayEntry.getKey(),
                            null,
                            null
                    ));
                }
            }
        }

        // Recalculate shopping cart packages, pantry usage, leftovers, and cost
        CartCalculation recalculated = recalculateCart(plan.getItems(), null, null, pantryMap);
        plan.getCartItems().clear();
        List<String> staleProductNames = new ArrayList<>();
        for (CalculatedCartLine line : recalculated.items()) {
            plan.getCartItems().add(ShoppingCartItem.builder()
                    .plan(plan)
                    .product(line.product())
                    .packagesToBuy(line.packagesToBuy())
                    .totalNeededG(line.totalNeededG())
                    .pantryUsedG(line.pantryUsedG())
                    .leftoverG(line.leftoverG())
                    .totalCostUah(line.totalCostUah())
                    .isPriceStale(line.isPriceStale())
                    .build());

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
        plan.setTotalCostUah(recalculated.totalCostUah());
        plan.setAvgCalories(totalCal.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setAvgProtein(totalProt.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setAvgFat(totalFat.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setAvgCarbs(totalCarbs.divide(daysBd, 2, RoundingMode.HALF_UP));
        plan.setTotalCookTimeMin(totalCookTime);
        plan.setWarningsJson(serializeWarnings(warnings));

        MealPlan saved = mealPlanRepository.save(plan);
        return toPlanResponse(saved, null);
    }

    @Transactional
    public RefreshPricesResponse refreshCartPrices(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);

        BigDecimal previousTotal = plan.getTotalCostUah();
        List<Product> cartProducts = plan.getCartItems().stream()
                .map(ShoppingCartItem::getProduct)
                .distinct()
                .toList();

        OfferSyncResult refreshResult = offerSyncService.syncOffers(cartProducts);

        BigDecimal newTotal = BigDecimal.ZERO;
        boolean hasStaleItems = false;

        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            Product product = cartItem.getProduct();
            BigDecimal lineCost = product.getPriceUah()
                    .multiply(BigDecimal.valueOf(cartItem.getPackagesToBuy()))
                    .setScale(2, RoundingMode.HALF_UP);
            boolean stale = priceProvider.isPriceStale(product);
            cartItem.setTotalCostUah(lineCost);
            cartItem.setIsPriceStale(stale);
            newTotal = newTotal.add(lineCost);
            if (stale && cartItem.getPackagesToBuy() > 0) {
                hasStaleItems = true;
            }
        }
        newTotal = newTotal.setScale(2, RoundingMode.HALF_UP);
        plan.setTotalCostUah(newTotal);

        BigDecimal maxBudget = profile != null ? profile.getMaxWeeklyBudgetUah() : null;
        boolean exceedsBudget = maxBudget != null && newTotal.compareTo(maxBudget) > 0;

        List<PlanWarningDto> warnings = deserializeWarnings(plan.getWarningsJson()).stream()
                .filter(w -> !"STALE_PRICE".equals(w.code()) && !"BUDGET_EXCEEDED".equals(w.code()))
                .collect(Collectors.toCollection(ArrayList::new));

        List<String> staleNames = new ArrayList<>();
        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            if (Boolean.TRUE.equals(cartItem.getIsPriceStale()) && cartItem.getPackagesToBuy() > 0) {
                staleNames.add(cartItem.getProduct().getName());
            }
        }
        if (!staleNames.isEmpty()) {
            warnings.add(DietOptimizationSolver.buildConsolidatedStalePriceWarning(staleNames));
        }

        String warningMessage = null;
        if (exceedsBudget) {
            warningMessage = String.format(
                    "Оновлена вартість кошика (%s ₴) перевищує ваш тижневий бюджет (%s ₴) на %s ₴.",
                    newTotal, maxBudget, newTotal.subtract(maxBudget).setScale(2, RoundingMode.HALF_UP)
            );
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
                cartResponses
        );
    }

    @Transactional
    public CarryOverLeftoversResponse carryOverLeftovers(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);

        if (Boolean.TRUE.equals(plan.getLeftoversCarriedOver())) {
            List<PantryItemResponse> currentPantry = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                    .map(pi -> new PantryItemResponse(
                            pi.getId(),
                            pi.getProduct().getId(),
                            pi.getProduct().getName(),
                            pi.getProduct().getPackageSizeG(),
                            pi.getQuantityG()
                    ))
                    .toList();
            return new CarryOverLeftoversResponse(
                    plan.getId(),
                    true,
                    0,
                    0,
                    currentPantry
            );
        }

        User user = plan.getUser() != null
                ? plan.getUser()
                : userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));

        List<PantryItem> existingPantry = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId);
        Map<Long, PantryItem> pantryByProductId = new LinkedHashMap<>();
        for (PantryItem pi : existingPantry) {
            pantryByProductId.put(pi.getProduct().getId(), pi);
        }

        int carriedItemsCount = 0;
        int totalCarriedGrams = 0;
        List<PantryItem> toSave = new ArrayList<>();

        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            int leftover = cartItem.getLeftoverG() != null ? cartItem.getLeftoverG() : 0;
            if (leftover <= 0) {
                continue;
            }
            Product prod = cartItem.getProduct();
            ShelfLifeCategory shelfLife = effectiveShelfLife(prod);
            if (shelfLife != ShelfLifeCategory.MEDIUM && shelfLife != ShelfLifeCategory.LONG) {
                continue;
            }

            PantryItem existing = pantryByProductId.get(prod.getId());
            if (existing != null) {
                existing.setQuantityG(existing.getQuantityG() + leftover);
                toSave.add(existing);
            } else {
                PantryItem created = PantryItem.builder()
                        .user(user)
                        .product(prod)
                        .quantityG(leftover)
                        .build();
                pantryByProductId.put(prod.getId(), created);
                toSave.add(created);
            }
            carriedItemsCount++;
            totalCarriedGrams += leftover;
        }

        if (!toSave.isEmpty()) {
            pantryItemRepository.saveAll(toSave);
            pantryItemRepository.flush();
        }

        plan.setLeftoversCarriedOver(true);
        mealPlanRepository.save(plan);

        List<PantryItemResponse> updatedPantry = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .map(pi -> new PantryItemResponse(
                        pi.getId(),
                        pi.getProduct().getId(),
                        pi.getProduct().getName(),
                        pi.getProduct().getPackageSizeG(),
                        pi.getQuantityG()
                ))
                .toList();

        return new CarryOverLeftoversResponse(
                plan.getId(),
                false,
                carriedItemsCount,
                totalCarriedGrams,
                updatedPantry
        );
    }

    private MealPlan getOwnedPlan(Long userId, Long planId) {
        return mealPlanRepository.findByIdAndUserId(planId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "План харчування не знайдено"));
    }

    private Map<Long, Integer> loadPantryMap(Long userId) {
        return pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .collect(Collectors.toMap(pi -> pi.getProduct().getId(), PantryItem::getQuantityG, Integer::sum));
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
            Map<Long, Integer> pantryMap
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

        List<CalculatedCartLine> lines = new ArrayList<>();
        BigDecimal totalCost = BigDecimal.ZERO;
        int totalLeftover = 0;
        int perishableLeftover = 0;

        List<Long> sortedProductIds = neededByProductId.keySet().stream().sorted().toList();
        for (Long prodId : sortedProductIds) {
            Product prod = productById.get(prodId);
            int totalNeeded = neededByProductId.get(prodId);
            int pantryAvailable = Math.max(0, pantryMap.getOrDefault(prodId, 0));
            int pantryUsed = Math.min(totalNeeded, pantryAvailable);
            int deficit = totalNeeded - pantryUsed;
            int packagesToBuy = deficit == 0 ? 0 : (deficit + prod.getPackageSizeG() - 1) / prod.getPackageSizeG();
            int leftover = packagesToBuy * prod.getPackageSizeG() + pantryUsed - totalNeeded;
            BigDecimal lineCost = prod.getPriceUah()
                    .multiply(BigDecimal.valueOf(packagesToBuy))
                    .setScale(2, RoundingMode.HALF_UP);

            totalCost = totalCost.add(lineCost);
            totalLeftover += leftover;
            if (effectiveShelfLife(prod) == ShelfLifeCategory.SHORT) {
                perishableLeftover += leftover;
            }

            lines.add(new CalculatedCartLine(
                    prod,
                    packagesToBuy,
                    totalNeeded,
                    pantryUsed,
                    leftover,
                    lineCost,
                    priceProvider.isPriceStale(prod)
            ));
        }

        return new CartCalculation(totalCost.setScale(2, RoundingMode.HALF_UP), totalLeftover, perishableLeftover, lines);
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

        BigDecimal budgetLimitUah = plan.getBudgetLimitUah();
        if (budgetLimitUah == null && plan.getUser() != null && plan.getUser().getId() != null) {
            budgetLimitUah = profileRepository.findByUserId(plan.getUser().getId())
                    .map(NutritionProfile::getMaxWeeklyBudgetUah)
                    .orElse(null);
        }

        return new MealPlanResponse(
                plan.getId(),
                plan.getStartDate(),
                plan.getStatus(),
                plan.getTotalCostUah(),
                budgetLimitUah,
                avgCalories,
                avgProtein,
                avgFat,
                avgCarbs,
                avgDailyFiberG,
                avgDailyTefKcal,
                avgDailyEffectiveKcal,
                plan.getTotalCookTimeMin(),
                Boolean.TRUE.equals(plan.getLeftoversCarriedOver()),
                deserializeWarnings(plan.getWarningsJson()),
                infeasibilityReport,
                itemResponses,
                dayResponses,
                cartResponses,
                plan.getCreatedAt()
        );
    }

    private ShoppingCartItemResponse toCartItemResponse(ShoppingCartItem c) {
        Product p = c.getProduct();
        ShelfLifeCategory shelfLife = effectiveShelfLife(p);
        return new ShoppingCartItemResponse(
                c.getId(),
                p.getId(),
                p.getName(),
                p.getPackageSizeG(),
                p.getPriceUah(),
                c.getPackagesToBuy(),
                c.getTotalNeededG(),
                c.getPantryUsedG(),
                c.getLeftoverG(),
                c.getTotalCostUah(),
                Boolean.TRUE.equals(c.getIsPriceStale()),
                shelfLife == ShelfLifeCategory.SHORT,
                shelfLife,
                p.getDisplayUnit() != null ? p.getDisplayUnit() : "г",
                p.getUnitWeightG() != null && p.getUnitWeightG() > 0 ? p.getUnitWeightG() : 1,
                p.isWeighted()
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
            boolean isPriceStale
    ) {}

    private record CartCalculation(
            BigDecimal totalCostUah,
            int totalLeftoverG,
            int perishableLeftoverG,
            List<CalculatedCartLine> items
    ) {}
}

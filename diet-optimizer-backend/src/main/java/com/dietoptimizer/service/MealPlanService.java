package com.dietoptimizer.service;

import com.dietoptimizer.dto.plan.*;
import com.dietoptimizer.dto.plan.SwapPreviewResponse.DailyMacrosDto;
import com.dietoptimizer.model.*;
import com.dietoptimizer.model.enums.PlanStatus;
import com.dietoptimizer.optimization.DietOptimizationInput;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import com.dietoptimizer.optimization.DietOptimizationSolver;
import com.dietoptimizer.price.PriceProvider;
import com.dietoptimizer.price.PriceProvider.PriceRefreshResult;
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

    @Transactional
    public MealPlanResponse generatePlan(Long userId, LocalDate requestedStartDate) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        NutritionProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nutrition profile must be configured first"));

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
                .map(p -> new ProductData(
                        p.getId(),
                        p.getName(),
                        p.getPackageSizeG(),
                        p.getPriceUah(),
                        p.getCaloriesPer100g(),
                        p.getProteinPer100g(),
                        p.getFatPer100g(),
                        p.getCarbsPer100g(),
                        priceProvider.isPriceStale(p)
                ))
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
        LocalDate startDate = requestedStartDate != null ? requestedStartDate : LocalDate.now();

        if (result.status() == PlanStatus.INFEASIBLE) {
            return new MealPlanResponse(
                    null,
                    startDate,
                    PlanStatus.INFEASIBLE,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    0,
                    List.of(),
                    result.infeasibilityReport(),
                    List.of(),
                    List.of(),
                    null
            );
        }

        MealPlan plan = MealPlan.builder()
                .user(user)
                .startDate(startDate)
                .totalCostUah(result.totalCostUah())
                .avgCalories(result.avgCalories())
                .avgProtein(result.avgProtein())
                .avgFat(result.avgFat())
                .avgCarbs(result.avgCarbs())
                .totalCookTimeMin(result.totalCookTimeMin())
                .status(PlanStatus.FEASIBLE)
                .warningsJson(serializeWarnings(result.warnings()))
                .build();

        for (SelectedMeal meal : result.selectedMeals()) {
            plan.getItems().add(MealPlanItem.builder()
                    .plan(plan)
                    .dayOfWeek(meal.dayOfWeek())
                    .mealType(meal.mealType())
                    .slotIndex(meal.slotIndex())
                    .recipe(recipeById.get(meal.recipeId()))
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
        return mealPlanRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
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

    @Transactional
    public void deletePlan(Long userId, Long planId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        mealPlanRepository.delete(plan);
    }

    @Transactional(readOnly = true)
    public SwapPreviewResponse previewSwap(Long userId, Long planId, Long itemId, Long newRecipeId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        MealPlanItem targetItem = mealPlanItemRepository.findByIdAndPlanId(itemId, plan.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Meal plan item not found"));
        Recipe newRecipe = recipeRepository.findByIdWithIngredients(newRecipeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipe not found: " + newRecipeId));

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
        boolean exceedsBudget = profile != null
                && projectedCart.totalCostUah().compareTo(profile.getMaxWeeklyBudgetUah()) > 0;

        List<ShoppingCartItemResponse> projectedCartResponses = projectedCart.items().stream()
                .map(c -> new ShoppingCartItemResponse(
                        null,
                        c.product().getId(),
                        c.product().getName(),
                        c.product().getPackageSizeG(),
                        c.product().getPriceUah(),
                        c.packagesToBuy(),
                        c.totalNeededG(),
                        c.pantryUsedG(),
                        c.leftoverG(),
                        c.totalCostUah(),
                        c.isPriceStale()
                ))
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
                exceedsBudget,
                projectedCartResponses
        );
    }

    @Transactional
    public MealPlanResponse confirmSwap(Long userId, Long planId, Long itemId, Long newRecipeId) {
        MealPlan plan = getOwnedPlan(userId, planId);
        MealPlanItem targetItem = mealPlanItemRepository.findByIdAndPlanId(itemId, plan.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Meal plan item not found"));
        Recipe newRecipe = recipeRepository.findByIdWithIngredients(newRecipeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipe not found: " + newRecipeId));

        targetItem.setRecipe(newRecipe);

        NutritionProfile profile = profileRepository.findByUserId(userId).orElse(null);
        Map<Long, Integer> pantryMap = loadPantryMap(userId);

        // Recalculate macros & cook time across all 7 days
        BigDecimal totalCal = BigDecimal.ZERO;
        BigDecimal totalProt = BigDecimal.ZERO;
        BigDecimal totalFat = BigDecimal.ZERO;
        BigDecimal totalCarbs = BigDecimal.ZERO;
        int totalCookTime = 0;
        List<PlanWarningDto> warnings = new ArrayList<>();

        for (MealPlanItem item : plan.getItems()) {
            Recipe r = item.getRecipe();
            MacroTotals macros = catalogService.computeRecipeMacros(r);
            totalCal = totalCal.add(macros.calories());
            totalProt = totalProt.add(macros.protein());
            totalFat = totalFat.add(macros.fat());
            totalCarbs = totalCarbs.add(macros.carbs());
            totalCookTime += r.getCookTimeMin();

            if (profile != null && r.getCookTimeMin() > profile.getMaxCookTimeMin()) {
                warnings.add(new PlanWarningDto(
                        "COOK_TIME_EXCEEDED",
                        String.format("Day %d (%s): '%s' takes %d min (limit %d min).",
                                item.getDayOfWeek(), item.getMealType(), r.getName(),
                                r.getCookTimeMin(), profile.getMaxCookTimeMin()),
                        item.getDayOfWeek(),
                        r.getId(),
                        null
                ));
            }
        }

        // Recalculate shopping cart packages, pantry usage, leftovers, and cost
        CartCalculation recalculated = recalculateCart(plan.getItems(), null, null, pantryMap);
        plan.getCartItems().clear();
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
                warnings.add(new PlanWarningDto(
                        "STALE_PRICE",
                        String.format("Price for '%s' is older than 7 days and may be outdated.", line.product().getName()),
                        null,
                        null,
                        line.product().getId()
                ));
            }
        }

        if (profile != null && recalculated.totalCostUah().compareTo(profile.getMaxWeeklyBudgetUah()) > 0) {
            warnings.add(new PlanWarningDto(
                    "BUDGET_EXCEEDED",
                    String.format("Updated cart total (%s UAH) exceeds weekly budget (%s UAH).",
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

        PriceRefreshResult refreshResult = priceProvider.refreshPrices(cartProducts);
        productRepository.saveAll(refreshResult.updatedProducts());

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

        // Refresh warnings list for stale prices & budget exceeded
        List<PlanWarningDto> warnings = deserializeWarnings(plan.getWarningsJson()).stream()
                .filter(w -> !"STALE_PRICE".equals(w.code()) && !"BUDGET_EXCEEDED".equals(w.code()))
                .collect(Collectors.toCollection(ArrayList::new));

        for (ShoppingCartItem cartItem : plan.getCartItems()) {
            if (Boolean.TRUE.equals(cartItem.getIsPriceStale()) && cartItem.getPackagesToBuy() > 0) {
                warnings.add(new PlanWarningDto(
                        "STALE_PRICE",
                        String.format("Price for '%s' is older than 7 days (fallback snapshot).", cartItem.getProduct().getName()),
                        null,
                        null,
                        cartItem.getProduct().getId()
                ));
            }
        }

        String warningMessage = null;
        if (exceedsBudget) {
            warningMessage = String.format(
                    "Refreshed cart total (%s UAH) exceeds your weekly budget (%s UAH) by %s UAH.",
                    newTotal, maxBudget, newTotal.subtract(maxBudget).setScale(2, RoundingMode.HALF_UP)
            );
            warnings.add(new PlanWarningDto("BUDGET_EXCEEDED", warningMessage, null, null, null));
        } else if (refreshResult.usedFallbackSnapshot() && hasStaleItems) {
            warningMessage = "Live price source unavailable; fallback snapshot contains prices older than 7 days.";
        }

        plan.setWarningsJson(serializeWarnings(warnings));
        mealPlanRepository.save(plan);

        List<ShoppingCartItemResponse> cartResponses = plan.getCartItems().stream()
                .map(this::toCartItemResponse)
                .toList();

        return new RefreshPricesResponse(
                plan.getId(),
                previousTotal,
                newTotal,
                newTotal.subtract(previousTotal).setScale(2, RoundingMode.HALF_UP),
                maxBudget,
                exceedsBudget,
                refreshResult.usedFallbackSnapshot(),
                warningMessage,
                cartResponses
        );
    }

    private MealPlan getOwnedPlan(Long userId, Long planId) {
        return mealPlanRepository.findByIdAndUserId(planId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Meal plan not found"));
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
            Recipe r = (overrideItemId != null && overrideItemId.equals(item.getId()))
                    ? overrideRecipe
                    : item.getRecipe();
            MacroTotals macros = catalogService.computeRecipeMacros(r);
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
            Recipe r = (overrideItemId != null && overrideItemId.equals(item.getId()))
                    ? overrideRecipe
                    : item.getRecipe();
            for (RecipeIngredient ing : r.getIngredients()) {
                Product prod = ing.getProduct();
                productById.put(prod.getId(), prod);
                neededByProductId.merge(prod.getId(), ing.getAmountG(), Integer::sum);
            }
        }

        List<CalculatedCartLine> lines = new ArrayList<>();
        BigDecimal totalCost = BigDecimal.ZERO;
        int totalLeftover = 0;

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

        return new CartCalculation(totalCost.setScale(2, RoundingMode.HALF_UP), totalLeftover, lines);
    }

    private MealPlanResponse toPlanResponse(MealPlan plan, InfeasibilityReportDto infeasibilityReport) {
        List<MealPlanItemResponse> itemResponses = plan.getItems().stream()
                .map(item -> {
                    Recipe r = item.getRecipe();
                    MacroTotals macros = catalogService.computeRecipeMacros(r);
                    return new MealPlanItemResponse(
                            item.getId(),
                            item.getDayOfWeek(),
                            item.getMealType(),
                            item.getSlotIndex(),
                            r.getId(),
                            r.getName(),
                            r.getPrepType(),
                            r.getCookTimeMin(),
                            r.getPortionWeightG(),
                            macros.calories(),
                            macros.protein(),
                            macros.fat(),
                            macros.carbs()
                    );
                })
                .toList();

        List<ShoppingCartItemResponse> cartResponses = plan.getCartItems().stream()
                .map(this::toCartItemResponse)
                .toList();

        return new MealPlanResponse(
                plan.getId(),
                plan.getStartDate(),
                plan.getStatus(),
                plan.getTotalCostUah(),
                plan.getAvgCalories(),
                plan.getAvgProtein(),
                plan.getAvgFat(),
                plan.getAvgCarbs(),
                plan.getTotalCookTimeMin(),
                deserializeWarnings(plan.getWarningsJson()),
                infeasibilityReport,
                itemResponses,
                cartResponses,
                plan.getCreatedAt()
        );
    }

    private ShoppingCartItemResponse toCartItemResponse(ShoppingCartItem c) {
        Product p = c.getProduct();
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
                Boolean.TRUE.equals(c.getIsPriceStale())
        );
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
            List<CalculatedCartLine> items
    ) {}
}

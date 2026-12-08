package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record DietOptimizationInput(
        int targetCalories,
        int minProtein,
        int maxProtein,
        int minFat,
        int maxFat,
        int minCarbs,
        int maxCarbs,
        BigDecimal maxWeeklyBudgetUah,
        int maxCookTimeMin,
        int mealsPerDay,
        Set<PrepType> allowedPrepTypes,
        Set<Long> excludedProductIds,
        int priorityCost,
        int priorityMacros,
        int priorityTime,
        int priorityVariety,
        List<ProductData> products,
        List<RecipeData> recipes,
        Map<Long, Integer> pantryGramsByProductId,
        List<OfferData> offers,
        /**
         * Скільки перших днів плану (0..7) запас продукту ще придатний: запас з терміном E покриває лише
         * страви днів не пізніше E. Немає ключа = усі 7 днів (тривале зберігання).
         */
        Map<Long, Integer> pantryUsableDaysByProductId
) {
    /** Вхід без обмеження запасів за днями: кожен запас придатний увесь тиждень. */
    public DietOptimizationInput(
            int targetCalories,
            int minProtein,
            int maxProtein,
            int minFat,
            int maxFat,
            int minCarbs,
            int maxCarbs,
            BigDecimal maxWeeklyBudgetUah,
            int maxCookTimeMin,
            int mealsPerDay,
            Set<PrepType> allowedPrepTypes,
            Set<Long> excludedProductIds,
            int priorityCost,
            int priorityMacros,
            int priorityTime,
            int priorityVariety,
            List<ProductData> products,
            List<RecipeData> recipes,
            Map<Long, Integer> pantryGramsByProductId,
            List<OfferData> offers
    ) {
        this(targetCalories, minProtein, maxProtein, minFat, maxFat, minCarbs, maxCarbs, maxWeeklyBudgetUah,
                maxCookTimeMin, mealsPerDay, allowedPrepTypes, excludedProductIds, priorityCost, priorityMacros,
                priorityTime, priorityVariety, products, recipes, pantryGramsByProductId, offers, Map.of());
    }

    /** Днів плану, у які запас продукту ще придатний (0..7). */
    public int pantryUsableDays(Long productId) {
        if (pantryUsableDaysByProductId == null) {
            return 7;
        }
        return Math.max(0, Math.min(7, pantryUsableDaysByProductId.getOrDefault(productId, 7)));
    }

    /** Вхід без реальних пропозицій: кожен продукт купується резервною упаковкою каталогу. */
    public DietOptimizationInput(
            int targetCalories,
            int minProtein,
            int maxProtein,
            int minFat,
            int maxFat,
            int minCarbs,
            int maxCarbs,
            BigDecimal maxWeeklyBudgetUah,
            int maxCookTimeMin,
            int mealsPerDay,
            Set<PrepType> allowedPrepTypes,
            Set<Long> excludedProductIds,
            int priorityCost,
            int priorityMacros,
            int priorityTime,
            int priorityVariety,
            List<ProductData> products,
            List<RecipeData> recipes,
            Map<Long, Integer> pantryGramsByProductId
    ) {
        this(targetCalories, minProtein, maxProtein, minFat, maxFat, minCarbs, maxCarbs, maxWeeklyBudgetUah,
                maxCookTimeMin, mealsPerDay, allowedPrepTypes, excludedProductIds, priorityCost, priorityMacros,
                priorityTime, priorityVariety, products, recipes, pantryGramsByProductId, List.of());
    }

    /**
     * Реальна пропозиція магазину для продукту (або синтетична резервна пропозиція каталогу,
     * {@code isCatalogFallback = true}, {@code offerId = null}).
     * {@code maxPackages} — скільки упаковок є на складі магазину ({@code stock}); null — без обмеження.
     */
    public record OfferData(
            Long offerId,
            Long productId,
            String title,
            int packageSizeG,
            BigDecimal priceUah,
            BigDecimal oldPriceUah,
            boolean isWeighted,
            boolean isPriceStale,
            boolean isCatalogFallback,
            Integer maxPackages
    ) {
        public OfferData(Long offerId, Long productId, String title, int packageSizeG, BigDecimal priceUah,
                         BigDecimal oldPriceUah, boolean isWeighted, boolean isPriceStale, boolean isCatalogFallback) {
            this(offerId, productId, title, packageSizeG, priceUah, oldPriceUah, isWeighted, isPriceStale,
                    isCatalogFallback, null);
        }

        /** Та сама пропозиція без обмеження залишком. */
        public OfferData withoutStockLimit() {
            return maxPackages == null ? this : new OfferData(offerId, productId, title, packageSizeG, priceUah,
                    oldPriceUah, isWeighted, isPriceStale, isCatalogFallback, null);
        }

        public long priceKop() {
            return priceUah.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        }

        /** Резервна пропозиція з полів продукту каталогу. */
        public static OfferData catalogFallback(ProductData p) {
            return new OfferData(null, p.id(), p.name(), p.packageSizeG(), p.priceUah(), null,
                    p.isWeighted(), p.isPriceStale(), true);
        }
    }

    public record ProductData(
            Long id,
            String name,
            int packageSizeG,
            BigDecimal priceUah,
            BigDecimal caloriesPer100g,
            BigDecimal proteinPer100g,
            BigDecimal fatPer100g,
            BigDecimal carbsPer100g,
            BigDecimal fiberPer100g,
            boolean isPriceStale,
            boolean isPerishable,
            ShelfLifeCategory shelfLifeCategory,
            String displayUnit,
            int unitWeightG,
            boolean isWeighted
    ) {
        public ProductData(
                Long id,
                String name,
                int packageSizeG,
                BigDecimal priceUah,
                BigDecimal caloriesPer100g,
                BigDecimal proteinPer100g,
                BigDecimal fatPer100g,
                BigDecimal carbsPer100g,
                BigDecimal fiberPer100g,
                boolean isPriceStale,
                boolean isPerishable,
                ShelfLifeCategory shelfLifeCategory,
                String displayUnit,
                int unitWeightG
        ) {
            this(
                    id, name, packageSizeG, priceUah,
                    caloriesPer100g, proteinPer100g, fatPer100g, carbsPer100g, fiberPer100g,
                    isPriceStale, isPerishable, shelfLifeCategory, displayUnit, unitWeightG, false
            );
        }

        public ProductData(
                Long id,
                String name,
                int packageSizeG,
                BigDecimal priceUah,
                BigDecimal caloriesPer100g,
                BigDecimal proteinPer100g,
                BigDecimal fatPer100g,
                BigDecimal carbsPer100g,
                boolean isPriceStale,
                boolean isPerishable,
                ShelfLifeCategory shelfLifeCategory,
                String displayUnit,
                int unitWeightG
        ) {
            this(
                    id, name, packageSizeG, priceUah,
                    caloriesPer100g, proteinPer100g, fatPer100g, carbsPer100g, BigDecimal.ZERO,
                    isPriceStale, isPerishable, shelfLifeCategory, displayUnit, unitWeightG, false
            );
        }

        public ProductData(
                Long id,
                String name,
                int packageSizeG,
                BigDecimal priceUah,
                BigDecimal caloriesPer100g,
                BigDecimal proteinPer100g,
                BigDecimal fatPer100g,
                BigDecimal carbsPer100g,
                boolean isPriceStale,
                boolean isPerishable
        ) {
            this(
                    id, name, packageSizeG, priceUah,
                    caloriesPer100g, proteinPer100g, fatPer100g, carbsPer100g, BigDecimal.ZERO,
                    isPriceStale, isPerishable,
                    isPerishable ? ShelfLifeCategory.SHORT : ShelfLifeCategory.LONG,
                    "г",
                    1
            );
        }

        public BigDecimal effectiveFiberPer100g() {
            return NutritionCalculator.clampFiber(carbsPer100g, fiberPer100g);
        }

        public long priceKop() {
            return priceUah.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        }
    }

    public record IngredientData(
            Long productId,
            int amountG
    ) {}

    public record RecipeData(
            Long id,
            String name,
            MealType mealType,
            PrepType prepType,
            int cookTimeMin,
            int portionWeightG,
            List<IngredientData> ingredients
    ) {}
}

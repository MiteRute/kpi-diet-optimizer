package com.dietoptimizer.service;

import com.dietoptimizer.dto.catalog.ProductResponse;
import com.dietoptimizer.dto.catalog.RecipeIngredientResponse;
import com.dietoptimizer.dto.catalog.RecipeResponse;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.Recipe;
import com.dietoptimizer.model.RecipeIngredient;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.NutritionCalculator;
import com.dietoptimizer.price.PriceProvider;
import com.dietoptimizer.repository.ProductRepository;
import com.dietoptimizer.repository.RecipeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final ProductRepository productRepository;
    private final RecipeRepository recipeRepository;
    private final PriceProvider priceProvider;

    @Transactional(readOnly = true)
    public List<ProductResponse> getProducts(String query) {
        List<Product> products = (query == null || query.isBlank())
                ? productRepository.findAllByOrderByIdAsc()
                : productRepository.findByNameContainingIgnoreCaseOrderByNameAsc(query.trim());

        return products.stream()
                .map(this::toProductResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RecipeResponse> getRecipes(MealType mealType, PrepType prepType, String tag) {
        String normalizedTag = tag == null ? null : tag.trim().toUpperCase(Locale.ROOT);
        return recipeRepository.findAllWithIngredients().stream()
                .filter(r -> mealType == null || r.getMealType() == mealType)
                .filter(r -> prepType == null || r.getPrepType() == prepType)
                .filter(r -> normalizedTag == null || normalizedTag.isEmpty() || r.getTags().contains(normalizedTag))
                .map(this::toRecipeResponse)
                .toList();
    }

    public MacroTotals computeRecipeMacros(Recipe recipe) {
        return computeRecipeMacros(recipe, Map.of());
    }

    public MacroTotals computeRecipeMacros(Recipe recipe, Map<Long, Integer> extraGramsByProductId) {
        BigDecimal prot = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carbs = BigDecimal.ZERO;
        BigDecimal fiber = BigDecimal.ZERO;
        BigDecimal hundred = BigDecimal.valueOf(100);

        for (RecipeIngredient ing : recipe.getIngredients()) {
            Product p = ing.getProduct();
            int extraG = extraGramsByProductId == null ? 0 : extraGramsByProductId.getOrDefault(p.getId(), 0);
            int totalAmountG = ing.getAmountG() + Math.max(0, extraG);
            BigDecimal factor = BigDecimal.valueOf(totalAmountG).divide(hundred, 6, RoundingMode.HALF_UP);
            BigDecimal prodFiber = NutritionCalculator.clampFiber(p.getCarbsPer100g(), p.getFiberPer100g());
            prot = prot.add(p.getProteinPer100g().multiply(factor));
            fat = fat.add(p.getFatPer100g().multiply(factor));
            carbs = carbs.add(p.getCarbsPer100g().multiply(factor));
            fiber = fiber.add(prodFiber.multiply(factor));
        }

        BigDecimal cal = NutritionCalculator.calculateCalories(prot, fat, carbs, fiber);

        return new MacroTotals(
                cal,
                prot.setScale(2, RoundingMode.HALF_UP),
                fat.setScale(2, RoundingMode.HALF_UP),
                carbs.setScale(2, RoundingMode.HALF_UP),
                fiber.setScale(2, RoundingMode.HALF_UP)
        );
    }

    private ProductResponse toProductResponse(Product p) {
        ShelfLifeCategory shelfLife = p.getShelfLifeCategory() != null
                ? p.getShelfLifeCategory()
                : (Boolean.TRUE.equals(p.getIsPerishable()) ? ShelfLifeCategory.SHORT : ShelfLifeCategory.LONG);
        BigDecimal fiberPer100g = NutritionCalculator.clampFiber(p.getCarbsPer100g(), p.getFiberPer100g())
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal caloriesPer100g = NutritionCalculator.calculateCalories(
                p.getProteinPer100g(), p.getFatPer100g(), p.getCarbsPer100g(), fiberPer100g
        );
        return new ProductResponse(
                p.getId(),
                p.getName(),
                p.getPackageSizeG(),
                p.getPriceUah(),
                caloriesPer100g,
                p.getProteinPer100g(),
                p.getFatPer100g(),
                p.getCarbsPer100g(),
                fiberPer100g,
                p.getPriceUpdatedAt(),
                p.getSource(),
                priceProvider.isPriceStale(p),
                shelfLife == ShelfLifeCategory.SHORT,
                shelfLife,
                p.getDisplayUnit() != null ? p.getDisplayUnit() : "г",
                p.getUnitWeightG() != null && p.getUnitWeightG() > 0 ? p.getUnitWeightG() : 1,
                p.getAllergenTags()
        );
    }

    private RecipeResponse toRecipeResponse(Recipe r) {
        MacroTotals macros = computeRecipeMacros(r);
        List<RecipeIngredientResponse> ingredients = r.getIngredients().stream()
                .map(ing -> new RecipeIngredientResponse(
                        ing.getProduct().getId(),
                        ing.getProduct().getName(),
                        ing.getAmountG()
                ))
                .toList();

        return new RecipeResponse(
                r.getId(),
                r.getName(),
                r.getMealType(),
                r.getPrepType(),
                r.getCookTimeMin(),
                r.getPortionWeightG(),
                r.getTags(),
                macros.calories(),
                macros.protein(),
                macros.fat(),
                macros.carbs(),
                macros.fiber(),
                ingredients
        );
    }

    public record MacroTotals(
            BigDecimal calories,
            BigDecimal protein,
            BigDecimal fat,
            BigDecimal carbs,
            BigDecimal fiber
    ) {}
}

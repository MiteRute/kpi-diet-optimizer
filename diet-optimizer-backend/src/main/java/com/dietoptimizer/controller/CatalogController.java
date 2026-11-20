package com.dietoptimizer.controller;

import com.dietoptimizer.dto.catalog.ProductResponse;
import com.dietoptimizer.dto.catalog.RecipeResponse;
import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.service.CatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@Tag(name = "Catalog")
public class CatalogController {

    private final CatalogService catalogService;

    @GetMapping("/products")
    @Operation(summary = "List supermarket products with optional search query")
    public List<ProductResponse> getProducts(@RequestParam(required = false) String q) {
        return catalogService.getProducts(q);
    }

    @GetMapping("/recipes")
    @Operation(summary = "List recipes with optional filtering by mealType, prepType, or tag")
    public List<RecipeResponse> getRecipes(
            @RequestParam(required = false) MealType mealType,
            @RequestParam(required = false) PrepType prepType,
            @RequestParam(required = false) String tag
    ) {
        return catalogService.getRecipes(mealType, prepType, tag);
    }
}

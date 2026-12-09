package com.dietoptimizer.controller;

import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.pantry.PantryUpdateRequest;
import com.dietoptimizer.security.UserPrincipal;
import com.dietoptimizer.service.MealPlanService;
import com.dietoptimizer.service.PantryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/pantry")
@RequiredArgsConstructor
@Tag(name = "Home Pantry")
public class PantryController {

    private final PantryService pantryService;
    /** Після зміни запасів кошики некуплених тижнів перераховуються за новими запасами. */
    private final MealPlanService mealPlanService;

    @GetMapping
    @Operation(summary = "Get current user's home pantry items")
    public List<PantryItemResponse> getPantry(@AuthenticationPrincipal UserPrincipal principal) {
        return pantryService.getPantry(principal.getId());
    }

    @PutMapping
    @Operation(summary = "Replace current user's home pantry inventory")
    public List<PantryItemResponse> updatePantry(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody PantryUpdateRequest request
    ) {
        List<PantryItemResponse> pantry = pantryService.updatePantry(principal.getId(), request);
        mealPlanService.syncCartsWithPantry(principal.getId());
        return pantry;
    }

    @DeleteMapping("/{productId}")
    @Operation(summary = "Delete one home pantry item (e.g. an expired one); returns the pantry")
    public List<PantryItemResponse> deleteItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long productId
    ) {
        List<PantryItemResponse> pantry = pantryService.deleteItem(principal.getId(), productId);
        mealPlanService.syncCartsWithPantry(principal.getId());
        return pantry;
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Clear all home pantry items for current user")
    public void clearPantry(@AuthenticationPrincipal UserPrincipal principal) {
        pantryService.clearPantry(principal.getId());
        mealPlanService.syncCartsWithPantry(principal.getId());
    }
}

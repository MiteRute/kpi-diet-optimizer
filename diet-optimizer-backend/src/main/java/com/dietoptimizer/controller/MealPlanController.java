package com.dietoptimizer.controller;

import com.dietoptimizer.dto.plan.*;
import com.dietoptimizer.security.UserPrincipal;
import com.dietoptimizer.service.MealPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/plans")
@RequiredArgsConstructor
@Tag(name = "Meal Plans & Shopping Cart")
public class MealPlanController {

    private final MealPlanService mealPlanService;

    @PostMapping("/generate")
    @Operation(summary = "Generate an optimized 7-day meal plan via CP-SAT; a week marked purchased is replaced only with replacePurchased=true (else 409 PLAN_PURCHASED)")
    public MealPlanResponse generatePlan(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) GeneratePlanRequest request
    ) {
        return mealPlanService.generatePlan(principal.getId(), request != null ? request.startDate() : null,
                request != null && Boolean.TRUE.equals(request.replacePurchased()));
    }

    @GetMapping
    @Operation(summary = "List current user's saved meal plans")
    public List<MealPlanSummaryResponse> listPlans(@AuthenticationPrincipal UserPrincipal principal) {
        return mealPlanService.listPlans(principal.getId());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a saved meal plan with items and shopping cart")
    public MealPlanResponse getPlan(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        return mealPlanService.getPlan(principal.getId(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a saved meal plan")
    public void deletePlan(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        mealPlanService.deletePlan(principal.getId(), id);
    }

    @PostMapping("/{id}/items/{itemId}/swap-preview")
    @Operation(summary = "Preview macros, cost, and leftover deltas of swapping a meal without saving")
    public SwapPreviewResponse previewSwap(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long itemId,
            @Valid @RequestBody SwapRecipeRequest request
    ) {
        return mealPlanService.previewSwap(principal.getId(), id, itemId, request.newRecipeId());
    }

    @PutMapping("/{id}/items/{itemId}")
    @Operation(summary = "Confirm swapping a meal and recalculate plan stats and shopping cart")
    public MealPlanResponse confirmSwap(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @PathVariable Long itemId,
            @Valid @RequestBody SwapRecipeRequest request
    ) {
        return mealPlanService.confirmSwap(principal.getId(), id, itemId, request.newRecipeId());
    }

    @PostMapping("/{id}/cart/refresh-prices")
    @Operation(summary = "Refresh cart prices; over budget returns a replan proposal instead of regenerating")
    public RefreshPricesResponse refreshCartPrices(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        return mealPlanService.refreshCartPrices(principal.getId(), id);
    }

    @PostMapping("/{id}/replan")
    @Operation(summary = "Regenerate the plan's week after the user accepted the replan proposal (409 if purchased)")
    public MealPlanResponse replanWeek(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        return mealPlanService.replanWeek(principal.getId(), id);
    }

    @PutMapping("/{id}/purchased")
    @Operation(summary = "Mark the plan's cart as purchased (refresh then updates displayed prices only) or unmark it")
    public MealPlanResponse setPurchased(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody PurchasedRequest request
    ) {
        return mealPlanService.setPurchased(principal.getId(), id, request.purchased());
    }

    @PostMapping("/{id}/carry-over-leftovers")
    @Operation(summary = "Carry over MEDIUM/LONG shelf-life cart leftovers (>0g) into the user's home pantry")
    public CarryOverLeftoversResponse carryOverLeftovers(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        return mealPlanService.carryOverLeftovers(principal.getId(), id);
    }
}

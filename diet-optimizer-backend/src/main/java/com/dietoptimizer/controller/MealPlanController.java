package com.dietoptimizer.controller;

import com.dietoptimizer.dto.plan.*;
import com.dietoptimizer.security.UserPrincipal;
import com.dietoptimizer.service.MealPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/plans")
@RequiredArgsConstructor
@Tag(name = "Meal Plans & Shopping Cart")
public class MealPlanController {

    private final MealPlanService mealPlanService;

    @PostMapping("/generate")
    @Operation(summary = "Generate an optimized 7-day meal plan via CP-SAT; a week marked purchased is refused with 409 PLAN_PURCHASED")
    public MealPlanResponse generatePlan(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) GeneratePlanRequest request
    ) {
        return mealPlanService.generatePlan(principal.getId(), request != null ? request.startDate() : null);
    }

    @GetMapping
    @Operation(summary = "List current user's saved meal plans")
    public List<MealPlanSummaryResponse> listPlans(@AuthenticationPrincipal UserPrincipal principal) {
        return mealPlanService.listPlans(principal.getId());
    }

    @GetMapping("/by-week")
    @Operation(summary = "Plan of the week containing startDate (purchased first, else newest); 204 if the week has no plan")
    public ResponseEntity<MealPlanResponse> getPlanForWeek(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate
    ) {
        return mealPlanService.getPlanForWeek(principal.getId(), startDate)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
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

    @PostMapping("/{id}/accept-cheapest")
    @Operation(summary = "Take the cheapest week found over budget (saved with «Бюджет замалий») as the week's plan")
    public MealPlanResponse acceptCheapest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        return mealPlanService.acceptCheapest(principal.getId(), id);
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
    @Operation(summary = "Mark the plan as purchased: pantry gets -pantryUsedG and +MEDIUM/LONG leftovers via the journal; unmarking reverts it")
    public MealPlanResponse setPurchased(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody PurchasedRequest request
    ) {
        return mealPlanService.setPurchased(principal.getId(), id, request.purchased());
    }
}

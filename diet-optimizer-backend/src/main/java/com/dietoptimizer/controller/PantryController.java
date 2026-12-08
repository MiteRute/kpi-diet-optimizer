package com.dietoptimizer.controller;

import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.pantry.PantryUpdateRequest;
import com.dietoptimizer.security.UserPrincipal;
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
        return pantryService.updatePantry(principal.getId(), request);
    }

    @DeleteMapping("/{productId}")
    @Operation(summary = "Delete one home pantry item (e.g. an expired one); returns the pantry")
    public List<PantryItemResponse> deleteItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long productId
    ) {
        return pantryService.deleteItem(principal.getId(), productId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Clear all home pantry items for current user")
    public void clearPantry(@AuthenticationPrincipal UserPrincipal principal) {
        pantryService.clearPantry(principal.getId());
    }
}

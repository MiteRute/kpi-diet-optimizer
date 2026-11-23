package com.dietoptimizer.dto.plan;

import com.dietoptimizer.dto.pantry.PantryItemResponse;

import java.util.List;

public record CarryOverLeftoversResponse(
        Long planId,
        boolean alreadyCarriedOver,
        int carriedItemsCount,
        int totalCarriedGrams,
        List<PantryItemResponse> pantry
) {}

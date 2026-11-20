package com.dietoptimizer.dto.pantry;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record PantryItemRequest(
        @NotNull Long productId,
        @NotNull @Min(0) Integer quantityG
) {}

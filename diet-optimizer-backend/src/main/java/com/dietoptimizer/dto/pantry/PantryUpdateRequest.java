package com.dietoptimizer.dto.pantry;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record PantryUpdateRequest(
        @NotNull List<@Valid PantryItemRequest> items
) {}

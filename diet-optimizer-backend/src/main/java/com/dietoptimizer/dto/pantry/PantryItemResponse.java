package com.dietoptimizer.dto.pantry;

public record PantryItemResponse(
        Long id,
        Long productId,
        String productName,
        Integer packageSizeG,
        Integer quantityG
) {}

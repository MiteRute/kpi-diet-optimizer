package com.dietoptimizer.dto.pantry;

import java.time.LocalDateTime;

/**
 * @param addedAt   коли запас додано (від цього рахується термін придатності)
 * @param expiresAt коли запас стає непридатним; null = без терміну (тривале зберігання)
 * @param expired   термін минув: запис не враховується в розрахунку плану
 */
public record PantryItemResponse(
        Long id,
        Long productId,
        String productName,
        Integer packageSizeG,
        Integer quantityG,
        LocalDateTime addedAt,
        LocalDateTime expiresAt,
        boolean expired
) {}

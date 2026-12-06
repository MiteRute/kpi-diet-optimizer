package com.dietoptimizer.price.silpo;

import java.math.BigDecimal;

/**
 * Normalized representation of a product item returned by Silpo MCP search tools.
 */
public record SilpoProductCandidate(
        Long externalId,
        String title,
        BigDecimal price,
        boolean weighted,
        String displayRatio,
        boolean available,
        double stock
) {}

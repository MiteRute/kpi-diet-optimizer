package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;

import java.util.List;

public interface PriceProvider {

    /**
     * Refreshes product prices from the configured source (e.g. Silpo MCP or local snapshot fallback).
     *
     * @param products products to refresh
     * @return result describing whether live refresh succeeded or fell back to local DB snapshot
     */
    PriceRefreshResult refreshPrices(List<Product> products);

    boolean isPriceStale(Product product);

    record PriceRefreshResult(
            List<Product> updatedProducts,
            boolean usedFallbackSnapshot,
            String note
    ) {}
}

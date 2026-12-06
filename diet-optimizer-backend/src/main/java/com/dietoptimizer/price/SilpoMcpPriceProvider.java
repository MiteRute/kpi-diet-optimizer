package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.silpo.*;
import com.dietoptimizer.price.silpo.SilpoPriceMatcher.PriceMatch;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Primary {@link PriceProvider} fetching live prices from the official Silpo MCP server
 * ({@code https://mcp.silpo.ua/mcp}) with safe fallback to {@link LocalSnapshotPriceProvider}.
 */
@Slf4j
@Primary
@Component
@RequiredArgsConstructor
public class SilpoMcpPriceProvider implements PriceProvider {

    static final String SOURCE_SILPO_MCP = "SILPO_MCP";

    private final SilpoProperties silpoProperties;
    private final SilpoMcpClient silpoMcpClient;
    private final SilpoPriceMatcher priceMatcher;
    private final LocalSnapshotPriceProvider localSnapshotPriceProvider;

    @Override
    public PriceRefreshResult refreshPrices(List<Product> products) {
        if (products == null || products.isEmpty()) {
            return new PriceRefreshResult(List.of(), false, "Немає продуктів для оновлення цін.");
        }

        if (!silpoProperties.isEnabled()) {
            log.info("Silpo MCP price refresh is disabled (app.silpo.enabled=false); using local DB snapshot fallback.");
            return localSnapshotPriceProvider.fallbackSnapshot(
                    products,
                    "Онлайн-оновлення цін Сільпо MCP вимкнено; використано локальний знімок бази даних."
            );
        }

        if (!silpoMcpClient.hasTokensFile()) {
            log.warn("Silpo MCP tokens file not found ({}); using local DB snapshot fallback.",
                    silpoProperties.getTokensFile());
            return localSnapshotPriceProvider.fallbackSnapshot(
                    products,
                    "Файл токенів Сільпо MCP відсутній; використано локальний знімок бази даних."
            );
        }

        try {
            StoreContext context = silpoMcpClient.getStoreContext();

            // Always search by silpoSearchQuery / product.name so promos across all brands are discovered
            Map<Product, String> queryByProduct = new LinkedHashMap<>();
            List<String> queries = new ArrayList<>();

            for (Product product : products) {
                String query = effectiveSearchQuery(product);
                queryByProduct.put(product, query);
                if (!query.isBlank()) {
                    queries.add(query);
                }
            }

            Map<String, List<SilpoProductCandidate>> searchResults =
                    silpoMcpClient.findProductsBatch(context, queries);

            LocalDateTime now = LocalDateTime.now();
            int updatedCount = 0;

            for (Product product : products) {
                String query = queryByProduct.get(product);
                List<SilpoProductCandidate> candidates = (query != null && !query.isBlank())
                        ? searchResults.getOrDefault(query, List.of())
                        : List.of();
                Optional<PriceMatch> matchOpt = priceMatcher.matchBestCandidate(product, candidates);
                if (matchOpt.isPresent()) {
                    PriceMatch match = matchOpt.get();
                    SilpoProductCandidate c = match.candidate();
                    product.setPriceUah(match.scaledPriceUah());
                    product.setPriceUpdatedAt(now);
                    product.setSource(SOURCE_SILPO_MCP);
                    if (c.externalId() != null) {
                        product.setSilpoExternalId(c.externalId());
                    }
                    log.info("Matched product [id={}, name='{}'] -> Silpo [id={}, title='{}', rawPrice={}, ratio='{}', weighted={}] => scaledPrice={} UAH",
                            product.getId(), product.getName(),
                            c.externalId(), c.title(), c.price(), c.displayRatio(), c.weighted(),
                            match.scaledPriceUah());
                    updatedCount++;
                }
            }

            if (updatedCount == 0) {
                log.warn("Silpo MCP returned 0 usable price updates for {} product(s); falling back to local snapshot.",
                        products.size());
                return localSnapshotPriceProvider.fallbackSnapshot(
                        products,
                        "Не вдалося знайти актуальні ціни в каталозі Сільпо; використано локальний знімок бази даних."
                );
            }

            String note = String.format("Оновлено %d з %d цін із каталогу Сільпо (MCP)", updatedCount, products.size());
            log.info("Silpo MCP price refresh succeeded: {}", note);
            return new PriceRefreshResult(products, false, note);
        } catch (Exception ex) {
            log.warn("Silpo MCP price refresh failed ({}); falling back to local DB snapshot.", ex.getMessage(), ex);
            return localSnapshotPriceProvider.fallbackSnapshot(
                    products,
                    "Не вдалося оновити ціни через Сільпо MCP; використано локальний знімок бази даних."
            );
        }
    }

    @Override
    public boolean isPriceStale(Product product) {
        return localSnapshotPriceProvider.isPriceStale(product);
    }

    private String effectiveSearchQuery(Product product) {
        if (product.getSilpoSearchQuery() != null && !product.getSilpoSearchQuery().isBlank()) {
            return product.getSilpoSearchQuery().trim();
        }
        return product.getName() != null ? product.getName().trim() : "";
    }
}

package com.dietoptimizer.price;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.ProductOffer;
import com.dietoptimizer.price.silpo.*;
import com.dietoptimizer.price.silpo.SilpoPriceMatcher.OfferMatch;
import com.dietoptimizer.repository.ProductOfferRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Синхронізує реальні пропозиції Сільпо для продуктів каталогу: пакетний пошук через MCP, добір до
 * {@code app.silpo.offers-per-product} пропозицій ({@link SilpoPriceMatcher#matchOffers}), upsert за
 * {@code (product_id, silpo_external_id)}. Пропозиції, яких немає в новій відповіді, позначаються
 * недоступними, а не видаляються (на них можуть посилатися старі кошики).
 * Якщо Сільпо вимкнено, немає файла токенів або сталася помилка — нічого не змінюється.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductOfferSyncService {

    static final String SOURCE_SILPO_MCP = "SILPO_MCP";

    private final SilpoProperties silpoProperties;
    private final SilpoMcpClient silpoMcpClient;
    private final SilpoPriceMatcher priceMatcher;
    private final ProductOfferRepository offerRepository;

    /** Результат синхронізації. */
    public record OfferSyncResult(int updatedProducts, boolean usedFallback, String note) {}

    /** Час останньої спроби синхронізації продукту (у т. ч. без знайдених товарів) — щоб не шукати їх щоразу. */
    private final Map<Long, Instant> lastAttemptByProduct = new ConcurrentHashMap<>();

    public boolean isEnabled() {
        return silpoProperties.isEnabled();
    }

    /**
     * Звідки ціни кошика, для рядка «Ціни: …»: «Сільпо, Одеса, вул. Євгена Танцюри, 51» для зафіксованого магазину,
     * «Сільпо» — магазин з кошика, null — Сільпо вимкнено (ціни каталогу).
     */
    public String priceSourceLabel() {
        if (!isEnabled()) {
            return null;
        }
        SilpoProperties.Store store = silpoProperties.getStore();
        if (store != null && store.isFixed() && store.getLabel() != null && !store.getLabel().isBlank()) {
            return "Сільпо, " + store.getLabel().trim();
        }
        return "Сільпо";
    }

    /** Ліміт часу синхронізації під час генерації плану, с. */
    public long planSyncBudgetSeconds() {
        return silpoProperties.getPlanSyncBudgetSeconds();
    }

    /**
     * Продукти, яким потрібна синхронізація перед генерацією плану: немає збережених пропозицій або найсвіжіша
     * старша за {@code app.silpo.offers-max-age-hours}, і в межах цього вікна ще не було спроби.
     */
    @Transactional(readOnly = true)
    public List<Product> productsDueForSync(List<Product> products) {
        if (!isEnabled() || products == null || products.isEmpty()) {
            return List.of();
        }
        Duration maxAge = Duration.ofHours(Math.max(1, silpoProperties.getOffersMaxAgeHours()));
        LocalDateTime freshAfter = LocalDateTime.now().minus(maxAge);
        Instant attemptAfter = Instant.now().minus(maxAge);
        Map<Long, LocalDateTime> newestByProduct = new HashMap<>();
        for (ProductOffer o : offerRepository.findByProductIdIn(products.stream().map(Product::getId).toList())) {
            newestByProduct.merge(o.getProduct().getId(), o.getPriceUpdatedAt(),
                    (a, b) -> a.isAfter(b) ? a : b);
        }
        return products.stream()
                .filter(Product::isSilpoMatchEnabled)
                .filter(p -> {
                    LocalDateTime newest = newestByProduct.get(p.getId());
                    if (newest != null && newest.isAfter(freshAfter)) {
                        return false;
                    }
                    Instant attempt = lastAttemptByProduct.get(p.getId());
                    return attempt == null || attempt.isBefore(attemptAfter);
                })
                .toList();
    }

    @Transactional
    public OfferSyncResult syncOffers(List<Product> products) {
        if (products == null || products.isEmpty()) {
            return new OfferSyncResult(0, false, "Немає продуктів для оновлення цін.");
        }
        if (!silpoProperties.isEnabled()) {
            log.info("Silpo MCP offer sync is disabled (app.silpo.enabled=false); using stored offers / catalog snapshot.");
            return new OfferSyncResult(0, true,
                    "Онлайн-оновлення цін Сільпо вимкнено; використано збережені ціни.");
        }
        if (!silpoMcpClient.hasTokensFile()) {
            log.warn("Silpo MCP tokens file not found ({}); using stored offers / catalog snapshot.",
                    silpoProperties.getTokensFile());
            return new OfferSyncResult(0, true,
                    "Файл токенів Сільпо MCP відсутній; використано збережені ціни.");
        }

        // Продукти з вимкненим пошуком не синхронізуються; їхні збережені пропозиції стають недоступними
        List<Product> disabled = products.stream().filter(p -> !p.isSilpoMatchEnabled()).toList();
        if (!disabled.isEmpty()) {
            List<ProductOffer> stale = offerRepository.findByProductIdIn(disabled.stream().map(Product::getId).toList())
                    .stream().filter(o -> Boolean.TRUE.equals(o.getIsAvailable())).toList();
            stale.forEach(o -> o.setIsAvailable(false));
            if (!stale.isEmpty()) {
                offerRepository.saveAll(stale);
            }
            products = products.stream().filter(Product::isSilpoMatchEnabled).toList();
            if (products.isEmpty()) {
                return new OfferSyncResult(0, true, "Пошук товарів Сільпо вимкнено для цих продуктів; використано ціни каталогу.");
            }
        }
        Instant attemptAt = Instant.now();
        products.forEach(p -> lastAttemptByProduct.put(p.getId(), attemptAt));
        try {
            StoreContext context = silpoMcpClient.getStoreContext();
            log.info("Silpo offer sync for {} product(s) in store {}, deliveryType={}",
                    products.size(), context.describe(), context.deliveryType());
            Map<Long, String> queryByProductId = new LinkedHashMap<>();
            for (Product product : products) {
                queryByProductId.put(product.getId(), effectiveSearchQuery(product));
            }
            List<String> queries = queryByProductId.values().stream().filter(q -> !q.isBlank()).toList();
            Map<String, List<SilpoProductCandidate>> searchResults = silpoMcpClient.findProductsBatch(context, queries);

            Map<Long, List<ProductOffer>> existingByProduct = offerRepository
                    .findByProductIdIn(queryByProductId.keySet()).stream()
                    .collect(Collectors.groupingBy(o -> o.getProduct().getId()));

            LocalDateTime now = LocalDateTime.now();
            int limit = Math.max(1, silpoProperties.getOffersPerProduct());
            int updatedCount = 0;
            List<ProductOffer> toSave = new ArrayList<>();

            for (Product product : products) {
                String query = queryByProductId.get(product.getId());
                List<SilpoProductCandidate> candidates = query.isBlank()
                        ? List.of()
                        : searchResults.getOrDefault(query, List.of());
                if (candidates.isEmpty()) {
                    // Порожня відповідь — не знаємо, чи товари зникли; залишаємо збережені пропозиції
                    continue;
                }
                List<OfferMatch> matches = priceMatcher.matchOffers(product, candidates, limit);
                List<ProductOffer> existing = existingByProduct.getOrDefault(product.getId(), List.of());
                Set<ProductOffer> seen = new HashSet<>();

                for (OfferMatch m : matches) {
                    ProductOffer offer = findExisting(existing, m).orElseGet(() -> ProductOffer.builder()
                            .product(product)
                            .silpoExternalId(m.candidate().externalId())
                            .build());
                    offer.setTitle(truncate(m.candidate().title(), 255));
                    offer.setPackageSizeG(m.packageSizeG());
                    offer.setPriceUah(m.priceUah());
                    offer.setOldPriceUah(m.oldPriceUah());
                    offer.setIsWeighted(m.weighted());
                    offer.setSlug(m.candidate().slug() == null ? null : truncate(m.candidate().slug(), 255));
                    offer.setStock(m.candidate().reportedStock());
                    offer.setIsAvailable(true);
                    offer.setSource(SOURCE_SILPO_MCP);
                    offer.setPriceUpdatedAt(now);
                    seen.add(offer);
                    toSave.add(offer);
                }
                for (ProductOffer old : existing) {
                    if (!seen.contains(old) && Boolean.TRUE.equals(old.getIsAvailable())) {
                        old.setIsAvailable(false);
                        toSave.add(old);
                    }
                }
                if (!matches.isEmpty()) {
                    updatedCount++;
                }
                log.info("Silpo offers for product [id={}, name='{}', query='{}']: {}",
                        product.getId(), product.getName(), query,
                        matches.isEmpty() ? "none" : matches.stream()
                                .map(m -> String.format("'%s' %d г = %s ₴ (%s ₴/кг%s)", m.candidate().title(),
                                        m.packageSizeG(), m.priceUah(), m.pricePerKgUah(),
                                        m.oldPriceUah() != null ? ", було " + m.oldPriceUah() + " ₴" : ""))
                                .collect(Collectors.joining("; ")));
            }
            offerRepository.saveAll(toSave);

            if (updatedCount == 0) {
                log.warn("Silpo MCP returned 0 usable offers for {} product(s); using stored offers / catalog snapshot.",
                        products.size());
                return new OfferSyncResult(0, true,
                        "Не вдалося знайти актуальні товари в каталозі Сільпо; використано збережені ціни.");
            }
            String note = String.format("Оновлено товари Сільпо для %d з %d продуктів", updatedCount, products.size());
            log.info("Silpo MCP offer sync succeeded in store {}: {}", context.describe(), note);
            return new OfferSyncResult(updatedCount, false, note);
        } catch (Exception ex) {
            log.warn("Silpo MCP offer sync failed ({}); using stored offers / catalog snapshot.", ex.getMessage(), ex);
            return new OfferSyncResult(0, true,
                    "Не вдалося оновити ціни через Сільпо MCP; використано збережені ціни.");
        }
    }

    private Optional<ProductOffer> findExisting(List<ProductOffer> existing, OfferMatch m) {
        Long externalId = m.candidate().externalId();
        return existing.stream()
                .filter(o -> externalId != null
                        ? externalId.equals(o.getSilpoExternalId())
                        : o.getSilpoExternalId() == null && Objects.equals(o.getTitle(), m.candidate().title()))
                .findFirst();
    }

    private static String effectiveSearchQuery(Product product) {
        if (product.getSilpoSearchQuery() != null && !product.getSilpoSearchQuery().isBlank()) {
            return product.getSilpoSearchQuery().trim();
        }
        return product.getName() != null ? product.getName().trim() : "";
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}

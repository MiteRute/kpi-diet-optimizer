package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure helper for matching Silpo MCP product candidates to internal {@link Product} entries,
 * filtering out processed/unrelated modifiers, prioritizing fresh weighted produce,
 * scaling prices to {@code product.packageSizeG}, enforcing a sanity-guard,
 * and picking the lowest scaled price (to catch promos across brands).
 */
@Slf4j
@Component
public class SilpoPriceMatcher {

    static final BigDecimal MAX_PRICE_RATIO = BigDecimal.valueOf(4);
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    private static final List<String> STOP_WORD_ROOTS = List.of(
            "сушен",
            "квашен",
            "маринован",
            "паніров",
            "копчен",
            "в'ялен",
            "солодк",
            "глазурован",
            "згущен",
            "безлактоз",
            "рослинн",
            "соус",
            "чіпс",
            "пюре",
            "консерв",
            "салат"
    );

    private static final String FILLET_ROOT = "філе";

    private static final List<String> NON_FILLET_CUT_ROOTS = List.of(
            "гомілк",
            "крил",
            "стегн",
            "шия",
            "шийк",
            "фарш",
            "печінк",
            "серц",
            "шлун",
            "супов",
            "кістк",
            "спинк",
            "четверт",
            "гуляш",
            "стейк",
            "котлет",
            "ковбас",
            "сосис",
            "рулет",
            "паштет"
    );

    private static final Pattern DISPLAY_RATIO_PATTERN = Pattern.compile(
            "(?iu)(\\d+(?:[.,]\\d+)?)\\s*(кг|kg|гр|г|g|мл|ml|л|l|шт|pcs)(?![a-zа-яіїєґ])"
    );

    private static final Pattern TOKEN_SPLIT_PATTERN = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    public record PriceMatch(
            SilpoProductCandidate candidate,
            BigDecimal scaledPriceUah
    ) {}

    private record ScoredCandidate(
            SilpoProductCandidate candidate,
            BigDecimal scaledPrice,
            double relevance,
            int positionIndex
    ) {}

    public Optional<PriceMatch> matchBestCandidate(Product product, List<SilpoProductCandidate> candidates) {
        if (product == null || candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }

        String referenceText = buildReferenceText(product);
        String referenceQuery = (product.getSilpoSearchQuery() != null && !product.getSilpoSearchQuery().isBlank())
                ? product.getSilpoSearchQuery()
                : product.getName();
        Set<String> queryTokens = tokenize(referenceQuery);

        List<ScoredCandidate> validCandidates = new ArrayList<>();
        int sanityRejectedCount = 0;

        for (int i = 0; i < candidates.size(); i++) {
            SilpoProductCandidate candidate = candidates.get(i);
            if (!isUsableCandidate(candidate)) {
                continue;
            }
            if (hasDisallowedStopWord(referenceText, candidate.title())) {
                continue;
            }
            if (!matchesFilletCutRule(referenceText, candidate.title())) {
                continue;
            }

            BigDecimal scaledPrice = calculateScaledPrice(product, candidate);
            if (scaledPrice == null || scaledPrice.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            if (!isWithinSanityBounds(product.getPriceUah(), scaledPrice)) {
                sanityRejectedCount++;
                log.warn(
                        "Skipping Silpo candidate for product [id={}, name='{}'] due to sanity-guard (> {}x deviation): " +
                                "oldPrice={} UAH, scaledPrice={} UAH (candidate: id={}, title='{}', rawPrice={}, weighted={}, displayRatio='{}')",
                        product.getId(), product.getName(), MAX_PRICE_RATIO,
                        product.getPriceUah(), scaledPrice,
                        candidate.externalId(), candidate.title(), candidate.price(),
                        candidate.weighted(), candidate.displayRatio()
                );
                continue;
            }

            double relevance = computeTitleRelevance(queryTokens, tokenize(candidate.title()));
            validCandidates.add(new ScoredCandidate(candidate, scaledPrice, relevance, i));
        }

        if (validCandidates.isEmpty()) {
            if (sanityRejectedCount > 0) {
                log.warn("No Silpo candidates passed sanity-guard for product [id={}, name='{}']",
                        product.getId(), product.getName());
            }
            return Optional.empty();
        }

        // Keep candidates that are relevant to the product query so unrelated cheap items cannot win
        double maxRelevance = validCandidates.stream()
                .mapToDouble(ScoredCandidate::relevance)
                .max()
                .orElse(0.0);

        List<ScoredCandidate> pool = validCandidates;
        if (maxRelevance > 0.0) {
            double minRelevance = Math.max(0.25, maxRelevance * 0.5);
            List<ScoredCandidate> relevant = validCandidates.stream()
                    .filter(sc -> sc.relevance() >= minRelevance)
                    .toList();
            if (!relevant.isEmpty()) {
                pool = relevant;
            }
        }

        // Prioritize fresh weighted produce (weighted == true) when applicable and available
        if (shouldPreferFreshWeighted(product)) {
            List<ScoredCandidate> weightedPool = pool.stream()
                    .filter(sc -> sc.candidate().weighted())
                    .toList();
            if (!weightedPool.isEmpty()) {
                pool = weightedPool;
            }
        }

        // Pick the cheapest scaled price (catches promos across brands), breaking ties by relevance then rank
        ScoredCandidate winner = pool.stream()
                .min(Comparator
                        .comparing(ScoredCandidate::scaledPrice)
                        .thenComparing(Comparator.comparingDouble(ScoredCandidate::relevance).reversed())
                        .thenComparingInt(ScoredCandidate::positionIndex))
                .orElse(null);

        if (winner == null) {
            return Optional.empty();
        }

        return Optional.of(new PriceMatch(winner.candidate(), winner.scaledPrice()));
    }

    public boolean isUsableCandidate(SilpoProductCandidate candidate) {
        return candidate != null
                && candidate.available()
                && candidate.stock() > 0.0
                && candidate.price() != null
                && candidate.price().compareTo(BigDecimal.ZERO) > 0;
    }

    public boolean hasDisallowedStopWord(String productReferenceText, String candidateTitle) {
        if (candidateTitle == null || candidateTitle.isBlank()) {
            return false;
        }
        String normalizedCandidate = normalizeText(candidateTitle);
        String normalizedProduct = normalizeText(productReferenceText);

        for (String root : STOP_WORD_ROOTS) {
            if (normalizedCandidate.contains(root) && !normalizedProduct.contains(root)) {
                return true;
            }
        }
        return false;
    }

    public boolean matchesFilletCutRule(String productReferenceText, String candidateTitle) {
        String normalizedProduct = normalizeText(productReferenceText);
        if (!normalizedProduct.contains(FILLET_ROOT)) {
            return true;
        }
        String normalizedCandidate = normalizeText(candidateTitle);
        if (!normalizedCandidate.contains(FILLET_ROOT)) {
            return false;
        }
        for (String cutRoot : NON_FILLET_CUT_ROOTS) {
            if (normalizedCandidate.contains(cutRoot) && !normalizedProduct.contains(cutRoot)) {
                return false;
            }
        }
        return true;
    }

    public boolean shouldPreferFreshWeighted(Product product) {
        return product != null && product.isWeighted();
    }

    public BigDecimal calculateScaledPrice(Product product, SilpoProductCandidate candidate) {
        if (product == null || candidate == null || candidate.price() == null) {
            return null;
        }
        Integer targetGrams = product.getPackageSizeG();
        if (targetGrams == null || targetGrams <= 0) {
            return candidate.price().setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal rawPrice = candidate.price();
        BigDecimal targetBd = BigDecimal.valueOf(targetGrams);

        if (candidate.weighted()) {
            return rawPrice.multiply(targetBd)
                    .divide(THOUSAND, 2, RoundingMode.HALF_UP);
        }

        OptionalDouble parsedGrams = parseDisplayRatioGrams(candidate.displayRatio(), product.getUnitWeightG());
        if (parsedGrams.isPresent() && parsedGrams.getAsDouble() > 0.0) {
            BigDecimal pkgGramsBd = BigDecimal.valueOf(parsedGrams.getAsDouble());
            return rawPrice.multiply(targetBd)
                    .divide(pkgGramsBd, 2, RoundingMode.HALF_UP);
        }

        return rawPrice.setScale(2, RoundingMode.HALF_UP);
    }

    public OptionalDouble parseDisplayRatioGrams(String displayRatio, Integer unitWeightG) {
        if (displayRatio == null || displayRatio.isBlank()) {
            return OptionalDouble.empty();
        }

        Matcher matcher = DISPLAY_RATIO_PATTERN.matcher(displayRatio);
        if (!matcher.find()) {
            return OptionalDouble.empty();
        }

        double amount;
        try {
            amount = Double.parseDouble(matcher.group(1).replace(',', '.'));
        } catch (NumberFormatException ex) {
            return OptionalDouble.empty();
        }
        if (amount <= 0.0) {
            return OptionalDouble.empty();
        }

        String unit = matcher.group(2).toLowerCase(Locale.ROOT);
        return switch (unit) {
            case "кг", "kg", "л", "l" -> OptionalDouble.of(amount * 1000.0);
            case "г", "гр", "g", "мл", "ml" -> OptionalDouble.of(amount);
            case "шт", "pcs" -> {
                if (unitWeightG != null && unitWeightG > 1) {
                    yield OptionalDouble.of(amount * unitWeightG);
                }
                yield OptionalDouble.empty();
            }
            default -> OptionalDouble.empty();
        };
    }

    public boolean isWithinSanityBounds(BigDecimal oldPrice, BigDecimal newPrice) {
        if (newPrice == null || newPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        if (oldPrice == null || oldPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return true;
        }
        boolean notTooHigh = newPrice.compareTo(oldPrice.multiply(MAX_PRICE_RATIO)) <= 0;
        boolean notTooLow = newPrice.multiply(MAX_PRICE_RATIO).compareTo(oldPrice) >= 0;
        return notTooHigh && notTooLow;
    }

    private double computeTitleRelevance(Set<String> queryTokens, Set<String> titleTokens) {
        if (queryTokens.isEmpty() || titleTokens.isEmpty()) {
            return 0.0;
        }
        double matched = 0.0;
        for (String qToken : queryTokens) {
            if (titleTokens.contains(qToken)) {
                matched += 1.0;
            } else if (qToken.length() >= 4 && hasStemMatch(qToken, titleTokens)) {
                matched += 0.75;
            }
        }
        return matched / queryTokens.size();
    }

    private boolean hasStemMatch(String qToken, Set<String> titleTokens) {
        int prefixLen = Math.min(4, qToken.length());
        String prefix = qToken.substring(0, prefixLen);
        for (String tToken : titleTokens) {
            if (tToken.length() >= prefixLen && tToken.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private String buildReferenceText(Product product) {
        String name = product.getName() != null ? product.getName() : "";
        String query = product.getSilpoSearchQuery() != null ? product.getSilpoSearchQuery() : "";
        return (name + " " + query).trim();
    }

    private String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replace('`', '\'')
                .replace('ʼ', '\'');
    }

    private Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String part : TOKEN_SPLIT_PATTERN.split(normalizeText(text))) {
            if (part.length() >= 2) {
                tokens.add(part);
            }
        }
        return tokens;
    }
}

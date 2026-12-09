package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Перегляд збігів «продукт каталогу → пропозиції Сільпо» без мережі: збережена відповідь
 * {@code silpo_find_products_batch} (limit 10, магазин Одеса, вул. Євгена Танцюри, 51) проганяється через
 * поточний {@link SilpoPriceMatcher}. Однаковий вхід дає порівняння «до / після» зміни правил.
 * <pre>
 *   gradlew.bat experimentTest --tests '*MatchesReviewIT' -Dexperiment.label=before
 * </pre>
 * Продукти: з БД ({@code EXPERIMENT_DB_URL}). Результат: {@code experiments/matches_review_<label>.md}
 * і {@code .tsv} (рядок на пропозицію, для порівняння).
 */
@Tag("experiment")
class MatchesReviewIT {

    private static final String FIXTURE = "/experiment/silpo_search_2026-12-09.json";

    @Test
    void writeReview() throws Exception {
        String label = System.getProperty("experiment.label", "run");
        int limit = Integer.getInteger("experiment.offersPerProduct", 5);
        JsonNode queries;
        try (InputStream in = getClass().getResourceAsStream(FIXTURE)) {
            queries = new ObjectMapper().readTree(in).get("queries");
        }
        List<Product> products = loadProducts();
        SilpoPriceMatcher matcher = new SilpoPriceMatcher();

        StringBuilder md = new StringBuilder();
        StringBuilder tsv = new StringBuilder("product_id\tproduct\texternal_id\ttitle\tsize_g\tprice_uah\told_price_uah\tper_kg\tstock\n");
        md.append("# Перевірка збігів «продукт каталогу → товари Сільпо»: ").append(label).append("\n\n")
                .append("Вхід: збережена відповідь Сільпо `src/test/resources").append(FIXTURE)
                .append("` (2026-12-09, магазин Одеса, вул. Євгена Танцюри, 51, limit 10 на запит); ")
                .append("ліміт пропозицій на продукт з конфігурації: ").append(limit)
                .append(". Від найдешевшої за кг. «Залишок»: `stock` магазину.\n");
        int n = 0;
        for (Product p : products) {
            n++;
            String query = p.getSilpoSearchQuery() != null && !p.getSilpoSearchQuery().isBlank()
                    ? p.getSilpoSearchQuery().trim() : p.getName().trim();
            md.append("\n\n## ").append(n).append(". ").append(p.getName()).append("\n\n");
            BigDecimal catalogPerKg = matcher.catalogPricePerKg(p);
            md.append("Каталог: ").append(fmt(p.getPriceUah())).append(" ₴ за ").append(p.getPackageSizeG())
                    .append(" г, ").append(fmt(catalogPerKg)).append(" ₴/кг. Запит: «").append(query).append("»\n\n");
            if (!p.getSilpoMatchEnabled()) {
                md.append("_Зіставлення з Сільпо вимкнено: купується упаковкою каталогу._\n");
                continue;
            }
            List<SilpoProductCandidate> candidates = parse(queries.get(query));
            List<SilpoPriceMatcher.OfferMatch> matches = matcher.matchOffers(p, candidates, limit);
            if (matches.isEmpty()) {
                md.append("**Немає доступних товарів: купується упаковкою каталогу.**\n");
                continue;
            }
            md.append("| Товар | Розмір | Ціна, ₴ | ₴/кг | ×кат. | Залишок | Було, ₴ |\n|---|---|---|---|---|---|---|\n");
            for (SilpoPriceMatcher.OfferMatch m : matches) {
                BigDecimal ratio = catalogPerKg == null || catalogPerKg.signum() == 0 ? null
                        : m.pricePerKgUah().divide(catalogPerKg, 2, RoundingMode.HALF_UP);
                String size = m.packageSizeG() + " г" + (m.weighted() ? " (крок вагового)" : "");
                String stock = m.candidate().stockReported()
                        ? String.format(Locale.ROOT, m.weighted() ? "%s кг" : "%s", trim(m.candidate().stock())) : "";
                md.append("| ").append(noLongDash(m.candidate().title())).append(" | ").append(size).append(" | ")
                        .append(fmt(m.priceUah())).append(" | ").append(fmt(m.pricePerKgUah())).append(" | ")
                        .append(ratio == null ? "" : fmt(ratio)).append(" | ").append(stock).append(" | ")
                        .append(m.oldPriceUah() == null ? "" : fmt(m.oldPriceUah())).append(" |\n");
                tsv.append(p.getId()).append('\t').append(p.getName()).append('\t').append(m.candidate().externalId())
                        .append('\t').append(m.candidate().title()).append('\t').append(m.packageSizeG()).append('\t')
                        .append(m.priceUah()).append('\t').append(m.oldPriceUah() == null ? "" : m.oldPriceUah())
                        .append('\t').append(m.pricePerKgUah()).append('\t').append(trim(m.candidate().stock())).append('\n');
            }
        }
        Path dir = Path.of("experiments");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("matches_review_" + label + ".md"), md.toString(), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("matches_review_" + label + ".tsv"), tsv.toString(), StandardCharsets.UTF_8);
    }

    /** Назви Сільпо інколи містять довге тире (U+2013, U+2014): у документах проєкту лише дефіс. */
    private static String noLongDash(String title) {
        return title.replace((char) 0x2014, '-').replace((char) 0x2013, '-');
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private static String fmt(BigDecimal v) {
        return v == null ? "" : v.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** Ті самі поля, що читає {@code SilpoMcpClient.parseProductCandidates}. */
    private static List<SilpoProductCandidate> parse(JsonNode products) {
        List<SilpoProductCandidate> list = new ArrayList<>();
        if (products == null) {
            return list;
        }
        for (JsonNode p : products) {
            boolean available = !p.hasNonNull("available") || p.get("available").asBoolean();
            boolean stockReported = p.hasNonNull("stock");
            list.add(new SilpoProductCandidate(
                    p.hasNonNull("externalProductId") ? p.get("externalProductId").asLong() : null,
                    p.path("name").asText(""),
                    p.hasNonNull("price") ? new BigDecimal(p.get("price").asText()) : null,
                    p.path("weighted").asBoolean(false),
                    p.hasNonNull("displayRatio") ? p.get("displayRatio").asText() : null,
                    available,
                    stockReported ? p.get("stock").asDouble() : (available ? 1.0 : 0.0),
                    p.hasNonNull("oldPrice") ? new BigDecimal(p.get("oldPrice").asText()) : null,
                    p.hasNonNull("slug") ? p.get("slug").asText() : null,
                    stockReported));
        }
        return list;
    }

    private static List<Product> loadProducts() throws Exception {
        List<Product> products = new ArrayList<>();
        try (Connection conn = DriverManager.getConnection(
                env("EXPERIMENT_DB_URL", "jdbc:postgresql://localhost:5433/diet_optimizer"),
                env("EXPERIMENT_DB_USER", "diet_user"),
                env("EXPERIMENT_DB_PASSWORD", "diet_pass"));
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM products ORDER BY id")) {
            while (rs.next()) {
                int piece = rs.getInt("piece_weight_g");
                boolean pieceNull = rs.wasNull();
                products.add(Product.builder()
                        .id(rs.getLong("id"))
                        .name(rs.getString("name"))
                        .packageSizeG(rs.getInt("package_size_g"))
                        .priceUah(rs.getBigDecimal("price_uah"))
                        .isWeighted(rs.getBoolean("is_weighted"))
                        .unitWeightG(rs.getInt("unit_weight_g"))
                        .pieceWeightG(pieceNull || piece == 0 ? null : piece)
                        .displayUnit(rs.getString("display_unit"))
                        .silpoSearchQuery(rs.getString("silpo_search_query"))
                        .silpoMatchEnabled(rs.getBoolean("silpo_match_enabled"))
                        .build());
            }
        }
        return products;
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? def : v;
    }
}

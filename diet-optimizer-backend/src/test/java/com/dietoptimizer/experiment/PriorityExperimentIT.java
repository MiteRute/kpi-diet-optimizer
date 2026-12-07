package com.dietoptimizer.experiment;

import com.dietoptimizer.model.enums.MealType;
import com.dietoptimizer.model.enums.PrepType;
import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput;
import com.dietoptimizer.optimization.DietOptimizationInput.IngredientData;
import com.dietoptimizer.optimization.DietOptimizationInput.OfferData;
import com.dietoptimizer.optimization.DietOptimizationInput.ProductData;
import com.dietoptimizer.optimization.DietOptimizationInput.RecipeData;
import com.dietoptimizer.optimization.DietOptimizationResult;
import com.dietoptimizer.optimization.DietOptimizationResult.CartLine;
import com.dietoptimizer.optimization.DietOptimizationResult.SelectedMeal;
import com.dietoptimizer.optimization.DietOptimizationSolver;
import com.dietoptimizer.optimization.NutritionCalculator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Експеримент «A–H»: 9 профілів, що відрізняються лише пріоритетами (Вартість / КБЖВ / Час / Різноманітність),
 * на реальному каталозі з БД. Запуск (потрібна БД з даними застосунку):
 * <pre>
 *   gradlew.bat experimentTest -Dexperiment.label=before
 *   (EXPERIMENT_DB_URL / EXPERIMENT_DB_USER / EXPERIMENT_DB_PASSWORD, за замовчуванням як у application.yml)
 * </pre>
 * Результат: {@code experiments/priority_<label>.md} і {@code .csv}. До звичайного {@code test} не входить.
 */
@Tag("experiment")
class PriorityExperimentIT {

    /** Спільні налаштування профілю: 2100 ккал, бюджет 2500 ₴, 3 прийоми, 45 хв/день, усі типи, без виключень. */
    private static final int TARGET_KCAL = 2100;
    /** Бюджет, ₴ (можна змінити: -Dexperiment.budget=3500). */
    private static final BigDecimal BUDGET = new BigDecimal(System.getProperty("experiment.budget", "2500.00"));
    private static final int MEALS_PER_DAY = 3;
    private static final int COOK_LIMIT = 45;
    private static final int MIN_P = 90, MAX_P = 120, MIN_F = 60, MAX_F = 75, MIN_C = 230, MAX_C = 315;
    private static final long STALE_DAYS = 7;

    private record Profile(String code, int cost, int macros, int time, int variety) {}

    /**
     * Налаштування профілю, крім пріоритетів. За замовчуванням — спільні для A–H; з -Dexperiment.userId=N —
     * реальний профіль харчування, запаси й виключення користувача з БД (як у MealPlanService.buildSolverInput).
     */
    private record Settings(int kcal, int minP, int maxP, int minF, int maxF, int minC, int maxC, BigDecimal budget,
                            int cookLimit, int mealsPerDay, Set<PrepType> prepTypes, Set<Long> excluded,
                            Map<Long, Integer> pantry, String source) {}

    private static final Settings DEFAULT_SETTINGS = new Settings(TARGET_KCAL, MIN_P, MAX_P, MIN_F, MAX_F, MIN_C, MAX_C,
            BUDGET, COOK_LIMIT, MEALS_PER_DAY, EnumSet.allOf(PrepType.class), Set.of(), Map.of(),
            "спільний профіль A–H");

    private static final List<Profile> PROFILES = List.of(
            new Profile("0", 3, 3, 3, 3),
            new Profile("A", 5, 1, 1, 1),
            new Profile("B", 1, 5, 5, 5),
            new Profile("C", 1, 1, 1, 5),
            new Profile("D", 5, 5, 5, 1),
            new Profile("E", 1, 1, 5, 1),
            new Profile("F", 5, 5, 1, 5),
            new Profile("G", 1, 5, 1, 1),
            new Profile("H", 5, 1, 5, 5)
    );

    private String reportSettings = "";

    @Test
    void runPriorityExperiment() throws Exception {
        String label = System.getProperty("experiment.label", "run");
        CatalogData data;
        Settings settings = DEFAULT_SETTINGS;
        Profile userProfile = null;
        String userId = System.getProperty("experiment.userId", "");
        try (Connection conn = DriverManager.getConnection(
                env("EXPERIMENT_DB_URL", "jdbc:postgresql://localhost:5432/diet_optimizer"),
                env("EXPERIMENT_DB_USER", "diet_user"),
                env("EXPERIMENT_DB_PASSWORD", "diet_pass"))) {
            data = loadCatalog(conn);
            if (!userId.isBlank()) {
                settings = loadUserSettings(conn, Long.parseLong(userId));
                if (System.getProperty("experiment.budget") != null) {
                    Settings u = settings;
                    settings = new Settings(u.kcal(), u.minP(), u.maxP(), u.minF(), u.maxF(), u.minC(), u.maxC(), BUDGET,
                            u.cookLimit(), u.mealsPerDay(), u.prepTypes(), u.excluded(), u.pantry(),
                            u.source() + ", бюджет " + BUDGET.toPlainString());
                }
                userProfile = loadUserPriorities(conn, Long.parseLong(userId));
            }
        }
        System.out.println("[experiment] settings: " + settings);
        if (Boolean.getBoolean("experiment.minCost")) {
            // Мінімальна вартість тижня без бюджету: без ліміту повторів (нижня межа), з лімітом 3 і 2
            double sec = Double.parseDouble(System.getProperty("experiment.minCostSec", "60"));
            Profile mp = userProfile != null ? userProfile : PROFILES.get(0);
            DietOptimizationInput in = buildInput(mp, data, settings);
            DietOptimizationSolver minSolver = new DietOptimizationSolver(8, null, 15);
            for (Integer limit : Arrays.asList(null, 2)) {
                DietOptimizationSolver.MinCost mc = minSolver.minCartCost(in, limit, sec);
                System.out.println("[experiment] min cart cost, repeat limit " + (limit == null ? "none" : limit)
                        + ": " + mc.status() + " " + mc.costUah() + " UAH (lower bound " + mc.lowerBoundUah() + ") in " + String.format(Locale.ROOT, "%.1f", mc.timeSec()) + " s");
            }
            return;
        }

        // Додаткові параметри: -Dexperiment.profiles=B,H  -Dexperiment.primarySec=60  -Dexperiment.runs=3
        Set<String> onlyProfiles = Arrays.stream(System.getProperty("experiment.profiles", "").split(","))
                .map(String::trim).filter(x -> !x.isEmpty()).collect(java.util.stream.Collectors.toSet());
        double primarySec = Double.parseDouble(System.getProperty("experiment.primarySec", "15"));
        int runs = Integer.parseInt(System.getProperty("experiment.runs", "1"));
        int workers = Integer.parseInt(System.getProperty("experiment.workers", "4"));
        DietOptimizationSolver solver = new DietOptimizationSolver(workers, null, primarySec);
        List<String[]> rows = new ArrayList<>();
        List<Profile> profiles = new ArrayList<>(PROFILES);
        if (userProfile != null) {
            profiles.add(0, userProfile);
        }
        for (Profile p : profiles) {
            if (!onlyProfiles.isEmpty() && !onlyProfiles.contains(p.code())) {
                continue;
            }
            for (int run = 0; run < runs; run++) {
                DietOptimizationInput input = buildInput(p, data, settings);
                long t0 = System.nanoTime();
                DietOptimizationResult r = solver.solve(input);
                double wallSec = (System.nanoTime() - t0) / 1e9;
                rows.add(metrics(p, r, wallSec, data));
                System.out.println("[experiment] " + String.join(" | ", rows.get(rows.size() - 1)));
            }
        }
        reportSettings = settings.toString();
        writeReport(label, data, rows);
    }

    // ---------------------------------------------------------------- data

    record CatalogData(List<ProductData> products, List<RecipeData> recipes, Map<Long, String> productNames,
                       List<OfferData> offers, String source) {}

    private CatalogData loadCatalog(Connection conn) throws SQLException {
        List<ProductData> products = new ArrayList<>();
        Map<Long, String> names = new HashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM products ORDER BY id")) {
            while (rs.next()) {
                ShelfLifeCategory shelf = ShelfLifeCategory.valueOf(rs.getString("shelf_life_category"));
                BigDecimal carbs = rs.getBigDecimal("carbs_per_100g");
                BigDecimal fiber = NutritionCalculator.clampFiber(carbs, rs.getBigDecimal("fiber_per_100g"));
                BigDecimal prot = rs.getBigDecimal("protein_per_100g");
                BigDecimal fat = rs.getBigDecimal("fat_per_100g");
                Timestamp updated = rs.getTimestamp("price_updated_at");
                boolean stale = updated == null
                        || Duration.between(updated.toLocalDateTime(), LocalDateTime.now()).toDays() > STALE_DAYS;
                int unitWeight = rs.getInt("unit_weight_g");
                long id = rs.getLong("id");
                names.put(id, rs.getString("name"));
                products.add(new ProductData(
                        id, rs.getString("name"), rs.getInt("package_size_g"), rs.getBigDecimal("price_uah"),
                        NutritionCalculator.calculateCalories(prot, fat, carbs, fiber), prot, fat, carbs, fiber,
                        stale, shelf == ShelfLifeCategory.SHORT, shelf, rs.getString("display_unit"),
                        unitWeight > 0 ? unitWeight : 1, rs.getBoolean("is_weighted")));
            }
        }
        Map<Long, List<IngredientData>> ingredients = new HashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT recipe_id, product_id, amount_g FROM recipe_ingredients ORDER BY id")) {
            while (rs.next()) {
                ingredients.computeIfAbsent(rs.getLong("recipe_id"), k -> new ArrayList<>())
                        .add(new IngredientData(rs.getLong("product_id"), rs.getInt("amount_g")));
            }
        }
        List<RecipeData> recipes = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM recipes ORDER BY id")) {
            while (rs.next()) {
                long id = rs.getLong("id");
                recipes.add(new RecipeData(id, rs.getString("name"), MealType.valueOf(rs.getString("meal_type")),
                        PrepType.valueOf(rs.getString("prep_type")), rs.getInt("cook_time_min"),
                        rs.getInt("portion_weight_g"), ingredients.getOrDefault(id, List.of())));
            }
        }
        // Реальні пропозиції (після V15); на старій схемі таблиці немає — тоді лише резерв каталогу
        List<OfferData> offers = new ArrayList<>();
        int limit = Integer.getInteger("experiment.offersPerProduct", Integer.MAX_VALUE);
        Map<Long, Integer> perProduct = new HashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM product_offers WHERE is_available "
                     + "ORDER BY product_id, price_uah / package_size_g, id")) {
            while (rs.next()) {
                long productId = rs.getLong("product_id");
                if (perProduct.merge(productId, 1, Integer::sum) > limit) {
                    continue;
                }
                Timestamp updated = rs.getTimestamp("price_updated_at");
                boolean stale = Duration.between(updated.toLocalDateTime(), LocalDateTime.now()).toDays() > STALE_DAYS;
                offers.add(new OfferData(rs.getLong("id"), productId, rs.getString("title"),
                        rs.getInt("package_size_g"), rs.getBigDecimal("price_uah"), rs.getBigDecimal("old_price_uah"),
                        rs.getBoolean("is_weighted"), stale, false, stockPackages(rs)));
            }
        } catch (SQLException noOffersTable) {
            // схема до V15
        }
        String source = String.format("%d продуктів, %d рецептів, %d пропозицій Сільпо (%d продуктів з пропозиціями, ліміт на продукт: %s)",
                products.size(), recipes.size(), offers.size(), perProduct.size(),
                limit == Integer.MAX_VALUE ? "усі збережені" : limit);
        return new CatalogData(products, recipes, names, offers, source);
    }

    /** Як ProductOffer.maxPackages(): залишок на складі в упаковках; null — невідомо або схема до V21. */
    private static Integer stockPackages(ResultSet rs) {
        try {
            BigDecimal stock = rs.getBigDecimal("stock");
            if (stock == null) {
                return null;
            }
            com.dietoptimizer.model.ProductOffer o = com.dietoptimizer.model.ProductOffer.builder()
                    .stock(stock).packageSizeG(rs.getInt("package_size_g"))
                    .isWeighted(rs.getBoolean("is_weighted")).build();
            return o.maxPackages();
        } catch (SQLException noStockColumn) {
            return null;
        }
    }

    private DietOptimizationInput buildInput(Profile p, CatalogData d, Settings s) {
        return new DietOptimizationInput(
                s.kcal(), s.minP(), s.maxP(), s.minF(), s.maxF(), s.minC(), s.maxC(), s.budget(), s.cookLimit(),
                s.mealsPerDay(), s.prepTypes(), s.excluded(),
                p.cost(), p.macros(), p.time(), p.variety(),
                d.products(), d.recipes(), s.pantry(), d.offers());
    }

    private Settings loadUserSettings(Connection conn, long userId) throws SQLException {
        Map<Long, Integer> pantry = new HashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT product_id, quantity_g FROM pantry_items WHERE user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    pantry.merge(rs.getLong("product_id"), rs.getInt("quantity_g"), Integer::sum);
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM nutrition_profiles WHERE user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("Немає профілю харчування для користувача " + userId);
                }
                Set<PrepType> prep = EnumSet.noneOf(PrepType.class);
                for (String t : Objects.toString(rs.getString("allowed_prep_types"), "").split(",")) {
                    if (!t.isBlank()) {
                        prep.add(PrepType.valueOf(t.trim()));
                    }
                }
                Set<Long> excluded = new HashSet<>();
                for (String t : Objects.toString(rs.getString("excluded_product_ids"), "").split(",")) {
                    if (!t.isBlank()) {
                        excluded.add(Long.parseLong(t.trim()));
                    }
                }
                return new Settings(rs.getInt("target_calories"), rs.getInt("min_protein"), rs.getInt("max_protein"),
                        rs.getInt("min_fat"), rs.getInt("max_fat"), rs.getInt("min_carbs"), rs.getInt("max_carbs"),
                        rs.getBigDecimal("max_weekly_budget_uah"), rs.getInt("max_cook_time_min"),
                        rs.getInt("meals_per_day"), prep, excluded, pantry,
                        "профіль користувача " + userId + " з БД");
            }
        }
    }

    private Profile loadUserPriorities(Connection conn, long userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT priority_cost, priority_macros, priority_time, priority_variety FROM nutrition_profiles WHERE user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new Profile("U" + userId, rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4));
            }
        }
    }

    // ------------------------------------------------------------- metrics

    private static final String[] HEADER = {
            "Профіль", "В/К/Ч/Р", "Ліміт повторів", "Статус CP-SAT", "Час решателя, с", "Повний час, с", "Кошик, ₴",
            "Залишки SHORT, г", "Залишки SHORT, ₴", "Сер. ккал/день", "Повтори страв", "Сер. готування, хв/день", "Б/Ж/В, г/день"
    };

    private String[] metrics(Profile p, DietOptimizationResult r, double wallSec, CatalogData d) {
        if (r.status().name().equals("INFEASIBLE")) {
            return new String[]{p.code(), p.cost() + "/" + p.macros() + "/" + p.time() + "/" + p.variety(), "—",
                    r.solverStatus() + " (план INFEASIBLE)", String.format(Locale.ROOT, "%.2f", r.solveTimeSec()),
                    String.format(Locale.ROOT, "%.2f", wallSec), "—", "—", "—", "—", "—", "—", "—"};
        }
        Map<Long, ProductData> byId = new HashMap<>();
        d.products().forEach(pd -> byId.put(pd.id(), pd));
        int shortLeftG = 0;
        BigDecimal shortLeftUah = BigDecimal.ZERO;
        for (CartLine line : r.cartLines()) {
            if (line.shelfLifeCategory() != ShelfLifeCategory.SHORT || line.leftoverG() <= 0) {
                continue;
            }
            int purchasedG = line.totalNeededG() - line.pantryUsedG() + line.leftoverG();
            shortLeftG += line.leftoverG();
            if (purchasedG > 0) {
                // ціна грама купленого товару (середня, якщо куплено кілька пропозицій)
                shortLeftUah = shortLeftUah.add(line.totalCostUah()
                        .multiply(BigDecimal.valueOf(line.leftoverG()))
                        .divide(BigDecimal.valueOf(purchasedG), 2, RoundingMode.HALF_UP));
            }
        }
        Map<Long, Integer> uses = new HashMap<>();
        for (SelectedMeal m : r.selectedMeals()) {
            uses.merge(m.recipeId(), 1, Integer::sum);
        }
        int repeats = uses.values().stream().mapToInt(u -> Math.max(0, u - 1)).sum();
        return new String[]{
                p.code(),
                p.cost() + "/" + p.macros() + "/" + p.time() + "/" + p.variety(),
                repeatLimit(p, r),
                String.valueOf(r.solverStatus()) + (r.status().name().equals("INFEASIBLE") ? " (план INFEASIBLE)" : ""),
                String.format(Locale.ROOT, "%.2f", r.solveTimeSec()),
                String.format(Locale.ROOT, "%.2f", wallSec),
                r.totalCostUah().setScale(2, RoundingMode.HALF_UP).toPlainString(),
                String.valueOf(shortLeftG),
                shortLeftUah.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                r.avgCalories().setScale(0, RoundingMode.HALF_UP).toPlainString(),
                String.valueOf(repeats),
                String.format(Locale.ROOT, "%.1f", r.totalCookTimeMin() / 7.0),
                r.avgProtein().setScale(0, RoundingMode.HALF_UP) + "/" + r.avgFat().setScale(0, RoundingMode.HALF_UP)
                        + "/" + r.avgCarbs().setScale(0, RoundingMode.HALF_UP)
        };
    }

    /** Ліміт повторів, з яким складено план: базовий, послаблений («… ліміт повторів N») або «без ліміту». */
    private static String repeatLimit(Profile p, DietOptimizationResult r) {
        String st = String.valueOf(r.solverStatus());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("ліміт повторів (\\d+)").matcher(st);
        if (m.find()) {
            return m.group(1);
        }
        if (st.contains("без ліміту")) {
            return "без ліміту";
        }
        return String.valueOf(com.dietoptimizer.optimization.VarietyLimits.baseLimit(p.variety()));
    }

    private void writeReport(String label, CatalogData d, List<String[]> rows) throws IOException {
        Path dir = Path.of("experiments");
        Files.createDirectories(dir);
        StringBuilder md = new StringBuilder();
        md.append("# Експеримент пріоритетів A–H — ").append(label).append("\n\n");
        md.append("Дата: ").append(LocalDateTime.now().withNano(0)).append(". Дані: ").append(d.source())
                .append(". Налаштування: ").append(reportSettings).append(". ")
                .append("Решатель: ").append(Integer.getInteger("experiment.workers", 4)).append(" потоків, ліміт ")
                .append(System.getProperty("experiment.primarySec", "15")).append(" с.\n\n");
        md.append("| ").append(String.join(" | ", HEADER)).append(" |\n|");
        md.append("---|".repeat(HEADER.length)).append("\n");
        StringBuilder csv = new StringBuilder(String.join(";", HEADER)).append("\n");
        for (String[] row : rows) {
            md.append("| ").append(String.join(" | ", row)).append(" |\n");
            csv.append(String.join(";", row)).append("\n");
        }
        Files.writeString(dir.resolve("priority_" + label + ".md"), md.toString(), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("priority_" + label + ".csv"), csv.toString(), StandardCharsets.UTF_8);
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? def : v;
    }
}

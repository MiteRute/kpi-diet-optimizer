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
 * Pure helper for matching Silpo MCP product candidates to internal {@link Product} entries:
 * filters out processed/unrelated modifiers, prioritizes fresh weighted produce, keeps the real
 * package size and price of every item, guards against wrong matches by price per kg (x4 vs catalog)
 * and returns several offers sorted by price per kg (to catch promos across brands and sizes).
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
            "салат",
            // готові або оброблені продукти, які не замінюють сирий інгредієнт (виявлено на реальних відповідях)
            "солен",
            "солон",
            "смажен",
            "варен",
            "тушкован",
            "шинк",
            "мітбол",
            "корейськ",
            "хумус",
            "суміш",
            "мікс",
            "в/к",
            "к/в",
            "с/в",
            "х/к",
            "г/к",
            // заморожений товар замість свіжого (шпинат), спрей / ароматизована олія, готові страви з м'ясом
            "заморож",
            "спрей",
            "спреї",
            "часник",
            "тальятел",
            "бургундськ",
            "гуляш",
            "котлет",
            // інший виріб замість хліба: «Лаваш Цар-Хліб з цільнозерновим борошном», «Хлібці …»
            "лаваш",
            "хлібц",
            // готові страви з м'яса («Куряче філе гриль», «… сувід», «… по-французьки»)
            "гриль",
            "сувід",
            "по-французьк",
            // консервація замість свіжого овоча («Перець Верес солодкий стерилізований с/б»);
            // для консервованого продукту каталогу дозволено, див. PRESERVED_ROOTS
            "стерилізован",
            "марінован",
            // похідні від томатів замість свіжих помідорів («Паста томатна», «Сік томатний», «Кетчуп»);
            // свіжі в назві: іменник «Томат/Томати», тому «томатн» безпечно відсікає переробку
            "томатн",
            "кетчуп"
    );

    /**
     * Синоніми головних слів (за початком слова): у Сільпо свіжі помідори називаються «Томат …»,
     * білокачанна капуста: «Капуста білоголова», цільнозерновий хліб, «Хліб … Повнозерновий».
     */
    private static final List<List<String>> SYNONYM_ROOTS = List.of(
            List.of("помідор", "томат"),
            List.of("білокачан", "білоголов"),
            List.of("цільнозерн", "повнозерн")
    );

    /**
     * Ознаки консервації: якщо продукт каталогу сам консервований («Квасоля червона консервована»), будь-яка
     * з них у назві товару допустима («Квасоля … натуральна стерилізована»); для свіжого продукту: ні.
     */
    private static final List<String> PRESERVED_ROOTS = List.of("консерв", "стерилізован", "маринован", "марінован");

    /**
     * Вид м'яса / птиці. Якщо в продукті каталогу є вид, товар мусить мати той самий вид і не мати іншого:
     * «Філе індички» не підбирається до «Філе куряче «Епікур»». Порівняння: за початком слова.
     */
    private static final Map<String, List<String>> SPECIES_ROOTS = Map.of(
            "курка", List.of("кур'я", "куряч", "курк", "курят", "курин", "курей", "курча"),
            "індичка", List.of("індич", "індик", "індюш"),
            "свинина", List.of("свин"),
            "яловичина", List.of("ялович"),
            "телятина", List.of("телят", "теляч"),
            "качка", List.of("качин", "качк", "каче"),
            "кролик", List.of("кролик", "кроля", "кроляч"),
            "баранина", List.of("баран", "ягнят", "ягня")
    );

    /** Загальні слова, які не можуть бути головним словом продукту: у «Філе індички» головне, «індички». */
    private static final List<String> GENERIC_HEAD_ROOTS = List.of("філе", "м'ясо", "фарш");

    /**
     * Свіжі овочі й фрукти (вагові продукти каталогу): жорсткіший захист за ціною за кг, ніж ×4. На реальних даних
     * звичайні товари тримаються в межах 0.64-1.67× каталогу (мита картопля й морква ≈1.65×), а преміальні
     * викиди: 1.82-2.70× («Помідор Наомі» 348 ₴/кг при 169 ₴/кг у каталозі = 2.06×; поріг ×2.5 його не відсікає).
     * Якщо жоден товар не пройшов, продукт купується упаковкою каталогу.
     */
    static final BigDecimal MAX_FRESH_PRODUCE_PRICE_RATIO = new BigDecimal("1.8");

    /**
     * Нехарчові товари (косметика, побутова хімія, корм для тварин), які Сільпо повертає за назвою інгредієнта
     * («Кондиціонер … з авокадо»). Категорії товару відповідь Сільпо не містить (лише name, slug, price,
     * displayRatio…), тому відсіювання за словами. Порівняння: за початком слова назви, а не підрядком:
     * «маскарпоне», «кремовий», «гелевий» тощо не відкидаються.
     */
    private static final List<String> NON_FOOD_PREFIXES = List.of(
            "кондиціонер", "шампун", "волосс", "косметик", "косметич", "лосьйон", "дезодорант",
            "антиперспірант", "обличч", "ополіскувач", "зубн", "пральн", "миюч", "засіб", "засоб",
            "скраб", "підгузк", "серветк", "корм", "туалетн", "парфум", "свічк", "освіжувач", "гігієн",
            "догляд", "депіляц", "бритв", "тампон", "прокладк", "пелюшк"
            // «шкір» навмисно немає: «Хек філе без шкіри», харчовий товар
    );

    /** Короткі нехарчові слова: лише точний збіг слова («крем-сир» → «крем» лишається дозволеним, див. нижче). */
    private static final Set<String> NON_FOOD_WORDS = Set.of(
            "маска", "маски", "гель", "гелі", "гелю", "мило", "мила", "тіла", "котів", "кішок", "собак", "тварин",
            "крем", "креми", "кремом"
    );

    /** Харчові сполучення зі словом «крем», які не є косметикою. */
    private static final List<String> FOOD_CREAM_PHRASES = List.of("крем-сир", "крем сир", "крем-суп", "крем-брюле");

    /**
     * Описові слова запиту («охолоджене», «свіжий», «мита»…) не визначають товар,
     * тому не враховуються в релевантності.
     */
    private static final List<String> DESCRIPTOR_ROOTS = List.of(
            "охолодж", "заморож", "свіж", "мит", "відбірн", "нежирн", "сирий", "сира", "сире"
    );

    /**
     * Пропозиція, дорожча за найдешевшу (за кг) пропозицію того ж продукту більш ніж у стільки разів,
     * відкидається: зазвичай це мультипак, у якого Сільпо вказує вагу однієї банки («Тунець Rio Mare 160 г»
     * за 414 ₴: 2590 ₴/кг проти 1350 ₴/кг у сусідньої банки), або нішевий товар, який решатель однаково не обере.
     */
    static final BigDecimal MAX_RELATIVE_PRICE_PER_KG = new BigDecimal("1.8");

    /** Частка від найкращої релевантності, нижче якої пропозиція відкидається. */
    static final double RELATIVE_RELEVANCE = 0.75;

    /*
     * Фасована молочка (йогурт, молоко, кефір, сир кисломолочний). Акційне відро 1 кг йогурту за 99,90 ₴/кг
     * робило «найдешевшу за кг» опорою правила ×1,8 і відсікало всі звичайні стакани (≈200 ₴/кг), а ліміт
     * «5 найдешевших за кг» витісняв молоко 500 мл і кефір 250 г пляшками 870-900 мл. Тому для молочки:
     * опора ×1,8: медіана регулярних цін за кг (ціна до акції, якщо є); жирність товару в межах ±1 п. п.
     * від жирності продукту; без смакових і дитячих; у молока й кефіру спершу найдешевша пропозиція кожної
     * розмірної групи, далі найдешевші за кг, разом до {@link #DAIRY_OFFER_CAP}. Овочі, м'ясо, риба: як було.
     */
    /** Найбільше пропозицій на продукт для молока й кефіру (розмірні групи), щоб не сповільнити решатель. */
    static final int DAIRY_OFFER_CAP = 8;
    /** Допустима різниця жирності товару і продукту, відсоткових пунктів (2 % → 3 % так, 7 % ні). */
    static final double DAIRY_FAT_TOLERANCE = 1.0;
    /** Межі розмірних груп молока й кефіру, г: до 350, 350-699, від 700. */
    static final int[] DAIRY_SIZE_GROUP_BOUNDS = {350, 700};

    private static final List<String> DAIRY_HEAD_ROOTS = List.of("йогурт", "молок", "кефір");
    private static final List<String> DAIRY_SIZE_GROUP_ROOTS = List.of("молок", "кефір");
    private static final List<String> DAIRY_FLAVOR_ROOTS = List.of(
            "полуниц", "суниц", "малин", "банан", "чорниц", "персик", "вишн", "фісташ", "манго", "ваніл",
            "яблук", "інжир", "грейпфрут", "наповнювач", "смак", "какао", "шоколад", "кокос", "горіх", "злак",
            "мюслі", "ягід", "фрукт", "карамел", "дитяч", "дітей", "малюк"
    );
    private static final Pattern FAT_PERCENT_PATTERN = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*%");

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

    private static final Pattern BARE_PIECE_PATTERN = Pattern.compile("(?iu)\\s*(шт\\.?|pcs)\\s*");

    private static final Pattern MULTIPACK_PATTERN = Pattern.compile("(?iu)^\\s*(\\d{1,3})\\s*[*xх×]\\s*(?=\\d)");

    /** Апостроф усередині слова («м'якоть», «в'ялений»): частина слова. */
    private static final Pattern TOKEN_SPLIT_PATTERN = Pattern.compile("[^\\p{L}\\p{Nd}']+");

    /**
     * Реальна пропозиція товару для продукту: упаковка в грамах і ціна саме цієї упаковки (без перерахунку).
     * Для вагового товару упаковка = крок продукту, ціна = ціна за кг × крок / 1000.
     */
    public record OfferMatch(
            SilpoProductCandidate candidate,
            int packageSizeG,
            BigDecimal priceUah,
            BigDecimal oldPriceUah,
            boolean weighted,
            BigDecimal pricePerKgUah
    ) {}

    private record ScoredCandidate(
            SilpoProductCandidate candidate,
            int packageSizeG,
            BigDecimal priceUah,
            BigDecimal oldPriceUah,
            BigDecimal pricePerKg,
            double relevance,
            int positionIndex
    ) {}

    /** Крок вагового товару, якщо продукт каталогу не ваговий і Сільпо не вказав displayRatio. */
    static final int DEFAULT_WEIGHTED_STEP_G = 100;

    /**
     * Добирає до {@code limit} реальних пропозицій для продукту: доступність, стоп-слова, правило «філе»,
     * поріг релевантності, перевага вагових товарів, захист ×4 за ціною за кг відносно каталогу.
     * Результат відсортовано за ціною за кг, дублікати (однакові розмір і ціна) прибрано.
     */
    public List<OfferMatch> matchOffers(Product product, List<SilpoProductCandidate> candidates, int limit) {
        if (product == null || candidates == null || candidates.isEmpty() || limit <= 0) {
            return List.of();
        }

        String referenceText = buildReferenceText(product);
        String referenceQuery = (product.getSilpoSearchQuery() != null && !product.getSilpoSearchQuery().isBlank())
                ? product.getSilpoSearchQuery()
                : product.getName();
        List<String> queryTokens = coreTokens(referenceQuery);
        BigDecimal catalogPerKg = catalogPricePerKg(product);
        boolean dairy = isPackagedDairy(product, queryTokens);
        OptionalDouble productFat = dairy ? fatPercent(referenceQuery) : OptionalDouble.empty();

        List<ScoredCandidate> validCandidates = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            SilpoProductCandidate candidate = candidates.get(i);
            if (!isUsableCandidate(candidate)
                    || isNonFood(candidate.title())
                    || hasDisallowedStopWord(referenceText, candidate.title())
                    || !matchesFilletCutRule(referenceText, candidate.title())) {
                continue;
            }
            if (dairy && (hasDairyFlavor(candidate.title()) || !fatMatches(productFat, candidate.title()))) {
                continue;
            }

            int sizeG;
            BigDecimal price;
            BigDecimal oldPrice = null;
            boolean pieceSized = false;
            if (candidate.weighted()) {
                // Ціна вагового товару в Сільпо: за кг; пропозиція = один крок продукту
                sizeG = weightedStepG(product, candidate);
                price = candidate.price().multiply(BigDecimal.valueOf(sizeG)).divide(THOUSAND, 2, RoundingMode.HALF_UP);
                if (candidate.oldPrice() != null) {
                    oldPrice = candidate.oldPrice().multiply(BigDecimal.valueOf(sizeG)).divide(THOUSAND, 2, RoundingMode.HALF_UP);
                }
            } else {
                Integer pieceWeightG = pieceWeightG(product);
                OptionalDouble grams = packageGrams(candidate, pieceWeightG);
                // Розмір із ваги штуки («шт» × piece_weight_g): оцінка, тому для неї жорсткіший захист ціни за кг
                pieceSized = grams.isPresent() && pieceWeightG != null && packageGrams(candidate, null).isEmpty();
                if (grams.isEmpty() || Math.round(grams.getAsDouble()) <= 0) {
                    // Без розміру упаковку неможливо оптимізувати
                    log.debug("Skipping Silpo item without package size for product [id={}]: '{}' (ratio='{}')",
                            product.getId(), candidate.title(), candidate.displayRatio());
                    continue;
                }
                sizeG = (int) Math.round(grams.getAsDouble());
                price = candidate.price().setScale(2, RoundingMode.HALF_UP);
                oldPrice = candidate.oldPrice() != null ? candidate.oldPrice().setScale(2, RoundingMode.HALF_UP) : null;
            }
            if (price.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            if (oldPrice != null && oldPrice.compareTo(price) <= 0) {
                oldPrice = null;
            }

            BigDecimal perKg = price.multiply(THOUSAND).divide(BigDecimal.valueOf(sizeG), 2, RoundingMode.HALF_UP);
            if (!isWithinSanityBounds(catalogPerKg, perKg)) {
                log.warn("Skipping Silpo item for product [id={}, name='{}'] due to sanity-guard (> {}x per kg): " +
                                "catalog={} UAH/kg, offer={} UAH/kg ('{}', {} g, {} UAH)",
                        product.getId(), product.getName(), MAX_PRICE_RATIO, catalogPerKg, perKg,
                        candidate.title(), sizeG, price);
                continue;
            }
            if ((isFreshProduce(product) || pieceSized) && catalogPerKg != null
                    && perKg.compareTo(catalogPerKg.multiply(MAX_FRESH_PRODUCE_PRICE_RATIO)) > 0) {
                log.info("Skipping Silpo item for fresh produce / piece offer [id={}, name='{}']: {} UAH/kg is more than {}x the catalog "
                                + "price ({} UAH/kg): '{}', {} g, {} UAH",
                        product.getId(), product.getName(), perKg, MAX_FRESH_PRODUCE_PRICE_RATIO, catalogPerKg,
                        candidate.title(), sizeG, price);
                continue;
            }

            Set<String> titleTokens = tokenize(candidate.title());
            String headToken = headToken(queryTokens);
            if (headToken != null && tokenMatch(headToken, titleTokens) == 0.0) {
                // Головне слово запиту має бути в назві: «Тунець…» не замінюється «М'ясом курей…»,
                // «Філе індички»: «Філе курячим» (загальне «філе» головним словом не вважається)
                continue;
            }
            if (!matchesSpecies(referenceText, candidate.title())) {
                continue;
            }
            double relevance = computeTitleRelevance(queryTokens, titleTokens);
            validCandidates.add(new ScoredCandidate(candidate, sizeG, price, oldPrice, perKg, relevance, i));
        }

        if (validCandidates.isEmpty()) {
            return List.of();
        }

        // Keep candidates that are relevant to the product query so unrelated cheap items cannot win
        double maxRelevance = validCandidates.stream().mapToDouble(ScoredCandidate::relevance).max().orElse(0.0);
        List<ScoredCandidate> pool = validCandidates;
        if (maxRelevance > 0.0) {
            // Кілька пропозицій на продукт: лишаємо лише близькі до найкращого збігу
            double minRelevance = Math.max(0.25, maxRelevance * RELATIVE_RELEVANCE);
            List<ScoredCandidate> relevant = validCandidates.stream()
                    .filter(sc -> sc.relevance() >= minRelevance)
                    .toList();
            if (!relevant.isEmpty()) {
                pool = relevant;
            }
        }

        // Prioritize fresh weighted produce (weighted == true) when applicable and available
        if (shouldPreferFreshWeighted(product)) {
            List<ScoredCandidate> weightedPool = pool.stream().filter(sc -> sc.candidate().weighted()).toList();
            if (!weightedPool.isEmpty()) {
                pool = weightedPool;
            }
        }

        List<ScoredCandidate> sorted = pool.stream()
                .sorted(Comparator.comparing(ScoredCandidate::pricePerKg)
                        .thenComparing(Comparator.comparingDouble(ScoredCandidate::relevance).reversed())
                        .thenComparingInt(ScoredCandidate::positionIndex))
                .toList();

        List<OfferMatch> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // Опора правила ×1,8: найдешевша за кг; для молочки: медіана регулярних цін за кг
        BigDecimal anchorPerKg = dairy ? medianRegularPerKg(sorted) : sorted.get(0).pricePerKg();
        String anchorName = dairy ? "the median regular price" : "the cheapest offer";
        BigDecimal relativeCap = anchorPerKg.multiply(MAX_RELATIVE_PRICE_PER_KG);
        boolean sizeGroups = dairy && queryTokens.stream().findFirst()
                .map(head -> DAIRY_SIZE_GROUP_ROOTS.stream().anyMatch(head::startsWith)).orElse(false);
        List<ScoredCandidate> eligible = new ArrayList<>();
        for (ScoredCandidate sc : sorted) {
            if (sc.pricePerKg().compareTo(relativeCap) > 0) {
                log.info("Skipping Silpo item for product [id={}, name='{}']: {} UAH/kg is more than {}x {} ({} UAH/kg): '{}', {} g, {} UAH",
                        product.getId(), product.getName(), sc.pricePerKg(), MAX_RELATIVE_PRICE_PER_KG, anchorName,
                        anchorPerKg, sc.candidate().title(), sc.packageSizeG(), sc.priceUah());
                continue;
            }
            if (!seen.add(sc.packageSizeG() + "|" + sc.priceUah().toPlainString())) {
                continue;
            }
            eligible.add(sc);
        }
        List<ScoredCandidate> chosen = sizeGroups ? pickBySizeGroups(eligible, Math.max(limit, DAIRY_OFFER_CAP))
                : eligible.subList(0, Math.min(limit, eligible.size()));
        for (ScoredCandidate sc : chosen) {
            result.add(new OfferMatch(sc.candidate(), sc.packageSizeG(), sc.priceUah(), sc.oldPriceUah(),
                    sc.candidate().weighted(), sc.pricePerKg()));
        }
        return result;
    }

    /**
     * Молоко й кефір: спершу найдешевша за кг пропозиція кожної розмірної групи (щоб мала пляшка не
     * витіснялася великими), далі решта за ціною за кг; разом не більше {@code cap}; порядок: за ціною за кг.
     */
    private static List<ScoredCandidate> pickBySizeGroups(List<ScoredCandidate> sortedByPerKg, int cap) {
        List<ScoredCandidate> picked = new ArrayList<>();
        Set<Integer> groupsTaken = new HashSet<>();
        for (ScoredCandidate sc : sortedByPerKg) {
            if (picked.size() < cap && groupsTaken.add(dairySizeGroup(sc.packageSizeG()))) {
                picked.add(sc);
            }
        }
        for (ScoredCandidate sc : sortedByPerKg) {
            if (picked.size() >= cap) {
                break;
            }
            if (!picked.contains(sc)) {
                picked.add(sc);
            }
        }
        picked.sort(Comparator.comparing(ScoredCandidate::pricePerKg)
                .thenComparingInt(ScoredCandidate::positionIndex));
        return picked;
    }

    static int dairySizeGroup(int sizeG) {
        int group = 0;
        while (group < DAIRY_SIZE_GROUP_BOUNDS.length && sizeG >= DAIRY_SIZE_GROUP_BOUNDS[group]) {
            group++;
        }
        return group;
    }

    /** Медіана регулярних цін за кг (ціна до акції, якщо товар в акції), щоб акція не ставала опорою. */
    private static BigDecimal medianRegularPerKg(List<ScoredCandidate> candidates) {
        List<BigDecimal> perKg = new ArrayList<>(candidates.size());
        for (ScoredCandidate sc : candidates) {
            BigDecimal regular = sc.oldPriceUah() != null ? sc.oldPriceUah() : sc.priceUah();
            perKg.add(regular.multiply(THOUSAND).divide(BigDecimal.valueOf(sc.packageSizeG()), 2, RoundingMode.HALF_UP));
        }
        Collections.sort(perKg);
        int n = perKg.size();
        return n % 2 == 1 ? perKg.get(n / 2)
                : perKg.get(n / 2 - 1).add(perKg.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
    }

    /** Фасована молочка: йогурт, молоко, кефір, сир кисломолочний (не ваговий товар). */
    boolean isPackagedDairy(Product product, List<String> queryTokens) {
        if (product == null || product.isWeighted() || queryTokens.isEmpty()) {
            return false;
        }
        String head = queryTokens.get(0);
        if (DAIRY_HEAD_ROOTS.stream().anyMatch(head::startsWith)) {
            return true;
        }
        return head.startsWith("сир") && queryTokens.stream().anyMatch(t -> t.startsWith("кисломолочн"));
    }

    private boolean hasDairyFlavor(String candidateTitle) {
        String normalized = normalizeText(candidateTitle);
        return DAIRY_FLAVOR_ROOTS.stream().anyMatch(normalized::contains);
    }

    /** Жирність у назві («2,5%», «2.5 %»): остання згадка; немає: порожньо. */
    static OptionalDouble fatPercent(String text) {
        if (text == null) {
            return OptionalDouble.empty();
        }
        Matcher m = FAT_PERCENT_PATTERN.matcher(text);
        OptionalDouble last = OptionalDouble.empty();
        while (m.find()) {
            last = OptionalDouble.of(Double.parseDouble(m.group(1).replace(',', '.')));
        }
        return last;
    }

    /** Жирність товару в межах ±{@link #DAIRY_FAT_TOLERANCE} від продукту; якщо в одній із назв її немає: так. */
    private static boolean fatMatches(OptionalDouble productFat, String candidateTitle) {
        OptionalDouble candidateFat = fatPercent(candidateTitle);
        if (productFat.isEmpty() || candidateFat.isEmpty()) {
            return true;
        }
        return Math.abs(productFat.getAsDouble() - candidateFat.getAsDouble()) <= DAIRY_FAT_TOLERANCE + 1e-9;
    }

    /** Ціна резервної пропозиції каталогу за кг (опора захисту ×4). */
    public BigDecimal catalogPricePerKg(Product product) {
        if (product == null || product.getPriceUah() == null
                || product.getPackageSizeG() == null || product.getPackageSizeG() <= 0) {
            return null;
        }
        return product.getPriceUah().multiply(THOUSAND)
                .divide(BigDecimal.valueOf(product.getPackageSizeG()), 2, RoundingMode.HALF_UP);
    }

    /** Крок вагового товару: крок продукту, якщо він ваговий, інакше displayRatio Сільпо (зазвичай 100 г). */
    int weightedStepG(Product product, SilpoProductCandidate candidate) {
        if (product.isWeighted() && product.getPackageSizeG() != null && product.getPackageSizeG() > 0) {
            return product.getPackageSizeG();
        }
        OptionalDouble ratio = parseDisplayRatioGrams(candidate.displayRatio(), pieceWeightG(product));
        if (ratio.isPresent() && ratio.getAsDouble() >= 1.0) {
            return (int) Math.round(ratio.getAsDouble());
        }
        return DEFAULT_WEIGHTED_STEP_G;
    }

    /** Вага однієї штуки: products.piece_weight_g, інакше unit_weight_g (> 1, як у яєць), інакше невідома. */
    public static Integer pieceWeightG(Product product) {
        if (product == null) {
            return null;
        }
        if (product.getPieceWeightG() != null && product.getPieceWeightG() > 0) {
            return product.getPieceWeightG();
        }
        return product.getUnitWeightG() != null && product.getUnitWeightG() > 1 ? product.getUnitWeightG() : null;
    }

    /** Вага фасованого товару: з displayRatio, інакше з назви («Гречка 800 г», «0,9 кг»). */
    public OptionalDouble packageGrams(SilpoProductCandidate candidate, Integer unitWeightG) {
        OptionalDouble fromRatio = parseDisplayRatioGrams(candidate.displayRatio(), unitWeightG);
        if (fromRatio.isPresent()) {
            return fromRatio;
        }
        return parseTitleGrams(candidate.title(), unitWeightG);
    }

    /** Остання згадка ваги в назві товару (вага зазвичай наприкінці назви). */
    public OptionalDouble parseTitleGrams(String title, Integer unitWeightG) {
        if (title == null || title.isBlank()) {
            return OptionalDouble.empty();
        }
        Matcher m = DISPLAY_RATIO_PATTERN.matcher(title);
        int lastStart = -1;
        while (m.find()) {
            lastStart = m.start();
        }
        return lastStart < 0 ? OptionalDouble.empty() : parseDisplayRatioGrams(title.substring(lastStart), unitWeightG);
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

        boolean productPreserved = PRESERVED_ROOTS.stream().anyMatch(normalizedProduct::contains);
        for (String root : STOP_WORD_ROOTS) {
            if (productPreserved && PRESERVED_ROOTS.contains(root)) {
                continue;
            }
            if (normalizedCandidate.contains(root) && !normalizedProduct.contains(root)) {
                return true;
            }
        }
        return false;
    }

    /** Свіжі овочі й фрукти: вагові продукти каталогу (помідори, огірки, перець, банани, яблука, картопля…). */
    public boolean isFreshProduce(Product product) {
        return product != null && product.isWeighted();
    }

    /** Головне слово запиту: перше значуще слово, яке не є загальним («філе», «м'ясо», «фарш»). */
    private static String headToken(List<String> queryTokens) {
        for (String token : queryTokens) {
            if (GENERIC_HEAD_ROOTS.stream().noneMatch(token::startsWith)) {
                return token;
            }
        }
        return queryTokens.isEmpty() ? null : queryTokens.get(0);
    }

    /**
     * Вид м'яса/птиці: якщо продукт його називає, товар має той самий вид і жодного іншого
     * («Філе індички» ≠ «Філе куряче»; «Куряче філе» ≠ «Філе індиче»).
     */
    public boolean matchesSpecies(String productReferenceText, String candidateTitle) {
        Set<String> productSpecies = species(productReferenceText);
        if (productSpecies.isEmpty()) {
            return true;
        }
        Set<String> candidateSpecies = species(candidateTitle);
        return !candidateSpecies.isEmpty() && productSpecies.containsAll(candidateSpecies);
    }

    private Set<String> species(String text) {
        Set<String> found = new HashSet<>();
        for (String token : tokenize(text)) {
            SPECIES_ROOTS.forEach((kind, roots) -> {
                if (roots.stream().anyMatch(token::startsWith)) {
                    found.add(kind);
                }
            });
        }
        return found;
    }

    /** Нехарчовий товар: косметика, побутова хімія, гігієна, корм для тварин. */
    public boolean isNonFood(String candidateTitle) {
        if (candidateTitle == null || candidateTitle.isBlank()) {
            return false;
        }
        String normalized = normalizeText(candidateTitle);
        for (String token : TOKEN_SPLIT_PATTERN.split(normalized)) {
            if (token.isEmpty()) {
                continue;
            }
            if (NON_FOOD_PREFIXES.stream().anyMatch(token::startsWith)) {
                return true;
            }
            if (NON_FOOD_WORDS.contains(token)) {
                if (token.startsWith("крем") && FOOD_CREAM_PHRASES.stream().anyMatch(normalized::contains)) {
                    continue;
                }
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

    public OptionalDouble parseDisplayRatioGrams(String displayRatio, Integer unitWeightG) {
        if (displayRatio == null || displayRatio.isBlank()) {
            return OptionalDouble.empty();
        }

        // Мультипак «5*80г» / «4 x 100 г»: кількість × вага однієї штуки
        int multiplier = 1;
        Matcher multi = MULTIPACK_PATTERN.matcher(displayRatio);
        if (multi.find()) {
            multiplier = Integer.parseInt(multi.group(1));
            displayRatio = displayRatio.substring(multi.end());
        }

        Matcher matcher = DISPLAY_RATIO_PATTERN.matcher(displayRatio);
        if (!matcher.find()) {
            // Просто «шт» без числа («Авокадо Хасс стиглий», 51,49 ₴/шт): одна штука
            if (BARE_PIECE_PATTERN.matcher(displayRatio).matches() && unitWeightG != null && unitWeightG > 1) {
                return OptionalDouble.of((double) unitWeightG * multiplier);
            }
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
        OptionalDouble grams = switch (unit) {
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
        return grams.isPresent() ? OptionalDouble.of(grams.getAsDouble() * multiplier) : grams;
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

    private double computeTitleRelevance(List<String> queryTokens, Set<String> titleTokens) {
        if (queryTokens.isEmpty() || titleTokens.isEmpty()) {
            return 0.0;
        }
        double matched = 0.0;
        for (String qToken : queryTokens) {
            matched += tokenMatch(qToken, titleTokens);
        }
        return matched / queryTokens.size();
    }

    private double tokenMatch(String qToken, Set<String> titleTokens) {
        if (titleTokens.contains(qToken) || hasSynonymMatch(qToken, titleTokens)) {
            return 1.0;
        }
        return qToken.length() >= 3 && hasStemMatch(qToken, titleTokens) ? 0.75 : 0.0;
    }

    /** Значущі слова запиту: без описових слів і без чисел («2.5%», «10 шт»). */
    private List<String> coreTokens(String query) {
        List<String> result = new ArrayList<>();
        for (String token : tokenize(query)) {
            if (token.chars().anyMatch(Character::isDigit) || "шт".equals(token)) {
                continue;
            }
            if (DESCRIPTOR_ROOTS.stream().anyMatch(token::startsWith)) {
                continue;
            }
            result.add(token);
        }
        return result;
    }

    /** «помідори» ≈ «томат», «білокачанна» ≈ «білоголова», «цільнозерновий» ≈ «повнозерновий». */
    private static boolean hasSynonymMatch(String qToken, Set<String> titleTokens) {
        for (List<String> group : SYNONYM_ROOTS) {
            if (group.stream().noneMatch(qToken::startsWith)) {
                continue;
            }
            for (String tToken : titleTokens) {
                if (group.stream().anyMatch(tToken::startsWith)) {
                    return true;
                }
            }
        }
        return false;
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
        for (String raw : TOKEN_SPLIT_PATTERN.split(normalizeText(text))) {
            String part = raw.replaceAll("^'+|'+$", "");
            if (part.length() >= 2) {
                tokens.add(part);
            }
        }
        return tokens;
    }
}

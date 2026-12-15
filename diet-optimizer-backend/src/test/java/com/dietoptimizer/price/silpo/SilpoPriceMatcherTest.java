package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.silpo.SilpoPriceMatcher.OfferMatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;

class SilpoPriceMatcherTest {

    private final SilpoPriceMatcher matcher = new SilpoPriceMatcher();

    private static SilpoProductCandidate item(long id, String title, String price, boolean weighted, String ratio) {
        return new SilpoProductCandidate(id, title, new BigDecimal(price), weighted, ratio, true, 10.0);
    }

    @Test
    @DisplayName("Weighted item: offer = product step, price = price per kg x step / 1000")
    void weightedItemUsesProductStep() {
        Product tomatoes = Product.builder()
                .id(22L).name("Помідори свіжі").packageSizeG(150).priceUah(new BigDecimal("20.97"))
                .unitWeightG(1).isWeighted(true).build();

        List<OfferMatch> offers = matcher.matchOffers(tomatoes,
                List.of(item(1001L, "Помідор рожевий ваговий", "119.90", true, "100г")), 5);

        assertThat(offers).hasSize(1);
        assertThat(offers.get(0).packageSizeG()).isEqualTo(150);
        // 119.90 * 150 / 1000 = 17.985 -> 17.99
        assertThat(offers.get(0).priceUah()).isEqualByComparingTo("17.99");
        assertThat(offers.get(0).weighted()).isTrue();
        assertThat(offers.get(0).pricePerKgUah()).isEqualByComparingTo("119.93");
    }

    @Test
    @DisplayName("Packaged item: real size from displayRatio (г, кг, л, мл, multipack) and real price without rescaling")
    void packagedItemKeepsRealSizeAndPrice() {
        Product buckwheat = Product.builder()
                .id(13L).name("Крупа гречана ядриця").packageSizeG(1000)
                .priceUah(new BigDecimal("42.90")).unitWeightG(1).build();

        List<OfferMatch> offers = matcher.matchOffers(buckwheat, List.of(
                item(2001L, "Крупа гречана ядриця", "45.00", false, "900г"),
                item(2002L, "Крупа гречана ядриця Х", "89.00", false, "1кг"),
                item(2003L, "Крупа гречана ядриця у пакетиках", "36.00", false, "5*80г")
        ), 5);

        // сортування за ціною за кг: 50, 89, 90 ₴/кг (усі в межах 1.8× від найдешевшої)
        assertThat(offers).extracting(OfferMatch::packageSizeG).containsExactly(900, 1000, 400);
        assertThat(offers).extracting(OfferMatch::priceUah)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("45.00"), new BigDecimal("89.00"), new BigDecimal("36.00"));

        assertThat(matcher.parseDisplayRatioGrams("0.9л", 1)).hasValue(900.0);
        assertThat(matcher.parseDisplayRatioGrams("1,0 л", 1)).hasValue(1000.0);
        assertThat(matcher.parseDisplayRatioGrams("500 мл", 1)).hasValue(500.0);
        assertThat(matcher.parseDisplayRatioGrams("4*100г", 1)).hasValue(400.0);
        assertThat(matcher.parseDisplayRatioGrams("0,05кг", 1)).hasValue(50.0);
    }

    @Test
    @DisplayName("Packaged item without displayRatio takes the weight from the title")
    void sizeFromTitleWhenNoDisplayRatio() {
        Product buckwheat = Product.builder()
                .id(13L).name("Гречка").packageSizeG(1000)
                .priceUah(new BigDecimal("60.00")).unitWeightG(1).build();

        List<OfferMatch> offers = matcher.matchOffers(buckwheat, List.of(
                item(2101L, "Гречка ядриця Х 800 г", "52.00", false, null),
                item(2102L, "Гречка ядриця 0,9 кг", "60.00", false, "")
        ), 5);

        assertThat(offers).extracting(OfferMatch::packageSizeG).containsExactly(800, 900);
        assertThat(matcher.parseTitleGrams("Гречка 2 шт по 400 г", 1)).hasValue(400.0);
    }

    @Test
    @DisplayName("Item without a parsable size is skipped: it cannot be optimized")
    void skipsItemWithoutSize() {
        Product avocado = Product.builder()
                .id(32L).name("Авокадо Хасс").packageSizeG(200)
                .priceUah(new BigDecimal("79.90")).displayUnit("г").unitWeightG(1).build();

        assertThat(matcher.matchOffers(avocado, List.of(
                item(4001L, "Авокадо Хасс", "89.90", false, "1 шт"),
                item(4002L, "Авокадо Хасс", "85.50", false, null)
        ), 5)).isEmpty();
    }

    @Test
    @DisplayName("Pieces use product.unitWeightG (eggs 10 шт x 60 г = 600 г)")
    void piecesUseUnitWeight() {
        Product eggs = Product.builder()
                .id(6L).name("Яйця курячі С1").packageSizeG(600).priceUah(new BigDecimal("64.90"))
                .displayUnit("шт").unitWeightG(60).build();

        List<OfferMatch> offers = matcher.matchOffers(eggs, List.of(
                item(3001L, "Яйця курячі С1", "72.40", false, "10 шт"),
                item(3002L, "Яйця курячі С1 фермерські", "48.00", false, "6 шт")
        ), 5);

        assertThat(offers).extracting(OfferMatch::packageSizeG).containsExactly(600, 360);
    }

    @Test
    @DisplayName("Sanity guard compares price per kg with the catalog price per kg (x4)")
    void sanityGuardPerKg() {
        // catalog: 40.00 / 800 g = 50 UAH/kg
        Product oats = Product.builder()
                .id(14L).name("Вівсяні пластівці").packageSizeG(800)
                .priceUah(new BigDecimal("40.00")).unitWeightG(1).build();

        // 250 UAH/kg (x5) -> rejected; 10 UAH/kg (/5) -> rejected; 175 UAH/kg (x3.5) -> accepted
        assertThat(matcher.matchOffers(oats, List.of(item(6001L, "Вівсяні пластівці органік", "200.00", false, "800г")), 5)).isEmpty();
        assertThat(matcher.matchOffers(oats, List.of(item(6002L, "Вівсяні пластівці", "8.00", false, "800г")), 5)).isEmpty();
        // Small pack: 70.00 / 400 g = 175 UAH/kg -> accepted even though the package price differs from catalog
        List<OfferMatch> ok = matcher.matchOffers(oats, List.of(item(6003L, "Вівсяні пластівці", "70.00", false, "400г")), 5);
        assertThat(ok).hasSize(1);
        assertThat(ok.get(0).pricePerKgUah()).isEqualByComparingTo("175.00");
    }

    @Test
    @DisplayName("Skips unavailable / zero-stock / unrelated items")
    void filtersUnavailableAndUnrelated() {
        Product chicken = Product.builder()
                .id(1L).name("Куряче філе охолоджене").packageSizeG(700)
                .priceUah(new BigDecimal("139.00")).unitWeightG(1).build();

        List<OfferMatch> offers = matcher.matchOffers(chicken, List.of(
                new SilpoProductCandidate(5001L, "Куряче філе охолоджене", new BigDecimal("180.00"), true, "100г", false, 0.0),
                new SilpoProductCandidate(5002L, "Куряче філе охолоджене", new BigDecimal("185.00"), true, "100г", true, 0.0),
                item(5003L, "Соус до курки теріякі", "75.00", false, "250г"),
                item(5004L, "Філе куряче охолоджене", "210.00", true, "100г")
        ), 5);

        assertThat(offers).extracting(o -> o.candidate().externalId()).containsExactly(5004L);
        // Product is not weighted in the catalog -> Silpo step 100 g: 210.00 * 100 / 1000 = 21.00
        assertThat(offers.get(0).packageSizeG()).isEqualTo(100);
        assertThat(offers.get(0).priceUah()).isEqualByComparingTo("21.00");
    }

    @Test
    @DisplayName("Stop-word filter rejects dried bananas, sauerkraut, breaded hake unless root is in product name")
    void stopWordFilter() {
        Product bananas = Product.builder()
                .id(29L).name("Банани").silpoSearchQuery("Банан").packageSizeG(50)
                .priceUah(new BigDecimal("3.50")).unitWeightG(1).isWeighted(true).build();
        assertThat(matcher.matchOffers(bananas, List.of(
                item(7001L, "Банани сушені 150г", "9.50", false, "150г"),
                item(7002L, "Банан ваговий", "69.90", true, "100г")
        ), 5)).extracting(o -> o.candidate().externalId()).containsExactly(7002L);

        Product sauerkrautProduct = Product.builder()
                .id(99L).name("Капуста квашена").packageSizeG(500)
                .priceUah(new BigDecimal("35.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(sauerkrautProduct,
                List.of(item(7003L, "Капуста квашена з морквою 500г", "32.00", false, "500г")), 5)).hasSize(1);

        Product hake = Product.builder()
                .id(5L).name("Філе хека заморожене").silpoSearchQuery("Хек філе").packageSizeG(500)
                .priceUah(new BigDecimal("119.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(hake, List.of(
                item(7005L, "Філе хека в паніровці заморожене 500г", "99.00", false, "500г"),
                item(7006L, "Філе хека свіжоморожене 500г", "129.00", false, "500г")
        ), 5)).extracting(o -> o.candidate().externalId()).containsExactly(7006L);
    }

    @Test
    @DisplayName("Offers sorted by price per kg, duplicates (same size and price) removed, limited")
    void sortsDedupsAndLimits() {
        // Не молочка: для молока й кефіру діє власна стеля (розмірні групи, до 8 пропозицій)
        Product rice = Product.builder()
                .id(15L).name("Рис басматі").packageSizeG(900)
                .priceUah(new BigDecimal("48.90")).unitWeightG(1).build();

        List<OfferMatch> offers = matcher.matchOffers(rice, List.of(
                item(8001L, "Рис басматі ТМ Ферма", "60.00", false, "900г"),
                item(8002L, "Рис басматі ТМ Яготинське", "40.00", false, "0.9кг"),
                item(8004L, "Рис басматі ТМ Інше", "40.00", false, "900 г"),
                item(8003L, "Рис басматі ТМ Галичина", "55.00", false, "1кг")
        ), 2);

        assertThat(offers).extracting(o -> o.candidate().externalId()).containsExactly(8002L, 8003L);
    }

    @Test
    @DisplayName("Old price is kept only when it is higher than the current price (promo)")
    void keepsOldPriceForPromo() {
        Product milk = Product.builder()
                .id(9L).name("Молоко 2.5%").packageSizeG(900)
                .priceUah(new BigDecimal("48.90")).displayUnit("мл").unitWeightG(1).build();

        List<OfferMatch> offers = matcher.matchOffers(milk, List.of(
                new SilpoProductCandidate(8101L, "Молоко 2,5% Галичина", new BigDecimal("55.99"), false, "870г", true, 5.0, new BigDecimal("69.99")),
                new SilpoProductCandidate(8102L, "Молоко 2,5% Ферма", new BigDecimal("74.99"), false, "840г", true, 5.0, new BigDecimal("74.99"))
        ), 5);

        assertThat(offers.get(0).oldPriceUah()).isEqualByComparingTo("69.99");
        assertThat(offers.get(1).oldPriceUah()).isNull();
    }

    @Test
    @DisplayName("Weighted produce: weighted items preferred, priced per 50 g step")
    void prefersWeightedForFreshProduce() {
        Product apples = Product.builder()
                .id(30L).name("Яблука Голден").packageSizeG(50)
                .priceUah(new BigDecimal("2.00")).displayUnit("г").unitWeightG(1).isWeighted(true).build();

        List<OfferMatch> offers = matcher.matchOffers(apples, List.of(
                item(9001L, "Яблука Голден фасовані в пакеті 1кг", "35.00", false, "1кг"),
                item(9003L, "Яблука Голден преміум вагові", "59.00", true, "100г"),
                item(9002L, "Яблука Голден вагові", "42.00", true, "100г")
        ), 5);

        assertThat(offers).extracting(o -> o.candidate().externalId()).containsExactly(9002L, 9003L);
        // 42.00 * 50 / 1000 = 2.10 per 50 g step
        assertThat(offers.get(0).priceUah()).isEqualByComparingTo("2.10");
        assertThat(offers.get(0).packageSizeG()).isEqualTo(50);
    }

    @Test
    @DisplayName("Fillet cut rule rejects drumsticks, mince, steaks and thigh fillet")
    void filletCutRule() {
        Product turkeyFillet = Product.builder()
                .id(2L).name("Філе індички охолоджене").packageSizeG(600)
                .priceUah(new BigDecimal("149.00")).displayUnit("г").unitWeightG(1).isWeighted(false).build();

        SilpoProductCandidate drumstick = item(9101L, "Гомілка індички охолоджена", "110.00", true, "100г");
        SilpoProductCandidate mince = item(9102L, "Фарш індички охолоджений 500г", "95.00", false, "500г");
        SilpoProductCandidate thighFillet = item(9103L, "Філе стегна індички охолоджене", "199.00", true, "100г");
        SilpoProductCandidate steak = item(9104L, "Стейк з філе індички 500г", "115.00", false, "500г");
        SilpoProductCandidate trueFillet = item(9105L, "Філе індички охолоджене вагове", "269.00", true, "100г");

        assertThat(matcher.matchOffers(turkeyFillet, List.of(drumstick, mince, thighFillet, steak, trueFillet), 5))
                .extracting(o -> o.candidate().externalId()).containsExactly(9105L);
        assertThat(matcher.matchOffers(turkeyFillet, List.of(drumstick, mince), 5)).isEmpty();
    }

    @Test
    @DisplayName("Multipack displayRatio: quantity x unit weight")
    void multipackRatio() {
        OptionalDouble g = matcher.parseDisplayRatioGrams("5*80г", 1);
        assertThat(g).hasValue(400.0);
        assertThat(matcher.parseDisplayRatioGrams("10 шт", 60)).hasValue(600.0);
    }

    @Test
    @DisplayName("Real-world mismatches: other meat, other fish, salted/stewed/smoked items are not offers")
    void rejectsRealWorldMismatches() {
        Product chicken = Product.builder()
                .id(1L).name("Куряче філе охолоджене").packageSizeG(700)
                .priceUah(new BigDecimal("139.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(chicken, List.of(
                item(1L, "Філе куряче «Епікур» охолоджене, малий лоток", "229.00", true, "100г"),
                item(2L, "Індиче філе охолоджене", "377.50", true, "100г"),
                item(3L, "Філе Прилуцький птахокомбінат куряче в/к в/ґ", "499.00", true, "100г")
        ), 5)).extracting(o -> o.candidate().externalId()).containsExactly(1L);

        Product salmon = Product.builder()
                .id(4L).name("Філе лосося охолоджене").packageSizeG(300)
                .priceUah(new BigDecimal("249.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(salmon, List.of(
                item(11L, "Філе куряче «Епікур» охолоджене, малий лоток", "229.00", true, "100г"),
                item(12L, "Лосось Norven, філе, порції, свіжоморожений", "759.00", false, "450г"),
                item(13L, "Сьомга Norven філе-шматок слабосолена", "269.25", false, "130г")
        ), 5)).extracting(o -> o.candidate().externalId()).containsExactly(12L);

        Product tuna = Product.builder()
                .id(37L).name("Тунець у власному соку").packageSizeG(160)
                .priceUah(new BigDecimal("120.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(tuna, List.of(
                item(21L, "М'ясо курей «Алан» у власному соку з/б", "199.00", false, "525г"),
                item(22L, "Тунець Сільпо смугастий у власному соку", "324.00", false, "240г")
        ), 5)).extracting(o -> o.candidate().externalId()).containsExactly(22L);

        Product broccoli = Product.builder()
                .id(21L).name("Броколі заморожена").packageSizeG(400)
                .priceUah(new BigDecimal("64.90")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(broccoli, List.of(
                item(51L, "Капуста броколі «Премія»® заморожена", "65.99", false, "400г"),
                item(52L, "Суміш овочева «Премія»® Мікс з Броколі заморожена", "67.99", false, "400г")
        ), 5)).extracting(o -> o.candidate().externalId()).containsExactly(51L);

        Product tomatoes = Product.builder()
                .id(22L).name("Помідори свіжі").packageSizeG(50).priceUah(new BigDecimal("6.00"))
                .unitWeightG(1).isWeighted(true).build();
        assertThat(matcher.matchOffers(tomatoes,
                List.of(item(31L, "Помідор слабосолений", "169.20", true, "100г")), 5)).isEmpty();

        Product beef = Product.builder()
                .id(3L).name("Яловичина нежирна (м'якоть)").packageSizeG(500)
                .priceUah(new BigDecimal("165.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(beef, List.of(
                item(41L, "Яловичина «Родинний смак» тушкована ж/б", "184.00", false, "525г"),
                item(42L, "Шинка «Глобино» соковита з яловичини к/в в/ґ", "99.90", true, "100г")
        ), 5)).isEmpty();
    }

    @Test
    @DisplayName("Real mismatches: frozen spinach for fresh, garlic spray for olive oil, ready beef dish")
    void rejectsFrozenSprayAndReadyDishes() {
        Product spinach = Product.builder().id(28L).name("Шпинат свіжий бебі").packageSizeG(125)
                .priceUah(new BigDecimal("45.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(spinach, List.of(
                item(3001L, "Шпинат «Премія»® різаний швидкозаморожений", "81.49", false, "400г")), 5)).isEmpty();

        Product oil = Product.builder().id(33L).name("Олія оливкова Extra Virgin").packageSizeG(500)
                .priceUah(new BigDecimal("320.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(oil, List.of(
                item(3101L, "Олія оливкова Creat Extra Virgin з часником в спреї", "300.00", false, "200г"),
                item(3102L, "Олія оливкова Olivari Extra Virgin", "364.00", false, "500г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(3102L);

        Product beef = Product.builder().id(3L).name("Яловичина нежирна (м'якоть)").packageSizeG(500)
                .priceUah(new BigDecimal("165.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(beef, List.of(
                item(3201L, "Яловичина М'ясторія по-бургундськи з тальятеле", "269.00", false, "350г")), 5)).isEmpty();

        // Заморожений продукт каталогу як і раніше приймає заморожені товари
        Product broccoli = Product.builder().id(21L).name("Броколі заморожена").packageSizeG(400)
                .priceUah(new BigDecimal("70.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(broccoli, List.of(
                item(3301L, "Капуста броколі Bauer заморожена", "89.00", false, "400г")), 5)).hasSize(1);
    }

    @Test
    @DisplayName("Tuna multipack priced twice the cheapest per kg is dropped; lavash is not whole-grain bread")
    void rejectsPriceOutliersAndLavashForBread() {
        Product tuna = Product.builder().id(37L).name("Тунець у власному соку").packageSizeG(185)
                .priceUah(new BigDecimal("249.75")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(tuna, List.of(
                item(3501L, "Тунець Сільпо смугастий у власному соку", "324.00", false, "240г"),
                item(3502L, "Тунець Rio Mare у власному соку", "414.00", false, "160г"),
                item(3503L, "Тунець Rio Mare у власному соку", "649.00", false, "240г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(3501L);

        Product bread = Product.builder().id(18L).name("Хліб цільнозерновий").packageSizeG(400)
                .priceUah(new BigDecimal("33.06")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(bread, List.of(
                item(3601L, "Лаваш Цар-Хліб з цільнозерновим борошном", "40.99", false, "230г"),
                item(3602L, "Хлібці Leksands цільнозернові житні", "119.00", false, "200г"),
                item(3603L, "Хліб Цар-Хліб Цей тост Цільнозерновий нарізаний", "38.84", false, "330г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(3603L);

        Product chicken = Product.builder().id(1L).name("Куряче філе охолоджене").packageSizeG(100)
                .priceUah(new BigDecimal("25.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(chicken, List.of(
                item(3801L, "Куряче філе гриль", "62.90", false, "100г"),
                item(3802L, "Куряче філе гриль сувід", "68.90", false, "100г"),
                item(3803L, "Куряче філе по-французьки", "64.90", false, "100г"),
                item(3804L, "Куряче філе", "26.68", false, "100г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(3804L);

        Product lavash = Product.builder().id(19L).name("Лаваш тонкий вірменський").packageSizeG(250)
                .priceUah(new BigDecimal("40.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(lavash, List.of(
                item(3701L, "Лаваш «Цар Хліб» «Вірменський»", "33.99", false, "210г")), 5)).hasSize(1);
    }

    @Test
    @DisplayName("Non-food items are rejected: hair conditioner 'with avocado' is not an avocado")
    void rejectsNonFoodItems() {
        Product avocado = Product.builder().id(32L).name("Авокадо Хасс").packageSizeG(200)
                .priceUah(new BigDecimal("45.00")).unitWeightG(200).build();
        assertThat(matcher.matchOffers(avocado, List.of(
                item(3401L, "Кондиціонер Byphasse для сухого волосся з авокадо", "199.00", false, "400мл"),
                item(3402L, "Маска для обличчя з авокадо", "89.00", false, "50мл"),
                item(3403L, "Крем для рук авокадо", "59.00", false, "75мл"),
                item(3404L, "Авокадо Хасс", "45.00", false, "200г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(3404L);

        assertThat(matcher.isNonFood("Шампунь з екстрактом авокадо")).isTrue();
        assertThat(matcher.isNonFood("Гель для душу кокос")).isTrue();
        assertThat(matcher.isNonFood("Мило рідке мигдаль")).isTrue();
        assertThat(matcher.isNonFood("Корм для котів з тунцем")).isTrue();
        // Харчові товари зі схожими словами лишаються
        assertThat(matcher.isNonFood("Сир маскарпоне Galbani 80%")).isFalse();
        assertThat(matcher.isNonFood("Сир крем-сир Philadelphia")).isFalse();
        assertThat(matcher.isNonFood("Хек Norven, філе без шкіри, свіжоморожений")).isFalse();
        assertThat(matcher.isNonFood("Йогурт кремовий ваніль")).isFalse();
    }

    @Test
    @DisplayName("Turkey fillet is not matched to chicken fillet: the head word is the species, not 'філе'")
    void turkeyRejectsChicken() {
        Product turkey = Product.builder().id(2L).name("Філе індички охолоджене").packageSizeG(600)
                .priceUah(new BigDecimal("137.40")).unitWeightG(1).build();
        List<OfferMatch> offers = matcher.matchOffers(turkey, List.of(
                item(4001L, "Філе куряче «Епікур» охолоджене, малий лоток", "229.00", true, "1кг"),
                item(4002L, "Філе куряче та індиче асорті", "89.00", false, "500г"),
                item(4003L, "Індиче філе охолоджене", "377.50", true, "1кг")), 5);
        assertThat(offers).extracting(m -> m.candidate().externalId()).containsExactly(4003L);

        assertThat(matcher.matchesSpecies("Філе індички", "Філе куряче охолоджене")).isFalse();
        assertThat(matcher.matchesSpecies("Куряче філе", "Індиче філе")).isFalse();
        assertThat(matcher.matchesSpecies("Куряче філе", "Філе курчати-бройлера")).isTrue();
        assertThat(matcher.matchesSpecies("Гречка", "Гречка ядриця")).isTrue();
    }

    @Test
    @DisplayName("Fresh sweet pepper rejects sterilized/pickled jars; canned beans keep the 'стерилізована' offer")
    void freshPepperRejectsPreserved() {
        Product pepper = Product.builder().id(27L).name("Перець солодкий").packageSizeG(50)
                .priceUah(new BigDecimal("10.95")).unitWeightG(1).isWeighted(true).build();
        assertThat(matcher.matchOffers(pepper, List.of(
                item(4101L, "Перець Верес солодкий стерилізований с/б", "116.00", false, "435г"),
                item(4102L, "Перець солодкий мариновані смужки", "79.00", false, "300г"),
                item(4103L, "Перець солодкий марінований", "79.00", false, "300г"),
                item(4104L, "Перець солодкий тушкований", "79.00", false, "300г"),
                item(4105L, "Перець солодкий капі", "259.00", true, "1кг")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(4105L);

        Product beans = Product.builder().id(36L).name("Квасоля червона консервована").packageSizeG(400)
                .priceUah(new BigDecimal("45.00")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(beans, List.of(
                item(4201L, "Квасоля WellDar червона натуральна стерилізована", "49.90", false, "400г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(4201L);
    }

    @Test
    @DisplayName("Fresh produce: offers above 1.8x the catalog price per kg are dropped (Помідор Наомі 348 vs 169 UAH/kg)")
    void freshProduceStricterPriceGuard() {
        Product tomatoes = Product.builder().id(22L).name("Помідори свіжі").packageSizeG(50)
                .priceUah(new BigDecimal("8.46")).unitWeightG(1).isWeighted(true).build();
        // каталог 169.2 ₴/кг: «Наомі» 348 ₴/кг = 2.06x, відсікається, хоча ×4 і навіть ×2.5 його пропустили б
        assertThat(matcher.matchOffers(tomatoes, List.of(
                item(4301L, "Помідор Наомі", "174.00", false, "500г")), 5)).isEmpty();
        assertThat(matcher.matchOffers(tomatoes, List.of(
                item(4301L, "Помідор Наомі", "174.00", false, "500г"),
                item(4302L, "Помідор рожевий ваговий", "189.00", true, "1кг")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(4302L);

        // Фасований продукт каталогу (не ваговий) тримається звичайного порогу ×4
        Product turkey = Product.builder().id(2L).name("Філе індички охолоджене").packageSizeG(600)
                .priceUah(new BigDecimal("137.40")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(turkey, List.of(
                item(4003L, "Індиче філе охолоджене", "377.50", true, "1кг")), 5)).hasSize(1);
    }

    @Test
    @DisplayName("Synonyms: «Помідори свіжі» matches weighted «Томат …», but not tomato paste / juice / salted")
    void tomatoSynonym() {
        Product tomatoes = Product.builder().id(22L).name("Помідори свіжі").packageSizeG(50)
                .priceUah(new BigDecimal("8.46")).unitWeightG(1).isWeighted(true).build();
        assertThat(matcher.matchOffers(tomatoes, List.of(
                item(4401L, "Томат Іспанія червоний", "199.00", true, "100г"),
                item(4402L, "Томат рожевий", "229.00", true, "100г"),
                item(4403L, "Томат Rebellion", "259.00", true, "100г"),
                item(4404L, "Паста томатна «Повна Чаша»", "59.00", false, "250г"),
                item(4405L, "Сік томатний «Сандора»", "69.00", false, "950мл"),
                item(4406L, "Помідор слабосолений", "169.15", true, "100г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(4401L, 4402L, 4403L);

        Product cabbage = Product.builder().id(26L).name("Капуста білокачанна").packageSizeG(50)
                .priceUah(new BigDecimal("0.90")).unitWeightG(1).isWeighted(true).build();
        assertThat(matcher.matchOffers(cabbage, List.of(
                item(4501L, "Капуста білоголова", "17.99", true, "100г"),
                item(4502L, "Капуста пекінська", "24.99", true, "100г")), 5))
                .extracting(m -> m.candidate().externalId()).containsExactly(4501L);

        Product bread = Product.builder().id(18L).name("Хліб цільнозерновий").packageSizeG(400)
                .priceUah(new BigDecimal("33.06")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(bread, List.of(
                item(4601L, "Хліб Нове Діло Повнозерновий", "48.60", false, "400г")), 5)).hasSize(1);
    }

    @Test
    @DisplayName("displayRatio «шт»: size = products.piece_weight_g, guarded by 1.8x catalog price per kg")
    void pieceOffersUsePieceWeight() {
        Product avocado = Product.builder().id(32L).name("Авокадо Хасс").packageSizeG(200)
                .priceUah(new BigDecimal("51.49")).unitWeightG(1).pieceWeightG(200).build();
        List<OfferMatch> offers = matcher.matchOffers(avocado, List.of(
                item(4701L, "Авокадо Хасс стиглий", "51.49", false, "шт"),
                // 169 ₴/шт = 845 ₴/кг при 257 ₴/кг каталогу: понад ×1,8 для штучної оцінки
                item(4702L, "Авокадо SanLucar", "169.00", false, "шт")), 5);
        assertThat(offers).extracting(m -> m.candidate().externalId()).containsExactly(4701L);
        assertThat(offers.get(0).packageSizeG()).isEqualTo(200);
        assertThat(offers.get(0).priceUah()).isEqualByComparingTo("51.49");

        // Без ваги штуки товар «шт» пропускається, як і раніше
        Product noPieceWeight = Product.builder().id(32L).name("Авокадо Хасс").packageSizeG(200)
                .priceUah(new BigDecimal("51.49")).unitWeightG(1).build();
        assertThat(matcher.matchOffers(noPieceWeight, List.of(
                item(4701L, "Авокадо Хасс стиглий", "51.49", false, "шт")), 5)).isEmpty();

        assertThat(matcher.parseDisplayRatioGrams("шт", 200)).hasValue(200.0);
        assertThat(matcher.parseDisplayRatioGrams("шт", null)).isEmpty();
    }

    private static SilpoProductCandidate promo(long id, String title, String price, String oldPrice, String ratio) {
        return new SilpoProductCandidate(id, title, new BigDecimal(price), false, ratio, true, 10.0,
                oldPrice == null ? null : new BigDecimal(oldPrice), null, true);
    }

    @Test
    @DisplayName("Dairy: a promo 1 kg yogurt bucket no longer drops regular cups; other fat levels and flavors stay out")
    void yogurtCupsAndBucketBothReachTheSolver() {
        Product yogurt = Product.builder().id(8L).name("Йогурт грецький 2%").packageSizeG(350)
                .priceUah(new BigDecimal("45.15")).unitWeightG(1).build();
        List<OfferMatch> offers = matcher.matchOffers(yogurt, List.of(
                promo(5001L, "Йогурт Lekker по-грецьки білий натуральний 3%", "99.90", "179.00", "1кг"),
                promo(5002L, "Йогурт Lekker По-грецьки білий 3% стакан", "47.99", "74.99", "230г"),
                promo(5003L, "Йогурт Lactel Грецький стиль вершковий 7%, стакан", "45.99", "51.49", "230г"),
                promo(5004L, "Йогурт Lekker з бананом та полуницею по-грецьки 3%", "57.99", "97.49", "230г"),
                promo(5005L, "Йогурт «Молокія» білий по-грецьки густий 8%, стакан", "59.99", null, "300г")), 5);

        // Раніше: лише відро (стакан 208,65 ₴/кг > 1,8 × 99,90). Тепер опора: медіана регулярних цін за кг
        assertThat(offers).extracting(OfferMatch::packageSizeG).containsExactly(1000, 230);
        assertThat(offers).extracting(m -> m.candidate().externalId()).containsExactly(5001L, 5002L);
    }

    @Test
    @DisplayName("Dairy: milk keeps one offer per size group (500 ml is not pushed out by five 870 ml bottles), at most 8")
    void milkKeepsSmallBottleNextToLargeOnes() {
        Product milk = Product.builder().id(9L).name("Молоко 2.5%").packageSizeG(900)
                .priceUah(new BigDecimal("52.75")).unitWeightG(1).build();
        List<OfferMatch> offers = matcher.matchOffers(milk, List.of(
                promo(5101L, "Молоко пастеризоване Молокія 2,5% пляшка", "59.99", "75.99", "870г"),
                promo(5102L, "Молоко «Галичина» «Українське» 2,5%", "61.99", "69.99", "870г"),
                promo(5103L, "Молоко ПростоНаше пряжене 2,5% пляшка", "62.99", "76.49", "870г"),
                promo(5104L, "Молоко пастеризоване Селянське мікрофільтроване 2,5%", "65.99", null, "850г"),
                promo(5105L, "Молоко ультрапастеризоване Молокія Ультра 2,5%", "72.49", null, "900г"),
                promo(5106L, "Молоко ультрапастеризоване «Селянське» 2,5%", "49.99", null, "500г"),
                promo(5107L, "Молоко ультрапастеризоване «Слов'яночка» 1%", "55.99", null, "1000г")), 5);

        assertThat(offers).extracting(OfferMatch::packageSizeG).contains(500, 870);
        assertThat(offers).hasSizeLessThanOrEqualTo(SilpoPriceMatcher.DAIRY_OFFER_CAP);
        // 1 % при 2,5 % у продукту: інша жирність (понад ±1 п. п.), хоч і найдешевше за кг
        assertThat(offers).extracting(m -> m.candidate().externalId()).doesNotContain(5107L);
        assertThat(offers).hasSize(6);
    }

    @Test
    @DisplayName("Non-dairy keeps the old rule: x1.8 from the cheapest offer, top 5")
    void nonDairyStillAnchoredToTheCheapestOffer() {
        Product buckwheat = Product.builder().id(13L).name("Крупа гречана ядриця").packageSizeG(1000)
                .priceUah(new BigDecimal("42.90")).unitWeightG(1).build();
        List<OfferMatch> offers = matcher.matchOffers(buckwheat, List.of(
                promo(5201L, "Крупа гречана ядриця акція", "40.00", "90.00", "1кг"),
                promo(5202L, "Крупа гречана ядриця Х", "80.00", null, "1кг")), 5);
        // 80 ₴/кг > 1,8 × 40 ₴/кг: відкинуто, як і раніше
        assertThat(offers).extracting(m -> m.candidate().externalId()).containsExactly(5201L);
        assertThat(SilpoPriceMatcher.dairySizeGroup(250)).isEqualTo(0);
        assertThat(SilpoPriceMatcher.dairySizeGroup(500)).isEqualTo(1);
        assertThat(SilpoPriceMatcher.dairySizeGroup(870)).isEqualTo(2);
        assertThat(SilpoPriceMatcher.fatPercent("Молоко 2,5% пляшка")).hasValue(2.5);
    }

    @Test
    @DisplayName("Fresh tomatoes and cucumbers: queries «Томат» / «Огірок» find the fresh weighted items, not pickles")
    void freshTomatoAndCucumberQueries() {
        // Відповіді Сільпо (Одеса, 2026-12-15) на запити «Томат» і «Огірок», скорочено
        Product tomatoes = Product.builder()
                .id(22L).name("Помідори свіжі").silpoSearchQuery("Томат").packageSizeG(50)
                .priceUah(new BigDecimal("8.46")).unitWeightG(1).isWeighted(true).build();
        assertThat(matcher.matchOffers(tomatoes, List.of(
                item(67736L, "Томат сливка", "199", true, "100г"),
                item(32589L, "Томат", "154", true, "100г"),
                item(890253L, "Томати Хуторок мариновані", "159", false, "680г"),
                item(980513L, "Томати Le Squisivoglie в'ялені зі спеціями", "134", false, "140г")
        ), 5)).extracting(o -> o.candidate().externalId()).first().isEqualTo(32589L);

        Product cucumbers = Product.builder()
                .id(23L).name("Огірки свіжі").silpoSearchQuery("Огірок").packageSizeG(50)
                .priceUah(new BigDecimal("8.20")).unitWeightG(1).isWeighted(true).build();
        List<OfferMatch> cucumberOffers = matcher.matchOffers(cucumbers, List.of(
                item(32547L, "Огірок", "164", true, "100г"),
                item(417122L, "Огірок український", "199", true, "100г"),
                item(412303L, "Огірок солоний", "281.36", true, "100г"),
                item(302975L, "Огірки «Премія»® мариновані пастеризовані", "134", false, "680г")
        ), 5);
        assertThat(cucumberOffers).extracting(o -> o.candidate().externalId()).first().isEqualTo(32547L);
        assertThat(cucumberOffers).extracting(o -> o.candidate().externalId()).doesNotContain(412303L, 302975L);
    }
}

package com.dietoptimizer.price.silpo;

import com.dietoptimizer.model.Product;
import com.dietoptimizer.price.silpo.SilpoPriceMatcher.PriceMatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SilpoPriceMatcherTest {

    private final SilpoPriceMatcher matcher = new SilpoPriceMatcher();

    @Test
    @DisplayName("weighted=true scales price per 1000g proportionally to product.packageSizeG")
    void weightedProductScalesFromPerKg() {
        Product tomatoes = Product.builder()
                .id(22L)
                .name("Помідори свіжі")
                .packageSizeG(150)
                .priceUah(new BigDecimal("20.97"))
                .unitWeightG(1)
                .build();

        SilpoProductCandidate candidate = new SilpoProductCandidate(
                1001L, "Томат свіжий ваговий", new BigDecimal("119.90"),
                true, "100г", true, 25.0
        );

        Optional<PriceMatch> match = matcher.matchBestCandidate(tomatoes, List.of(candidate));

        assertThat(match).isPresent();
        // 119.90 * 150 / 1000 = 17.985 -> 17.99
        assertThat(match.get().scaledPriceUah()).isEqualByComparingTo("17.99");
    }

    @Test
    @DisplayName("displayRatio in grams, kilograms, liters, and milliliters scales to packageSizeG")
    void displayRatioUnitsScaling() {
        Product buckwheat = Product.builder()
                .id(13L).name("Крупа гречана ядриця").packageSizeG(1000)
                .priceUah(new BigDecimal("42.90")).unitWeightG(1).build();
        SilpoProductCandidate buckwheat900g = new SilpoProductCandidate(
                2001L, "Крупа гречана ядриця", new BigDecimal("45.00"),
                false, "900г", true, 12.0
        );
        // 45.00 * 1000 / 900 = 50.00
        assertThat(matcher.calculateScaledPrice(buckwheat, buckwheat900g))
                .isEqualByComparingTo("50.00");

        Product rice = Product.builder()
                .id(15L).name("Рис басматі").packageSizeG(500)
                .priceUah(new BigDecimal("40.00")).unitWeightG(1).build();
        SilpoProductCandidate rice1kg = new SilpoProductCandidate(
                2002L, "Рис басматі", new BigDecimal("84.00"),
                false, "1кг", true, 5.0
        );
        // 84.00 * 500 / 1000 = 42.00
        assertThat(matcher.calculateScaledPrice(rice, rice1kg))
                .isEqualByComparingTo("42.00");

        Product milk = Product.builder()
                .id(9L).name("Молоко 2.5%").packageSizeG(900)
                .priceUah(new BigDecimal("48.90")).displayUnit("мл").unitWeightG(1).build();
        SilpoProductCandidate milk09l = new SilpoProductCandidate(
                2003L, "Молоко пастеризоване 2,5%", new BigDecimal("52.50"),
                false, "0.9л", true, 10.0
        );
        // 52.50 * 900 / 900 = 52.50
        assertThat(matcher.calculateScaledPrice(milk, milk09l))
                .isEqualByComparingTo("52.50");

        SilpoProductCandidate milk1lComma = new SilpoProductCandidate(
                2004L, "Молоко 2,5%", new BigDecimal("60.00"),
                false, "1,0 л", true, 10.0
        );
        // 60.00 * 900 / 1000 = 54.00
        assertThat(matcher.calculateScaledPrice(milk, milk1lComma))
                .isEqualByComparingTo("54.00");

        Product oil = Product.builder()
                .id(33L).name("Олія оливкова").packageSizeG(250)
                .priceUah(new BigDecimal("169.00")).displayUnit("мл").unitWeightG(1).build();
        SilpoProductCandidate oil500ml = new SilpoProductCandidate(
                2005L, "Олія оливкова Extra Virgin", new BigDecimal("350.00"),
                false, "500 мл", true, 4.0
        );
        // 350.00 * 250 / 500 = 175.00
        assertThat(matcher.calculateScaledPrice(oil, oil500ml))
                .isEqualByComparingTo("175.00");
    }

    @Test
    @DisplayName("displayRatio in шт uses product.unitWeightG for piece-based products like eggs")
    void displayRatioPiecesUsesUnitWeightG() {
        Product eggs = Product.builder()
                .id(6L)
                .name("Яйця курячі С1 (10 шт)")
                .packageSizeG(600)
                .priceUah(new BigDecimal("64.90"))
                .displayUnit("шт")
                .unitWeightG(60)
                .build();

        SilpoProductCandidate pack10 = new SilpoProductCandidate(
                3001L, "Яйця курячі С1", new BigDecimal("72.40"),
                false, "10 шт", true, 30.0
        );
        // 10 * 60 = 600g -> 72.40 * 600 / 600 = 72.40
        assertThat(matcher.calculateScaledPrice(eggs, pack10)).isEqualByComparingTo("72.40");

        SilpoProductCandidate pack6 = new SilpoProductCandidate(
                3002L, "Яйця курячі С1", new BigDecimal("48.00"),
                false, "6 шт", true, 15.0
        );
        // 6 * 60 = 360g -> 48.00 * 600 / 360 = 80.00
        assertThat(matcher.calculateScaledPrice(eggs, pack6)).isEqualByComparingTo("80.00");
    }

    @Test
    @DisplayName("Unparseable displayRatio or 1 шт with default unitWeightG=1 falls back to raw price")
    void unparseableDisplayRatioFallsBackToRawPrice() {
        Product avocado = Product.builder()
                .id(32L).name("Авокадо Хасс").packageSizeG(200)
                .priceUah(new BigDecimal("79.90")).displayUnit("г").unitWeightG(1).build();

        SilpoProductCandidate pieceCandidate = new SilpoProductCandidate(
                4001L, "Авокадо Хасс", new BigDecimal("89.90"),
                false, "1 шт", true, 8.0
        );
        assertThat(matcher.calculateScaledPrice(avocado, pieceCandidate)).isEqualByComparingTo("89.90");

        SilpoProductCandidate noRatio = new SilpoProductCandidate(
                4002L, "Авокадо Хасс", new BigDecimal("85.50"),
                false, null, true, 8.0
        );
        assertThat(matcher.calculateScaledPrice(avocado, noRatio)).isEqualByComparingTo("85.50");
    }

    @Test
    @DisplayName("Skips unavailable or zero-stock candidates and picks most relevant available match")
    void filtersUnavailableAndPicksBestRelevance() {
        Product chicken = Product.builder()
                .id(1L).name("Куряче філе охолоджене").packageSizeG(700)
                .priceUah(new BigDecimal("139.00")).unitWeightG(1).build();

        SilpoProductCandidate outOfStock = new SilpoProductCandidate(
                5001L, "Куряче філе охолоджене", new BigDecimal("180.00"),
                true, "100г", false, 0.0
        );
        SilpoProductCandidate zeroStock = new SilpoProductCandidate(
                5002L, "Куряче філе охолоджене", new BigDecimal("185.00"),
                true, "100г", true, 0.0
        );
        SilpoProductCandidate unrelated = new SilpoProductCandidate(
                5003L, "Соус до курки теріякі", new BigDecimal("75.00"),
                false, "250г", true, 10.0
        );
        SilpoProductCandidate goodMatch = new SilpoProductCandidate(
                5004L, "Філе куряче охолоджене", new BigDecimal("210.00"),
                true, "100г", true, 15.0
        );

        Optional<PriceMatch> match = matcher.matchBestCandidate(
                chicken, List.of(outOfStock, zeroStock, unrelated, goodMatch)
        );

        assertThat(match).isPresent();
        assertThat(match.get().candidate().externalId()).isEqualTo(5004L);
        // 210.00 * 700 / 1000 = 147.00
        assertThat(match.get().scaledPriceUah()).isEqualByComparingTo("147.00");
    }

    @Test
    @DisplayName("Sanity-guard skips updates deviating more than 4x from existing price")
    void sanityGuardRejectsExtremeDeviation() {
        Product oats = Product.builder()
                .id(14L).name("Вівсяні пластівці").packageSizeG(800)
                .priceUah(new BigDecimal("40.00")).unitWeightG(1).build();

        // 5x higher -> 200.00 UAH > 40.00 * 4 (160.00) -> skipped
        SilpoProductCandidate wayTooExpensive = new SilpoProductCandidate(
                6001L, "Вівсяні пластівці преміум органік", new BigDecimal("200.00"),
                false, "800г", true, 5.0
        );
        assertThat(matcher.matchBestCandidate(oats, List.of(wayTooExpensive))).isEmpty();

        // 5x lower -> 8.00 UAH < 40.00 / 4 (10.00) -> skipped
        SilpoProductCandidate wayTooCheap = new SilpoProductCandidate(
                6002L, "Вівсяні пластівці", new BigDecimal("8.00"),
                false, "800г", true, 5.0
        );
        assertThat(matcher.matchBestCandidate(oats, List.of(wayTooCheap))).isEmpty();

        // 3.5x -> 140.00 UAH -> accepted
        SilpoProductCandidate withinGuard = new SilpoProductCandidate(
                6003L, "Вівсяні пластівці", new BigDecimal("140.00"),
                false, "800г", true, 5.0
        );
        assertThat(matcher.matchBestCandidate(oats, List.of(withinGuard)))
                .isPresent()
                .get()
                .extracting(PriceMatch::scaledPriceUah)
                .isEqualTo(new BigDecimal("140.00"));
    }

    @Test
    @DisplayName("Stop-word filter rejects dried bananas, sauerkraut, breaded hake unless root is in product name")
    void stopWordFilterRejectsProcessedModifiersUnlessRequested() {
        Product bananas = Product.builder()
                .id(29L).name("Банани").silpoSearchQuery("Банан").packageSizeG(150)
                .priceUah(new BigDecimal("10.49")).unitWeightG(1).build();

        SilpoProductCandidate driedBananas = new SilpoProductCandidate(
                7001L, "Банани сушені 150г", new BigDecimal("9.50"),
                false, "150г", true, 20.0
        );
        SilpoProductCandidate freshBananas = new SilpoProductCandidate(
                7002L, "Банан ваговий", new BigDecimal("69.90"),
                true, "100г", true, 30.0
        );
        Optional<PriceMatch> bananaMatch = matcher.matchBestCandidate(bananas, List.of(driedBananas, freshBananas));
        assertThat(bananaMatch).isPresent();
        assertThat(bananaMatch.get().candidate().externalId()).isEqualTo(7002L);

        Product cabbage = Product.builder()
                .id(26L).name("Капуста білокачанна").silpoSearchQuery("Капуста білокачанна свіжа").packageSizeG(200)
                .priceUah(new BigDecimal("5.78")).unitWeightG(1).build();

        SilpoProductCandidate sauerkraut = new SilpoProductCandidate(
                7003L, "Капуста квашена з морквою 500г", new BigDecimal("12.00"),
                false, "500г", true, 15.0
        );
        SilpoProductCandidate freshCabbage = new SilpoProductCandidate(
                7004L, "Капуста білокачанна свіжа", new BigDecimal("29.00"),
                true, "100г", true, 40.0
        );
        Optional<PriceMatch> cabbageMatch = matcher.matchBestCandidate(cabbage, List.of(sauerkraut, freshCabbage));
        assertThat(cabbageMatch).isPresent();
        assertThat(cabbageMatch.get().candidate().externalId()).isEqualTo(7004L);

        // If our own product IS sauerkraut, "квашен" must be allowed
        Product sauerkrautProduct = Product.builder()
                .id(99L).name("Капуста квашена").packageSizeG(500)
                .priceUah(new BigDecimal("35.00")).unitWeightG(1).build();
        assertThat(matcher.matchBestCandidate(sauerkrautProduct, List.of(sauerkraut))).isPresent();

        Product hake = Product.builder()
                .id(5L).name("Філе хека заморожене").silpoSearchQuery("Хек філе").packageSizeG(500)
                .priceUah(new BigDecimal("119.00")).unitWeightG(1).build();

        SilpoProductCandidate breadedHake = new SilpoProductCandidate(
                7005L, "Філе хека в паніровці заморожене 500г", new BigDecimal("99.00"),
                false, "500г", true, 10.0
        );
        SilpoProductCandidate plainHake = new SilpoProductCandidate(
                7006L, "Філе хека свіжоморожене 500г", new BigDecimal("129.00"),
                false, "500г", true, 10.0
        );
        Optional<PriceMatch> hakeMatch = matcher.matchBestCandidate(hake, List.of(breadedHake, plainHake));
        assertThat(hakeMatch).isPresent();
        assertThat(hakeMatch.get().candidate().externalId()).isEqualTo(7006L);

        // Sweet pepper & canned beans keep their own roots ("солодк", "консерв")
        Product sweetPepper = Product.builder()
                .id(27L).name("Перець солодкий").packageSizeG(150)
                .priceUah(new BigDecimal("23.97")).unitWeightG(1).build();
        SilpoProductCandidate pepperCandidate = new SilpoProductCandidate(
                7007L, "Перець солодкий червоний ваговий", new BigDecimal("159.00"),
                true, "100г", true, 10.0
        );
        assertThat(matcher.matchBestCandidate(sweetPepper, List.of(pepperCandidate))).isPresent();
    }

    @Test
    @DisplayName("Selects cheapest promotional brand after normalizing price per 100g/100ml")
    void selectsCheapestPromotionalBrandByScaledPrice() {
        Product milk = Product.builder()
                .id(9L).name("Молоко 2.5%").packageSizeG(900)
                .priceUah(new BigDecimal("48.90")).displayUnit("мл").unitWeightG(1).build();

        SilpoProductCandidate regularBrandB = new SilpoProductCandidate(
                8001L, "Молоко пастеризоване 2.5% ТМ Ферма", new BigDecimal("60.00"),
                false, "900мл", true, 20.0
        );
        SilpoProductCandidate promoBrandA = new SilpoProductCandidate(
                8002L, "Молоко пастеризоване 2.5% ТМ Яготинське", new BigDecimal("40.00"),
                false, "0.9л", true, 15.0
        );
        SilpoProductCandidate biggerPack = new SilpoProductCandidate(
                8003L, "Молоко пастеризоване 2.5% ТМ Галичина", new BigDecimal("55.00"),
                false, "1л", true, 12.0
        );
        // Scaled to 900ml: Brand B = 60.00, Bigger pack = 49.50, Promo Brand A = 40.00 -> Promo Brand A wins
        Optional<PriceMatch> match = matcher.matchBestCandidate(milk, List.of(regularBrandB, biggerPack, promoBrandA));

        assertThat(match).isPresent();
        assertThat(match.get().candidate().externalId()).isEqualTo(8002L);
        assertThat(match.get().scaledPriceUah()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("Prioritizes weighted=true candidates when product.isWeighted() is true, scaling to 50g step")
    void prioritizesWeightedTrueForFreshProduce() {
        Product apples = Product.builder()
                .id(30L).name("Яблука Голден").packageSizeG(50)
                .priceUah(new BigDecimal("2.00")).displayUnit("г").unitWeightG(1).isWeighted(true).build();

        SilpoProductCandidate packagedCheaper = new SilpoProductCandidate(
                9001L, "Яблука Голден фасовані в пакеті 1кг", new BigDecimal("35.00"),
                false, "1кг", true, 10.0
        );
        SilpoProductCandidate freshWeighted = new SilpoProductCandidate(
                9002L, "Яблука Голден вагові", new BigDecimal("42.00"),
                true, "100г", true, 50.0
        );
        SilpoProductCandidate freshWeightedExpensive = new SilpoProductCandidate(
                9003L, "Яблука Голден преміум вагові", new BigDecimal("59.00"),
                true, "100г", true, 20.0
        );

        Optional<PriceMatch> match = matcher.matchBestCandidate(
                apples, List.of(packagedCheaper, freshWeightedExpensive, freshWeighted)
        );

        assertThat(match).isPresent();
        assertThat(match.get().candidate().externalId()).isEqualTo(9002L);
        // 42.00 * 50 / 1000 = 2.10 per 50g step
        assertThat(match.get().scaledPriceUah()).isEqualByComparingTo("2.10");

        // When product.isWeighted() is false, cheapest candidate wins even if non-weighted
        Product packagedProduct = Product.builder()
                .id(30L).name("Яблука Голден").packageSizeG(50)
                .priceUah(new BigDecimal("2.00")).displayUnit("г").unitWeightG(1).isWeighted(false).build();
        Optional<PriceMatch> nonWeightedMatch = matcher.matchBestCandidate(
                packagedProduct, List.of(packagedCheaper, freshWeighted)
        );
        assertThat(nonWeightedMatch).isPresent();
        assertThat(nonWeightedMatch.get().candidate().externalId()).isEqualTo(9001L);
    }

    @Test
    @DisplayName("Fillet cut rule rejects turkey drumsticks, mince, steaks, and thigh fillet even if cheaper")
    void filletCutRuleRejectsNonFilletCutsAndOffal() {
        Product turkeyFillet = Product.builder()
                .id(2L).name("Філе індички охолоджене").packageSizeG(600)
                .priceUah(new BigDecimal("149.00")).displayUnit("г").unitWeightG(1).isWeighted(false).build();

        SilpoProductCandidate drumstick = new SilpoProductCandidate(
                9101L, "Гомілка індички охолоджена", new BigDecimal("110.00"),
                true, "100г", true, 30.0
        );
        SilpoProductCandidate mince = new SilpoProductCandidate(
                9102L, "Фарш індички охолоджений 500г", new BigDecimal("95.00"),
                false, "500г", true, 20.0
        );
        SilpoProductCandidate thighFillet = new SilpoProductCandidate(
                9103L, "Філе стегна індички охолоджене", new BigDecimal("199.00"),
                true, "100г", true, 15.0
        );
        SilpoProductCandidate steak = new SilpoProductCandidate(
                9104L, "Стейк з філе індички 500г", new BigDecimal("115.00"),
                false, "500г", true, 10.0
        );
        SilpoProductCandidate trueFillet = new SilpoProductCandidate(
                9105L, "Філе індички охолоджене вагове", new BigDecimal("269.00"),
                true, "100г", true, 18.0
        );

        Optional<PriceMatch> match = matcher.matchBestCandidate(
                turkeyFillet, List.of(drumstick, mince, thighFillet, steak, trueFillet)
        );

        assertThat(match).isPresent();
        assertThat(match.get().candidate().externalId()).isEqualTo(9105L);
        // 269.00 * 600 / 1000 = 161.40
        assertThat(match.get().scaledPriceUah()).isEqualByComparingTo("161.40");

        // If only drumstick/mince exist, must return empty instead of matching wrong cut
        assertThat(matcher.matchBestCandidate(turkeyFillet, List.of(drumstick, mince))).isEmpty();
    }
}

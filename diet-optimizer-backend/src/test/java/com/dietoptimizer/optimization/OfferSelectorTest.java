package com.dietoptimizer.optimization;

import com.dietoptimizer.model.enums.ShelfLifeCategory;
import com.dietoptimizer.optimization.DietOptimizationInput.OfferData;
import com.dietoptimizer.optimization.OfferSelector.Pick;
import com.dietoptimizer.optimization.OfferSelector.Selection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OfferSelectorTest {

    private static OfferData offer(long id, int size, String price) {
        return new OfferData(id, 1L, "Offer " + id, size, new BigDecimal(price), null, false, false, false);
    }

    private static OfferData offer(long id, int size, String price, int stock) {
        return new OfferData(id, 1L, "Offer " + id, size, new BigDecimal(price), null, false, false, false, stock);
    }

    @Test
    @DisplayName("Deficit 0 -> nothing to buy")
    void zeroDeficit() {
        Selection s = OfferSelector.selectCheapest(0, List.of(offer(1, 1000, "70")), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).isEmpty();
        assertThat(s.costUah()).isEqualByComparingTo("0");
        assertThat(s.leftoverG()).isZero();
    }

    @Test
    @DisplayName("Single offer -> ceil(deficit / size) packages")
    void singleOffer() {
        Selection s = OfferSelector.selectCheapest(1750, List.of(offer(1, 1000, "70")), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).extracting(Pick::packages).containsExactly(2);
        assertThat(s.purchasedG()).isEqualTo(2000);
        assertThat(s.leftoverG()).isEqualTo(250);
        assertThat(s.costUah()).isEqualByComparingTo("140.00");
    }

    @Test
    @DisplayName("Same criterion as the solver: 1750 g -> 2 x 875 g, not the cheapest per kg")
    void bestCombination() {
        Selection s = OfferSelector.selectCheapest(1750, List.of(
                offer(101, 800, "52"), offer(102, 875, "60"), offer(103, 1000, "70")), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).hasSize(1);
        assertThat(s.picks().get(0).offer().offerId()).isEqualTo(102L);
        assertThat(s.picks().get(0).packages()).isEqualTo(2);
        assertThat(s.costUah()).isEqualByComparingTo("120.00");
        assertThat(s.leftoverG()).isZero();
    }

    @Test
    @DisplayName("Second brand only when it saves more than ~4 UAH")
    void extraOfferPenalty() {
        Selection big = OfferSelector.selectCheapest(1750, List.of(
                offer(201, 1000, "70"), offer(202, 750, "50")), ShelfLifeCategory.LONG, "г");
        assertThat(big.picks()).extracting(p -> p.offer().offerId()).containsExactlyInAnyOrder(201L, 202L);
        assertThat(big.costUah()).isEqualByComparingTo("120.00");

        Selection small = OfferSelector.selectCheapest(1750, List.of(
                offer(301, 1000, "70"), offer(302, 750, "67.50")), ShelfLifeCategory.LONG, "г");
        assertThat(small.picks()).extracting(p -> p.offer().offerId()).containsExactly(301L);
        assertThat(small.packages()).isEqualTo(2);
    }

    @Test
    @DisplayName("Leftover penalty: for SHORT products a cheaper but much larger pack loses")
    void wastePenaltyForPerishables() {
        // need 500 g: 1 kg for 60 UAH (500 g leftover worth 30 UAH) vs 500 g for 40 UAH
        Selection s = OfferSelector.selectCheapest(500, List.of(
                offer(1, 1000, "60"), offer(2, 500, "40")), ShelfLifeCategory.SHORT, "г");
        assertThat(s.picks()).extracting(p -> p.offer().offerId()).containsExactly(2L);
        // the same for a LONG product: the 1 kg pack is cheaper per gram and waste is only 5 %
        Selection l = OfferSelector.selectCheapest(500, List.of(
                offer(1, 1000, "41"), offer(2, 500, "40")), ShelfLifeCategory.LONG, "г");
        assertThat(l.picks()).extracting(p -> p.offer().offerId()).containsExactly(2L);
        Selection l2 = OfferSelector.selectCheapest(500, List.of(
                offer(1, 1000, "40.50"), offer(2, 500, "40")), ShelfLifeCategory.LONG, "г");
        assertThat(l2.costUah()).isEqualByComparingTo("40.00");
    }

    @Test
    @DisplayName("Equal score -> less leftover wins")
    void tieBreakLessLeftover() {
        // 400 g: 1 x 500 g for 30 vs 1 x 400 g for 30; LONG waste of 100 g makes 500 g worse anyway,
        // but with zero-priced waste the tie-break still prefers the exact pack
        Selection s = OfferSelector.selectCheapest(400, List.of(
                offer(1, 500, "30"), offer(2, 400, "30")), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).extracting(p -> p.offer().offerId()).containsExactly(2L);
        assertThat(s.leftoverG()).isZero();
    }

    @Test
    @DisplayName("Stock limits packages: only 1 x 875 g in stock -> 800 g + 1000 g instead of 2 x 875 g")
    void respectsStock() {
        Selection s = OfferSelector.selectCheapest(1750, List.of(
                offer(101, 800, "52"), offer(102, 875, "60", 1), offer(103, 1000, "70")), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).allMatch(p -> p.offer().maxPackages() == null || p.packages() <= p.offer().maxPackages());
        assertThat(s.picks()).extracting(p -> p.offer().offerId()).containsExactlyInAnyOrder(101L, 103L);
        assertThat(s.costUah()).isEqualByComparingTo("122.00");
        assertThat(s.leftoverG()).isEqualTo(50);
    }

    @Test
    @DisplayName("Stock limit with several packages: 3 in stock -> 3 of the cheapest, the rest from another offer")
    void respectsStockCount() {
        // 2000 g: 5 x 400 g по 20 ₴ = 100 ₴ найдешевше, але є лише 3 -> 3 x 400 + 1 x 800 (45 ₴) = 105 ₴
        Selection s = OfferSelector.selectCheapest(2000, List.of(
                offer(1, 400, "20", 3), offer(2, 800, "45")), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).extracting(Pick::packages).containsExactlyInAnyOrder(3, 1);
        assertThat(s.costUah()).isEqualByComparingTo("105.00");
        assertThat(s.purchasedG()).isEqualTo(2000);
    }

    @Test
    @DisplayName("Fixed menu and not enough stock in total -> buys above stock rather than failing")
    void notEnoughStockRelaxes() {
        Selection s = OfferSelector.selectCheapest(1750, List.of(offer(1, 1000, "70", 1)), ShelfLifeCategory.LONG, "г");
        assertThat(s.picks()).extracting(Pick::packages).containsExactly(2);
        assertThat(s.costUah()).isEqualByComparingTo("140.00");
    }
}

package com.dietoptimizer.android.ui.screens

import com.dietoptimizer.android.data.remote.ShelfLifeCategory
import com.dietoptimizer.android.data.remote.ShoppingCartItemResponse
import org.junit.Assert.assertEquals
import org.junit.Test

class CartCostSplitTest {

    @Test
    fun partsAddUpToTotalExactly() {
        // Частки з дробовими копійками: показані частини все одно дають рівно «Разом до сплати»
        val split = CartCostSplit.of(totalUah = 2432.21, laterUah = 312.3349, spoilUah = 68.6751)
        assertEquals(312.33, split.laterUah, 0.0)
        assertEquals(68.68, split.spoilUah, 0.0)
        assertEquals(2051.20, split.consumedUah, 1e-9)
        val sumKop = Math.round(split.consumedUah * 100) + Math.round(split.laterUah * 100) + Math.round(split.spoilUah * 100)
        assertEquals(243221L, sumKop)
    }

    @Test
    fun leftoversUnder20GramsCountAsEaten() {
        // Морква на вагу: куплено 100 г за 10 ₴, потрібно 90 г, залишок 10 г: не показується, «Спожите» 10 ₴
        val carrot = line(1, "Морква мита", ShelfLifeCategory.SHORT, needed = 90, bought = 100, leftover = 10, cost = 10.0)
        // Йогурт: куплено 1000 г за 100 ₴, потрібно 800 г, залишок 200 г: «Може зіпсуватися» 20 ₴
        val yogurt = line(2, "Йогурт", ShelfLifeCategory.SHORT, needed = 800, bought = 1000, leftover = 200, cost = 100.0)
        // Рис: залишок рівно 20 г показується: «Запас на потім» 2 ₴
        val rice = line(3, "Рис", ShelfLifeCategory.LONG, needed = 980, bought = 1000, leftover = 20, cost = 100.0)
        assertEquals(0, carrot.visibleLeftoverG())
        assertEquals(20, rice.visibleLeftoverG())

        val split = CartCostSplit.forCart(210.0, listOf(carrot, yogurt, rice))

        assertEquals(20.0, split.spoilUah, 1e-9)
        assertEquals(2.0, split.laterUah, 1e-9)
        assertEquals(188.0, split.consumedUah, 1e-9)
        assertEquals(210.0, split.consumedUah + split.laterUah + split.spoilUah, 1e-9)
    }

    private fun line(id: Long, name: String, shelfLife: ShelfLifeCategory, needed: Int, bought: Int, leftover: Int, cost: Double) =
        ShoppingCartItemResponse(productId = id, productName = name, packagesToBuy = 1, totalNeededG = needed,
            pantryUsedG = 0, leftoverG = leftover, totalCostUah = cost, shelfLifeCategory = shelfLife, purchasedG = bought)

    @Test
    fun partsNeverExceedTotal() {
        val split = CartCostSplit.of(totalUah = 100.0, laterUah = 80.0, spoilUah = 40.0)
        assertEquals(80.0, split.laterUah, 0.0)
        assertEquals(20.0, split.spoilUah, 0.0)
        assertEquals(0.0, split.consumedUah, 0.0)
    }
}

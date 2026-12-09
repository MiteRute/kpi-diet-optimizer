package com.dietoptimizer.android.ui.screens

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
    fun partsNeverExceedTotal() {
        val split = CartCostSplit.of(totalUah = 100.0, laterUah = 80.0, spoilUah = 40.0)
        assertEquals(80.0, split.laterUah, 0.0)
        assertEquals(20.0, split.spoilUah, 0.0)
        assertEquals(0.0, split.consumedUah, 0.0)
    }
}

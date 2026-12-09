package com.dietoptimizer.android.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

/** «Вартість тижня» у «Підсумку» і «Разом до сплати» в «Кошику» беруться з одного місця: суми рядків кошика. */
class WeekTotalTest {

    private fun row(id: Long, cost: Double) = ShoppingCartItemResponse(
        id = id, productId = id, productName = "P$id", packagesToBuy = 1, totalNeededG = 100,
        pantryUsedG = 0, leftoverG = 0, totalCostUah = cost
    )

    private val plan = MealPlanResponse(
        id = 114, startDate = "2026-12-14", status = PlanStatus.FEASIBLE, totalCostUah = 1956.23,
        budgetLimitUah = 2000.0, avgCalories = 2100.0, avgProtein = 100.0, avgFat = 70.0, avgCarbs = 250.0,
        totalCookTimeMin = 300
    )

    @Test
    fun rowsReplacedAfterRefreshGiveTheSameTotalEverywhere() {
        // Після «Оновити ціни» рядки нові (1962.03 ₴), а поле плану ще старе (1956.23 ₴), як у звіті
        val refreshed = plan.copy(shoppingCart = listOf(row(1, 1000.10), row(2, 961.93)))
        assertEquals(1962.03, refreshed.weekTotalUah(), 0.0)
    }

    @Test
    fun planWithoutCartRowsUsesStoredTotal() {
        assertEquals(1956.23, plan.weekTotalUah(), 0.0)
    }
}

package com.dietoptimizer.android.ui.components

import com.dietoptimizer.android.data.remote.ProfileResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GenerationParamsLineTest {

    @Test
    fun showsBudgetAndFullPriorityNames() {
        val profile = ProfileResponse(
            id = 1, userId = 1, targetCalories = 2100,
            minProtein = 90, maxProtein = 140, minFat = 50, maxFat = 85, minCarbs = 170, maxCarbs = 270,
            maxWeeklyBudgetUah = 3000.0, maxCookTimeMin = 45, mealsPerDay = 3,
            priorityCost = 3, priorityMacros = 3, priorityTime = 3, priorityVariety = 5
        )
        // Нерозривні пробіли тримають число з одиницею разом; для порівняння замінюємо їх звичайними
        val line = generationParamsLine(profile)!!.replace('\u00A0', ' ').replace('\u202F', ' ')
        assertEquals("Бюджет 3 000 ₴ · вартість 3 · КБЖВ 3 · час 3 · різноманітність 5", line)
    }

    @Test
    fun noProfileNoLine() {
        assertNull(generationParamsLine(null))
    }
}

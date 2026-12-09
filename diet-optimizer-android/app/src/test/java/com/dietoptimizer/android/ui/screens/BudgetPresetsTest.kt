package com.dietoptimizer.android.ui.screens

import com.dietoptimizer.android.ui.viewmodel.ProfileDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Мітки бюджету й бюджет нового профілю (experiments/budget_presets_user1.md). */
class BudgetPresetsTest {
    @Test
    fun presetsStartAt2000WithSmallerSteps() {
        assertEquals(listOf(2000, 2300, 2600, 3000), BUDGET_PRESETS_UAH)
    }

    @Test
    fun newProfileBudgetIsTheLowestStablePreset() {
        assertEquals(3000, ProfileDraft().maxWeeklyBudgetUah)
        assertTrue(ProfileDraft().maxWeeklyBudgetUah in BUDGET_PRESETS_UAH)
    }
}

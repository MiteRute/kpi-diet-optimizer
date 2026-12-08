package com.dietoptimizer.android.ui.viewmodel

import com.dietoptimizer.android.data.remote.ProfileResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ProfileStateTest {

    private fun profile(cost: Int, macros: Int, time: Int, variety: Int) = ProfileResponse(
        id = 1, userId = 1, targetCalories = 2100,
        minProtein = 90, maxProtein = 140, minFat = 50, maxFat = 85, minCarbs = 170, maxCarbs = 270,
        maxWeeklyBudgetUah = 3000.0, maxCookTimeMin = 45, mealsPerDay = 3,
        priorityCost = cost, priorityMacros = macros, priorityTime = time, priorityVariety = variety
    )

    @Test
    fun editFormStartsFromSavedProfileNotFromStaleDraft() {
        val saved = profile(3, 3, 4, 5)
        val unsavedDraft = ProfileDraft.fromResponse(saved).copy(priorityTime = 3)

        val draft = ProfileState.draftForEdit(saved, unsavedDraft)

        assertEquals(4, draft.priorityTime)
        assertEquals(ProfileDraft.fromResponse(saved), draft)
    }

    @Test
    fun firstSetupKeepsCurrentDraft() {
        val current = ProfileDraft(priorityVariety = 5)
        assertSame(current, ProfileState.draftForEdit(null, current))
    }

    @Test
    fun loadStartedBeforeSaveDoesNotOverwriteSavedProfile() {
        val saved = profile(3, 3, 3, 5)
        val staleLoaded = profile(3, 3, 4, 5)

        val result = ProfileState.afterLoad(saved, staleLoaded, revisionAtStart = 0, currentRevision = 1)

        assertSame(saved, result)
        assertEquals(3, result!!.priorityTime)
    }

    @Test
    fun loadWithoutSaveInBetweenUsesServerProfile() {
        val old = profile(3, 3, 4, 5)
        val loaded = profile(3, 3, 3, 5)
        assertSame(loaded, ProfileState.afterLoad(old, loaded, revisionAtStart = 1, currentRevision = 1))
    }
}

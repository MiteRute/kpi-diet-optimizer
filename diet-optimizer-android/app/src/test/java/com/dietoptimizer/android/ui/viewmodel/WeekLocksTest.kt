package com.dietoptimizer.android.ui.viewmodel

import com.dietoptimizer.android.data.repository.PLAN_PURCHASED_HINT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeekLocksTest {

    @Test
    fun purchasedWeekLocksGeneration() {
        assertEquals(
            "Зніміть позначку «Я купив(ла)», щоб змінити меню",
            WeekLocks.generationLockedReason("2026-12-07", "2026-12-07", "2026-12-08T10:00:00")
        )
        assertEquals(PLAN_PURCHASED_HINT, WeekLocks.generationLockedReason("2026-12-07", "2026-12-07", "x"))
    }

    @Test
    fun notPurchasedOrOtherWeekIsNotLocked() {
        assertNull(WeekLocks.generationLockedReason("2026-12-07", "2026-12-07", null))
        assertNull(WeekLocks.generationLockedReason("2026-12-14", "2026-12-07", "2026-12-08T10:00:00"))
        assertNull(WeekLocks.generationLockedReason(null, "2026-12-07", "2026-12-08T10:00:00"))
    }
}

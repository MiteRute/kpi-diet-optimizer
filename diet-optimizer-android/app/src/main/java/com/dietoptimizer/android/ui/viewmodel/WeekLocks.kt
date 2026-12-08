package com.dietoptimizer.android.ui.viewmodel

import com.dietoptimizer.android.data.repository.PLAN_PURCHASED_HINT

/** Блокування дій над тижнем, щоб кнопка була неактивна одразу, а не після запиту до сервера. */
object WeekLocks {

    /**
     * Підказка, якщо меню тижня [generationWeek] скласти не можна: план цього тижня ([planWeek], понеділок)
     * позначено «Я купив(ла)». null: можна (тиждень вирішує сервер, план іншого тижня або не куплений).
     */
    fun generationLockedReason(generationWeek: String?, planWeek: String?, purchasedAt: String?): String? =
        if (generationWeek != null && generationWeek == planWeek && purchasedAt != null) PLAN_PURCHASED_HINT else null
}

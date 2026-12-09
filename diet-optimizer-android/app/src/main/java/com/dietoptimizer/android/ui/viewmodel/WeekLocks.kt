package com.dietoptimizer.android.ui.viewmodel

import com.dietoptimizer.android.data.remote.MealPlanResponse
import com.dietoptimizer.android.data.repository.PLAN_PURCHASED_HINT
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Блокування дій над тижнем, щоб кнопка була неактивна одразу, а не після запиту до сервера. */
object WeekLocks {

    /**
     * Підказка, якщо меню тижня [generationWeek] скласти не можна: план цього тижня ([planWeek], понеділок)
     * позначено «Я купив(ла)». null: можна (тиждень вирішує сервер, план іншого тижня або не куплений).
     */
    fun generationLockedReason(generationWeek: String?, planWeek: String?, purchasedAt: String?): String? =
        if (generationWeek != null && generationWeek == planWeek && purchasedAt != null) PLAN_PURCHASED_HINT else null

    /**
     * «Змінити параметри і перерахувати» у «Підсумку»: заблоковано лише якщо куплено план саме вибраного
     * тижня. План іншого тижня (застарілий стан) кнопку не блокує.
     */
    fun regenerateLockedReason(selectedWeek: String?, plan: MealPlanResponse?): String? =
        if (plan?.purchasedAt != null && weekOf(plan) == selectedWeek) PLAN_PURCHASED_HINT else null

    /**
     * Який план показувати, коли відповідь запиту приходить асинхронно: [incoming] лише якщо він із вибраного
     * тижня, інакше лишається [current]. Відповідь «Оновити ціни» чи «Я купив(ла)», почата на іншому тижні,
     * не підмінює план тижня, на який користувач уже перейшов.
     */
    fun planForSelectedWeek(selectedWeek: String?, current: MealPlanResponse?, incoming: MealPlanResponse?): MealPlanResponse? =
        if (incoming != null && weekOf(incoming) == selectedWeek) incoming else current

    /** Понеділок тижня плану (ISO). */
    fun weekOf(plan: MealPlanResponse): String? =
        runCatching { LocalDate.parse(plan.startDate.take(10)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString() }
            .getOrNull()
}

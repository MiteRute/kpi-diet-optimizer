package com.dietoptimizer.android.ui.viewmodel

import android.content.Context
import org.robolectric.RuntimeEnvironment
import com.dietoptimizer.android.data.local.CalculatorPrefs
import com.dietoptimizer.android.data.local.TokenStore
import com.dietoptimizer.android.data.remote.DietApiService
import com.dietoptimizer.android.data.remote.InfeasibilityReportDto
import com.dietoptimizer.android.data.remote.MealPlanResponse
import com.dietoptimizer.android.data.remote.MealPlanSummaryResponse
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.data.remote.RefreshPricesResponse
import com.dietoptimizer.android.data.remote.UserMeResponse
import com.dietoptimizer.android.data.repository.DietRepository
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.intercepted

/**
 * Відтворення: «Змінити параметри і перерахувати» неактивна з підказкою «Зніміть позначку «Я купив(ла)»» на
 * НЕкупленому тижні 14-20. Причина: відповідь запиту, почата на купленому тижні 07-13 («Оновити ціни»,
 * «Я купив(ла)»), приходила вже після переходу на інший тиждень і записувала план 07-13 як активний.
 * Також під час завантаження нового тижня на екрані лишався план попереднього.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelectedWeekPlanTest {

    private val mainThread = Executors.newSingleThreadExecutor()
    private val weekA = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    private val weekB = weekA.plusWeeks(1)
    private val planA = plan(1, weekA, purchasedAt = "2026-12-08T10:00:00Z")
    private val planB = plan(2, weekB, purchasedAt = null)

    /** Відповіді, які тест тримає «в дорозі» і відпускає сам. */
    private val held = ConcurrentHashMap<String, Continuation<Any?>>()
    private val holdMethods = mutableSetOf<String>()
    private val responses = mutableMapOf<String, (Array<Any?>) -> Any?>()

    private lateinit var vm: DietViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(mainThread.asCoroutineDispatcher())
        val context = RuntimeEnvironment.getApplication() as Context
        val tokenStore = TokenStore(context)
        runBlocking { tokenStore.saveSession("test-access-token", "test-refresh-token", "test@example.test") }
        responses["getMe"] = { UserMeResponse(id = 1, email = "test@example.test", role = "USER") }
        responses["getPlans"] = { listOf(summary(planA), summary(planB)) }
        responses["getPlanForWeek"] = { args ->
            when (args[0]) {
                weekA.toString() -> Response.success(planA)
                weekB.toString() -> Response.success(planB)
                else -> Response.success<MealPlanResponse?>(204, null)
            }
        }
        responses["getPlan"] = { args -> if (args[0] == 1L) planA else planB }
        responses["getProducts"] = { emptyList<Any>() }
        responses["getRecipes"] = { emptyList<Any>() }
        responses["getPantry"] = { emptyList<Any>() }
        val api = Proxy.newProxyInstance(DietApiService::class.java.classLoader, arrayOf(DietApiService::class.java)) { _, method, args ->
            @Suppress("UNCHECKED_CAST")
            val cont = args.last() as Continuation<Any?>
            if (method.name in holdMethods) {
                held[method.name] = cont
                return@newProxyInstance COROUTINE_SUSPENDED
            }
            val handler = responses[method.name] ?: throw IllegalStateException("not in test: ${method.name}")
            handler(args)
        } as DietApiService
        vm = DietViewModel(DietRepository(context, api, tokenStore, CalculatorPrefs(context), Gson()))
        await { it.hasLoadedInitialData && it.activePlan?.id == planA.id }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        mainThread.shutdownNow()
    }

    @Test
    fun lateRefreshOfPurchasedWeekDoesNotReplaceOtherWeek() {
        holdMethods += "refreshCartPrices"
        vm.refreshCartPrices(planA.id!!)
        awaitHeld("refreshCartPrices")

        vm.shiftWeek(1)
        await { !it.isSwitchingPlan && it.activePlan?.id == planB.id }

        release("refreshCartPrices", RefreshPricesResponse(
            planId = planA.id!!, previousTotalCostUah = 1000.0, newTotalCostUah = 1000.0, deltaCostUah = 0.0,
            exceedsBudget = false, usedFallbackSnapshot = false
        ))
        await { !it.isRefreshingPrices }
        assertWeekBShownUnlocked()
    }

    @Test
    fun latePurchasedToggleOfOtherWeekDoesNotReplaceSelectedWeek() {
        holdMethods += "setPurchased"
        vm.setPlanPurchased(planA.id!!, true)
        awaitHeld("setPurchased")

        vm.shiftWeek(1)
        await { !it.isSwitchingPlan && it.activePlan?.id == planB.id }

        release("setPurchased", planA)
        await { !it.isSettingPurchased }
        assertWeekBShownUnlocked()
    }

    @Test
    fun whileNextWeekLoadsThePreviousWeeksPlanIsNotShown() {
        holdMethods += "getPlanForWeek"
        vm.shiftWeek(1)
        val switching = await { it.isSwitchingPlan }
        assertNull("план 07-13 на екрані тижня 14-20", switching.activePlan)

        release("getPlanForWeek", Response.success(planB))
        await { !it.isSwitchingPlan }
        assertWeekBShownUnlocked()
    }

    @Test
    fun acceptedCheapestWeekIsNotLocked() {
        vm.shiftWeek(1)
        await { !it.isSwitchingPlan && it.activePlan?.id == planB.id }
        val infeasible = planB.copy(
            id = null, status = PlanStatus.INFEASIBLE,
            infeasibilityReport = InfeasibilityReportDto(
                primaryReason = "Бюджет замалий", userMaxBudgetUah = 1500.0, budgetTooSmall = true,
                cheapestWeekCostUah = 1612.0, suggestedBudgetUah = 1900.0, cheapestPlanId = 7L
            )
        )
        responses["generatePlan"] = { infeasible }
        vm.generatePlanForSelectedWeek()
        await { !it.isGeneratingPlan && it.activePlan?.status == PlanStatus.INFEASIBLE }

        val accepted = plan(7, weekB, purchasedAt = null)
        responses["acceptCheapest"] = { accepted }
        responses["getPlans"] = { listOf(summary(planA), summary(accepted)) }
        vm.acceptCheapestWeek()
        val state = await { !it.isGeneratingPlan && it.activePlan?.id == 7L }
        assertNull(WeekLocks.regenerateLockedReason(state.selectedWeekStart, state.activePlan))
    }

    @Test
    fun refreshOfWeekTakenOverBudgetOffersBudgetNotReplan() {
        responses["refreshCartPrices"] = {
            RefreshPricesResponse(
                planId = planA.id!!, previousTotalCostUah = 2097.7, newTotalCostUah = 2110.0, deltaCostUah = 12.3,
                maxWeeklyBudgetUah = 2000.0, exceedsBudget = true, usedFallbackSnapshot = false,
                warning = "Ціни оновлено", replanProposed = false, suggestedBudgetUah = 2500.0
            )
        }
        vm.refreshCartPrices(planA.id!!)
        val state = await { !it.isRefreshingPrices && it.lastRefreshPricesResponse != null }
        assertNull("діалог «Перерахувати меню?» для тижня понад бюджет за вибором", state.pendingReplanProposal)
        assertEquals(2500.0, state.lastRefreshPricesResponse!!.suggestedBudgetUah!!, 0.0)
    }

    private fun assertWeekBShownUnlocked() {
        val state = vm.uiState.value
        assertEquals(weekB.toString(), state.selectedWeekStart)
        assertEquals("на екрані план іншого тижня", planB.id, state.activePlan?.id)
        assertNull(state.activePlan?.purchasedAt)
        assertNull(WeekLocks.regenerateLockedReason(state.selectedWeekStart, state.activePlan))
    }

    private fun release(method: String, value: Any?) {
        held.remove(method)!!.intercepted().resumeWith(Result.success(value))
    }

    private fun awaitHeld(method: String) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!held.containsKey(method)) {
            check(System.currentTimeMillis() < deadline) { "$method не викликано" }
            Thread.sleep(10)
        }
    }

    private fun await(predicate: (DietUiState) -> Boolean): DietUiState =
        runBlocking { withTimeout(5_000) { vm.uiState.first(predicate) } }

    private fun plan(id: Long, week: LocalDate, purchasedAt: String?) = MealPlanResponse(
        id = id, startDate = week.toString(), status = PlanStatus.FEASIBLE, totalCostUah = 1000.0,
        budgetLimitUah = 2000.0, avgCalories = 2100.0, avgProtein = 100.0, avgFat = 70.0, avgCarbs = 250.0,
        totalCookTimeMin = 300, purchasedAt = purchasedAt
    )

    private fun summary(p: MealPlanResponse) = MealPlanSummaryResponse(
        id = p.id!!, startDate = p.startDate, status = p.status, totalCostUah = p.totalCostUah,
        avgCalories = p.avgCalories, avgProtein = p.avgProtein, avgFat = p.avgFat, avgCarbs = p.avgCarbs,
        totalCookTimeMin = p.totalCookTimeMin
    )
}

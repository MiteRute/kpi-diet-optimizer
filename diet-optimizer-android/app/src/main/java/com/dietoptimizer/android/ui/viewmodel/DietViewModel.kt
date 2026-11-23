package com.dietoptimizer.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dietoptimizer.android.data.remote.*
import com.dietoptimizer.android.data.repository.DietRepository
import com.dietoptimizer.android.data.repository.SessionExpiredException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class ProfileDraft(
    val targetCalories: Int = 2000,
    val minProtein: Int = 100,
    val maxProtein: Int = 160,
    val minFat: Int = 50,
    val maxFat: Int = 85,
    val minCarbs: Int = 170,
    val maxCarbs: Int = 270,
    val maxWeeklyBudgetUah: Int = 1800,
    val maxCookTimeMin: Int = 30,
    val mealsPerDay: Int = 3,
    val allowedPrepTypes: Set<PrepType> = PrepType.entries.toSet(),
    val excludedProductIds: Set<Long> = emptySet(),
    val priorityCost: Int = 3,
    val priorityMacros: Int = 3,
    val priorityTime: Int = 3,
    val priorityVariety: Int = 3,
    val selectedPreferences: Set<String> = emptySet()
) {
    fun toRequest(): ProfileRequest = ProfileRequest(
        targetCalories = targetCalories,
        minProtein = minProtein,
        maxProtein = maxProtein,
        minFat = minFat,
        maxFat = maxFat,
        minCarbs = minCarbs,
        maxCarbs = maxCarbs,
        maxWeeklyBudgetUah = maxWeeklyBudgetUah.toDouble(),
        maxCookTimeMin = maxCookTimeMin,
        mealsPerDay = mealsPerDay,
        allowedPrepTypes = allowedPrepTypes.ifEmpty { setOf(PrepType.FROM_SCRATCH) },
        excludedProductIds = excludedProductIds,
        priorityCost = priorityCost,
        priorityMacros = priorityMacros,
        priorityTime = priorityTime,
        priorityVariety = priorityVariety
    )

    companion object {
        fun fromResponse(p: ProfileResponse): ProfileDraft = ProfileDraft(
            targetCalories = p.targetCalories,
            minProtein = p.minProtein,
            maxProtein = p.maxProtein,
            minFat = p.minFat,
            maxFat = p.maxFat,
            minCarbs = p.minCarbs,
            maxCarbs = p.maxCarbs,
            maxWeeklyBudgetUah = p.maxWeeklyBudgetUah.roundToInt(),
            maxCookTimeMin = p.maxCookTimeMin,
            mealsPerDay = p.mealsPerDay.coerceIn(3, 5),
            allowedPrepTypes = p.allowedPrepTypes.ifEmpty { PrepType.entries.toSet() },
            excludedProductIds = p.excludedProductIds,
            priorityCost = p.priorityCost.coerceIn(1, 5),
            priorityMacros = p.priorityMacros.coerceIn(1, 5),
            priorityTime = p.priorityTime.coerceIn(1, 5),
            priorityVariety = p.priorityVariety.coerceIn(1, 5)
        )
    }
}

data class DietUiState(
    val isAuthInitialized: Boolean = false,
    val isLoggedIn: Boolean = false,
    val userEmail: String? = null,
    val isAuthLoading: Boolean = false,
    val authError: String? = null,

    val isLoadingData: Boolean = false,
    val isGeneratingPlan: Boolean = false,
    val isRefreshingPrices: Boolean = false,
    val isSwapping: Boolean = false,
    val isPreviewLoading: Boolean = false,
    val isSavingPantry: Boolean = false,
    val isCarryingOverLeftovers: Boolean = false,

    val errorMessage: String? = null,
    val infoMessage: String? = null,

    val profile: ProfileResponse? = null,
    val profileDraft: ProfileDraft = ProfileDraft(),
    val products: List<ProductResponse> = emptyList(),
    val recipes: List<RecipeResponse> = emptyList(),
    val pantry: List<PantryItemResponse> = emptyList(),

    val activePlan: MealPlanResponse? = null,
    val planHistory: List<MealPlanSummaryResponse> = emptyList(),
    val selectedDayOfWeek: Int = 1,

    val swapPreview: SwapPreviewResponse? = null,
    val pendingSwapRecipeId: Long? = null,
    val lastRefreshPricesResponse: RefreshPricesResponse? = null
)

class DietViewModel(
    private val repository: DietRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DietUiState())
    val uiState: StateFlow<DietUiState> = _uiState.asStateFlow()

    private var dataLoadJob: Job? = null

    init {
        viewModelScope.launch {
            repository.sessionExpiredEvents.collect {
                handleSessionExpired()
            }
        }
        viewModelScope.launch {
            val token = repository.loadInitialToken()
            val loggedIn = !token.isNullOrBlank()
            _uiState.update { it.copy(isAuthInitialized = true, isLoggedIn = loggedIn) }
            if (loggedIn) {
                loadInitialUserData()
            }
        }
        viewModelScope.launch {
            repository.emailFlow.collect { email ->
                _uiState.update { it.copy(userEmail = email) }
            }
        }
    }

    private fun handleSessionExpired() {
        dataLoadJob?.cancel()
        if (!_uiState.value.isLoggedIn && _uiState.value.authError == SESSION_EXPIRED_MESSAGE) return
        _uiState.value = DietUiState(
            isAuthInitialized = true,
            isLoggedIn = false,
            authError = SESSION_EXPIRED_MESSAGE
        )
    }

    private fun handleAuthenticatedFailure(err: Throwable, onOtherFailure: (String?) -> Unit) {
        if (err is SessionExpiredException) {
            handleSessionExpired()
            return
        }
        if (!_uiState.value.isLoggedIn) return
        onOtherFailure(err.message)
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null, authError = null) }
    }

    fun login(email: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null) }
            repository.login(email, password)
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            isLoggedIn = true,
                            userEmail = resp.email
                        )
                    }
                    loadInitialUserData()
                    onSuccess()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                }
        }
    }

    fun register(email: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null) }
            repository.register(email, password)
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            isLoggedIn = true,
                            userEmail = resp.email
                        )
                    }
                    loadInitialUserData()
                    onSuccess()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            dataLoadJob?.cancel()
            repository.logout()
            _uiState.value = DietUiState(isAuthInitialized = true, isLoggedIn = false)
            onLoggedOut()
        }
    }

    fun loadInitialUserData() {
        dataLoadJob?.cancel()
        dataLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingData = true, errorMessage = null) }

            val profileDeferred = async { repository.getProfile() }
            val productsDeferred = async { repository.getProducts() }
            val recipesDeferred = async { repository.getRecipes() }
            val pantryDeferred = async { repository.getPantry() }
            val plansDeferred = async { repository.getPlans() }

            val profileRes = profileDeferred.await()
            val productsRes = productsDeferred.await()
            val recipesRes = recipesDeferred.await()
            val pantryRes = pantryDeferred.await()
            val plansRes = plansDeferred.await()

            val allResults = listOf(profileRes, productsRes, recipesRes, pantryRes, plansRes)
            if (allResults.any { it.exceptionOrNull() is SessionExpiredException }) {
                handleSessionExpired()
                return@launch
            }
            if (!_uiState.value.isLoggedIn) return@launch

            val plans = plansRes.getOrDefault(emptyList())
            val latestPlanRes = if (plans.isNotEmpty()) {
                repository.getPlan(plans.first().id)
            } else {
                null
            }
            if (latestPlanRes?.exceptionOrNull() is SessionExpiredException) {
                handleSessionExpired()
                return@launch
            }
            if (!_uiState.value.isLoggedIn) return@launch

            val latestPlan = latestPlanRes?.getOrNull()

            _uiState.update { state ->
                val loadedProfile = profileRes.getOrNull()
                state.copy(
                    isLoadingData = false,
                    profile = loadedProfile ?: state.profile,
                    profileDraft = loadedProfile?.let { ProfileDraft.fromResponse(it) } ?: state.profileDraft,
                    products = productsRes.getOrDefault(state.products),
                    recipes = recipesRes.getOrDefault(state.recipes),
                    pantry = pantryRes.getOrDefault(state.pantry),
                    planHistory = plans,
                    activePlan = latestPlan ?: state.activePlan,
                    errorMessage = profileRes.exceptionOrNull()?.message
                )
            }
        }
    }

    fun updateProfileDraft(transform: (ProfileDraft) -> ProfileDraft) {
        _uiState.update { it.copy(profileDraft = transform(it.profileDraft)) }
    }

    fun saveProfileAndGeneratePlan(onResult: (PlanStatus) -> Unit) {
        viewModelScope.launch {
            val draft = _uiState.value.profileDraft
            if (draft.minProtein > draft.maxProtein || draft.minFat > draft.maxFat || draft.minCarbs > draft.maxCarbs) {
                _uiState.update { it.copy(errorMessage = "Мінімальне значення макронутрієнта не може перевищувати максимальне") }
                return@launch
            }
            if (draft.allowedPrepTypes.isEmpty()) {
                _uiState.update { it.copy(errorMessage = "Оберіть хоча б один тип приготування") }
                return@launch
            }
            if (draft.maxWeeklyBudgetUah !in 100..50_000) {
                _uiState.update { it.copy(errorMessage = "Тижневий бюджет має бути від 100 до 50 000 ₴") }
                return@launch
            }
            val products = _uiState.value.products
            if (products.isNotEmpty() && products.all { draft.excludedProductIds.contains(it.id) }) {
                _uiState.update { it.copy(errorMessage = "Не можна виключити всі продукти — залиште хоча б частину для формування раціону") }
                return@launch
            }

            _uiState.update { it.copy(isGeneratingPlan = true, errorMessage = null, lastRefreshPricesResponse = null) }

            val profileUpdate = repository.updateProfile(draft.toRequest())
            if (profileUpdate.isFailure) {
                handleAuthenticatedFailure(profileUpdate.exceptionOrNull() ?: Exception()) { msg ->
                    _uiState.update {
                        it.copy(
                            isGeneratingPlan = false,
                            errorMessage = msg
                        )
                    }
                }
                return@launch
            }

            val savedProfile = profileUpdate.getOrThrow()
            _uiState.update { it.copy(profile = savedProfile, profileDraft = ProfileDraft.fromResponse(savedProfile)) }

            repository.generatePlan()
                .onSuccess { plan ->
                    val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isGeneratingPlan = false,
                            activePlan = plan,
                            planHistory = history,
                            selectedDayOfWeek = 1,
                            infoMessage = if (plan.status == PlanStatus.FEASIBLE) {
                                "План харчування на 7 днів успішно складено"
                            } else null
                        )
                    }
                    onResult(plan.status)
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update {
                            it.copy(isGeneratingPlan = false, errorMessage = msg)
                        }
                    }
                }
        }
    }

    fun selectDay(dayOfWeek: Int) {
        _uiState.update { it.copy(selectedDayOfWeek = dayOfWeek.coerceIn(1, 7)) }
    }

    fun openHistoryPlan(planId: Long, onOpened: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingData = true, errorMessage = null) }
            repository.getPlan(planId)
                .onSuccess { plan ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isLoadingData = false,
                            activePlan = plan,
                            selectedDayOfWeek = 1,
                            lastRefreshPricesResponse = null
                        )
                    }
                    onOpened()
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isLoadingData = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun deleteHistoryPlan(planId: Long) {
        viewModelScope.launch {
            repository.deletePlan(planId)
                .onSuccess {
                    val remaining = _uiState.value.planHistory.filterNot { it.id == planId }
                    val newActive = if (_uiState.value.activePlan?.id == planId) {
                        remaining.firstOrNull()?.let { repository.getPlan(it.id).getOrNull() }
                    } else {
                        _uiState.value.activePlan
                    }
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            planHistory = remaining,
                            activePlan = newActive,
                            infoMessage = "План видалено"
                        )
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(errorMessage = msg) }
                    }
                }
        }
    }

    fun savePantry(items: List<PantryItemRequest>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPantry = true, errorMessage = null) }
            repository.updatePantry(items)
                .onSuccess { updated ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSavingPantry = false,
                            pantry = updated,
                            infoMessage = "Домашні запаси оновлено"
                        )
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSavingPantry = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun clearSwapPreview() {
        _uiState.update { it.copy(swapPreview = null, pendingSwapRecipeId = null) }
    }

    fun previewMealSwap(planId: Long, itemId: Long, newRecipeId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isPreviewLoading = true, pendingSwapRecipeId = newRecipeId, errorMessage = null) }
            repository.previewSwap(planId, itemId, newRecipeId)
                .onSuccess { preview ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update { it.copy(isPreviewLoading = false, swapPreview = preview) }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isPreviewLoading = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun confirmMealSwap(planId: Long, itemId: Long, newRecipeId: Long, onSwapped: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSwapping = true, errorMessage = null) }
            repository.confirmSwap(planId, itemId, newRecipeId)
                .onSuccess { updatedPlan ->
                    val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSwapping = false,
                            activePlan = updatedPlan,
                            planHistory = history,
                            swapPreview = null,
                            pendingSwapRecipeId = null,
                            lastRefreshPricesResponse = null,
                            infoMessage = "Страву успішно замінено, кошик перераховано"
                        )
                    }
                    onSwapped()
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSwapping = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun refreshCartPrices(planId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingPrices = true, errorMessage = null) }
            repository.refreshCartPrices(planId)
                .onSuccess { resp ->
                    val updatedPlan = repository.getPlan(planId).getOrNull()
                    val products = repository.getProducts().getOrDefault(_uiState.value.products)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update { state ->
                        state.copy(
                            isRefreshingPrices = false,
                            activePlan = updatedPlan ?: state.activePlan?.copy(
                                totalCostUah = resp.newTotalCostUah,
                                shoppingCart = resp.shoppingCart
                            ),
                            products = products,
                            lastRefreshPricesResponse = resp,
                            infoMessage = if (resp.warning.isNullOrBlank()) "Ціни успішно оновлено" else null
                        )
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isRefreshingPrices = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun clearPantry() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPantry = true, errorMessage = null) }
            repository.clearPantry()
                .onSuccess {
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSavingPantry = false,
                            pantry = emptyList(),
                            infoMessage = "Домашні запаси очищено"
                        )
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSavingPantry = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun carryOverLeftovers(planId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCarryingOverLeftovers = true, errorMessage = null) }
            repository.carryOverLeftovers(planId)
                .onSuccess { resp ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    val message = when {
                        resp.alreadyCarriedOver -> "Залишки цього плану вже перенесено в домашні запаси"
                        resp.carriedItemsCount > 0 ->
                            "Перенесено залишки (${resp.carriedItemsCount} поз., ${resp.totalCarriedGrams}\u00A0г) у домашні запаси"
                        else -> "Немає залишків для перенесення у домашні запаси"
                    }
                    _uiState.update { state ->
                        val updatedActivePlan = state.activePlan?.let { active ->
                            if (active.id == planId) active.copy(leftoversCarriedOver = true) else active
                        }
                        state.copy(
                            isCarryingOverLeftovers = false,
                            activePlan = updatedActivePlan,
                            pantry = resp.pantry,
                            infoMessage = message
                        )
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isCarryingOverLeftovers = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun estimateRecipeCostUah(recipeId: Long): Double {
        val recipe = _uiState.value.recipes.find { it.id == recipeId } ?: return 0.0
        val productsById = _uiState.value.products.associateBy { it.id }
        var sum = 0.0
        for (ing in recipe.ingredients) {
            val p = productsById[ing.productId] ?: continue
            if (p.packageSizeG > 0) {
                sum += p.priceUah * (ing.amountG.toDouble() / p.packageSizeG.toDouble())
            }
        }
        return sum
    }

    companion object {
        private const val SESSION_EXPIRED_MESSAGE = "Сесія закінчилася. Увійдіть ще раз"
    }

    class Factory(private val repository: DietRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DietViewModel(repository) as T
        }
    }
}

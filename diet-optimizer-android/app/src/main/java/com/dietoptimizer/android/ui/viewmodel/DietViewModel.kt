package com.dietoptimizer.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dietoptimizer.android.data.remote.*
import com.dietoptimizer.android.ui.components.formatPrice
import com.dietoptimizer.android.data.repository.DietRepository
import com.dietoptimizer.android.data.repository.EmailNotVerifiedException
import com.dietoptimizer.android.data.repository.PlanPurchasedException
import com.dietoptimizer.android.data.repository.SessionExpiredException
import com.dietoptimizer.android.data.repository.VerificationLockedException
import com.dietoptimizer.android.ui.components.formatPlanDateRange
import com.dietoptimizer.android.ui.components.parseIsoDateOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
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
    val maxCookTimeMin: Int = 45,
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
            // Пріоритети оптимізації (1–5) беремо з сервера, щоб вони не скидалися до 3 після перезапуску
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
    val hasPassword: Boolean = true,
    val isAuthLoading: Boolean = false,
    val authError: String? = null,
    val authInfoTitle: String? = null,
    val authInfoMessage: String? = null,
    val pendingVerificationEmail: String? = null,
    val pendingVerificationIsNewUser: Boolean = false,
    val pendingCodeAlreadySent: Boolean = false,
    val resendCooldownSeconds: Int = 0,
    val verificationLockoutSeconds: Int = 0,

    val hasLoadedInitialData: Boolean = false,
    val isLoadingData: Boolean = false,
    val isSwitchingPlan: Boolean = false,
    val isGeneratingPlan: Boolean = false,
    val isRefreshingPrices: Boolean = false,
    val isSwapping: Boolean = false,
    val isPreviewLoading: Boolean = false,
    val isSavingPantry: Boolean = false,
    val isCarryingOverLeftovers: Boolean = false,
    val isDeletingAccount: Boolean = false,
    val deleteAccountError: String? = null,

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
    val lastRefreshPricesResponse: RefreshPricesResponse? = null,
    /** Відповідь «Оновити ціни» з пропозицією перерахувати меню — показуємо діалог «Перерахувати меню?». */
    val pendingReplanProposal: RefreshPricesResponse? = null,
    val isReplanning: Boolean = false,
    val isSettingPurchased: Boolean = false,
    /** Сервер відмовив замінити куплений тиждень — діалог «Тиждень позначено як куплений. Замінити план?». */
    val purchasedReplaceQuestion: String? = null
)

class DietViewModel(
    private val repository: DietRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DietUiState())
    val uiState: StateFlow<DietUiState> = _uiState.asStateFlow()

    private var dataLoadJob: Job? = null
    private var planSwitchJob: Job? = null
    private var resendTimerJob: Job? = null
    private var lockoutTimerJob: Job? = null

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
        viewModelScope.launch {
            repository.hasPasswordFlow.collect { hasPassword ->
                _uiState.update { it.copy(hasPassword = hasPassword) }
            }
        }
    }

    private fun handleSessionExpired() {
        dataLoadJob?.cancel()
        planSwitchJob?.cancel()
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
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun clearAuthMessages() {
        _uiState.update { it.copy(authError = null, authInfoTitle = null, authInfoMessage = null) }
    }

    fun clearDeleteAccountError() {
        _uiState.update { it.copy(deleteAccountError = null) }
    }

    private fun startResendCooldown(seconds: Int) {
        resendTimerJob?.cancel()
        val initial = seconds.coerceAtLeast(0)
        _uiState.update { it.copy(resendCooldownSeconds = initial) }
        if (initial <= 0) return
        resendTimerJob = viewModelScope.launch {
            var remaining = initial
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _uiState.update { it.copy(resendCooldownSeconds = remaining) }
            }
        }
    }

    private fun startLockoutCountdown(seconds: Int) {
        lockoutTimerJob?.cancel()
        val initial = seconds.coerceAtLeast(0)
        _uiState.update { it.copy(verificationLockoutSeconds = initial) }
        if (initial <= 0) return
        lockoutTimerJob = viewModelScope.launch {
            var remaining = initial
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _uiState.update { it.copy(verificationLockoutSeconds = remaining) }
            }
        }
    }

    fun login(email: String, password: String, onSuccess: (hasProfile: Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null, authInfoTitle = null, authInfoMessage = null) }
            repository.login(email, password)
                .onSuccess { resp ->
                    resendTimerJob?.cancel()
                    lockoutTimerJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            isLoggedIn = true,
                            userEmail = resp.email,
                            hasPassword = resp.hasPassword,
                            pendingVerificationEmail = null,
                            pendingVerificationIsNewUser = false,
                            pendingCodeAlreadySent = false,
                            resendCooldownSeconds = 0,
                            verificationLockoutSeconds = 0
                        )
                    }
                    loadInitialUserData { hasProfile -> onSuccess(hasProfile) }
                }
                .onFailure { err ->
                    when (err) {
                        is EmailNotVerifiedException -> {
                            val infoText = if (err.codeSent) {
                                "6-значний код підтвердження надіслано на ${err.email}"
                            } else {
                                "Перевірте пошту ${err.email} або зачекайте для повторної відправки"
                            }
                            _uiState.update {
                                it.copy(
                                    isAuthLoading = false,
                                    authError = null,
                                    authInfoMessage = infoText,
                                    pendingVerificationEmail = err.email,
                                    pendingVerificationIsNewUser = false,
                                    pendingCodeAlreadySent = !err.codeSent,
                                    verificationLockoutSeconds = 0
                                )
                            }
                            startResendCooldown(err.resendCooldownSeconds)
                        }
                        is VerificationLockedException -> {
                            _uiState.update {
                                it.copy(
                                    isAuthLoading = false,
                                    authError = null,
                                    authInfoMessage = null,
                                    pendingVerificationEmail = err.email ?: email.trim(),
                                    pendingVerificationIsNewUser = false
                                )
                            }
                            startLockoutCountdown(err.retryAfterSeconds)
                        }
                        else -> {
                            _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                        }
                    }
                }
        }
    }

    fun loginWithGoogle(idToken: String, onSuccess: (hasProfile: Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null, authInfoTitle = null, authInfoMessage = null) }
            repository.loginWithGoogle(idToken)
                .onSuccess { resp ->
                    resendTimerJob?.cancel()
                    lockoutTimerJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            isLoggedIn = true,
                            userEmail = resp.email,
                            hasPassword = resp.hasPassword,
                            pendingVerificationEmail = null,
                            pendingVerificationIsNewUser = false,
                            pendingCodeAlreadySent = false,
                            resendCooldownSeconds = 0,
                            verificationLockoutSeconds = 0
                        )
                    }
                    loadInitialUserData { hasProfile -> onSuccess(hasProfile) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                }
        }
    }

    fun register(email: String, password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null, authInfoTitle = null, authInfoMessage = null) }
            repository.register(email, password)
                .onSuccess { resp ->
                    val infoText = if (resp.codeSent) {
                        "6-значний код підтвердження надіслано на ${resp.email}"
                    } else {
                        "Перевірте пошту ${resp.email} або зачекайте для повторної відправки"
                    }
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            pendingVerificationEmail = resp.email,
                            pendingVerificationIsNewUser = true,
                            pendingCodeAlreadySent = !resp.codeSent,
                            authInfoMessage = infoText,
                            verificationLockoutSeconds = 0
                        )
                    }
                    startResendCooldown(resp.resendCooldownSeconds)
                }
                .onFailure { err ->
                    if (err is VerificationLockedException) {
                        _uiState.update {
                            it.copy(
                                isAuthLoading = false,
                                authError = null,
                                authInfoMessage = null,
                                pendingVerificationEmail = err.email ?: email.trim(),
                                pendingVerificationIsNewUser = true
                            )
                        }
                        startLockoutCountdown(err.retryAfterSeconds)
                    } else {
                        _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                    }
                }
        }
    }

    fun verifyEmail(code: String, onSuccess: (hasProfile: Boolean) -> Unit) {
        val pendingEmail = _uiState.value.pendingVerificationEmail ?: return
        if (_uiState.value.verificationLockoutSeconds > 0) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null, authInfoTitle = null, authInfoMessage = null) }
            repository.verifyEmail(pendingEmail, code)
                .onSuccess { resp ->
                    resendTimerJob?.cancel()
                    lockoutTimerJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            isLoggedIn = true,
                            userEmail = resp.email,
                            hasPassword = resp.hasPassword,
                            pendingVerificationEmail = null,
                            pendingVerificationIsNewUser = false,
                            pendingCodeAlreadySent = false,
                            resendCooldownSeconds = 0,
                            verificationLockoutSeconds = 0
                        )
                    }
                    loadInitialUserData { hasProfile -> onSuccess(hasProfile) }
                }
                .onFailure { err ->
                    if (err is VerificationLockedException) {
                        _uiState.update {
                            it.copy(
                                isAuthLoading = false,
                                authError = null,
                                authInfoMessage = null
                            )
                        }
                        startLockoutCountdown(err.retryAfterSeconds)
                    } else {
                        _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                    }
                }
        }
    }

    fun resendVerificationCode() {
        val pendingEmail = _uiState.value.pendingVerificationEmail ?: return
        if (_uiState.value.resendCooldownSeconds > 0
            || _uiState.value.verificationLockoutSeconds > 0
            || _uiState.value.isAuthLoading
        ) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthLoading = true, authError = null, authInfoTitle = null, authInfoMessage = null) }
            repository.resendCode(pendingEmail)
                .onSuccess { resp ->
                    _uiState.update {
                        it.copy(
                            isAuthLoading = false,
                            pendingCodeAlreadySent = false,
                            authInfoMessage = "Новий 6-значний код надіслано на ${resp.email}"
                        )
                    }
                    startResendCooldown(resp.resendCooldownSeconds)
                }
                .onFailure { err ->
                    if (err is VerificationLockedException) {
                        _uiState.update { it.copy(isAuthLoading = false, authError = null, authInfoMessage = null) }
                        startLockoutCountdown(err.retryAfterSeconds)
                    } else {
                        _uiState.update { it.copy(isAuthLoading = false, authError = err.message) }
                    }
                }
        }
    }

    fun cancelVerification() {
        resendTimerJob?.cancel()
        lockoutTimerJob?.cancel()
        _uiState.update {
            it.copy(
                pendingVerificationEmail = null,
                pendingVerificationIsNewUser = false,
                pendingCodeAlreadySent = false,
                resendCooldownSeconds = 0,
                verificationLockoutSeconds = 0,
                authError = null,
                authInfoTitle = null,
                authInfoMessage = null
            )
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            dataLoadJob?.cancel()
            planSwitchJob?.cancel()
            resendTimerJob?.cancel()
            lockoutTimerJob?.cancel()
            repository.logout()
            _uiState.value = DietUiState(isAuthInitialized = true, isLoggedIn = false)
            onLoggedOut()
        }
    }

    fun deleteAccount(password: String?, confirmationText: String?, onDeleted: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingAccount = true, deleteAccountError = null) }
            repository.deleteAccount(password = password, confirmationText = confirmationText)
                .onSuccess {
                    dataLoadJob?.cancel()
                    planSwitchJob?.cancel()
                    resendTimerJob?.cancel()
                    lockoutTimerJob?.cancel()
                    onDeleted()
                    _uiState.value = DietUiState(
                        isAuthInitialized = true,
                        isLoggedIn = false,
                        authInfoTitle = "Акаунт видалено",
                        authInfoMessage = "Ваш акаунт і персональні дані безповоротно видалено"
                    )
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update {
                            it.copy(
                                isDeletingAccount = false,
                                deleteAccountError = msg ?: "Не вдалося видалити акаунт"
                            )
                        }
                    }
                }
        }
    }

    fun loadInitialUserData(onComplete: ((hasProfile: Boolean) -> Unit)? = null) {
        dataLoadJob?.cancel()
        dataLoadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingData = true, errorMessage = null) }

            val meDeferred = async { repository.getMe() }
            val profileDeferred = async { repository.getProfile() }
            val productsDeferred = async { repository.getProducts() }
            val recipesDeferred = async { repository.getRecipes() }
            val pantryDeferred = async { repository.getPantry() }
            val plansDeferred = async { repository.getPlans() }

            val meRes = meDeferred.await()
            val profileRes = profileDeferred.await()
            val productsRes = productsDeferred.await()
            val recipesRes = recipesDeferred.await()
            val pantryRes = pantryDeferred.await()
            val plansRes = plansDeferred.await()

            val allResults = listOf(meRes, profileRes, productsRes, recipesRes, pantryRes, plansRes)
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
            val loadedProfile = profileRes.getOrNull()
            val loadedMe = meRes.getOrNull()

            _uiState.update { state ->
                state.copy(
                    hasLoadedInitialData = true,
                    isLoadingData = false,
                    hasPassword = loadedMe?.hasPassword ?: state.hasPassword,
                    profile = loadedProfile,
                    profileDraft = loadedProfile?.let { ProfileDraft.fromResponse(it) } ?: ProfileDraft(),
                    products = productsRes.getOrDefault(state.products),
                    recipes = recipesRes.getOrDefault(state.recipes),
                    pantry = pantryRes.getOrDefault(state.pantry),
                    planHistory = plans,
                    activePlan = latestPlan,
                    errorMessage = profileRes.exceptionOrNull()?.message
                )
            }
            onComplete?.invoke(loadedProfile != null)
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

            requestPlanGeneration(onResult = onResult)
        }
    }

    fun generatePlanForCurrentWeek(onResult: ((PlanStatus) -> Unit)? = null) {
        if (_uiState.value.isGeneratingPlan) return
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingPlan = true, errorMessage = null, lastRefreshPricesResponse = null) }
            requestPlanGeneration { status -> onResult?.invoke(status) }
        }
    }

    /**
     * Спільна генерація плану для «Скласти меню» в профілі та банера в меню. Дату не передаємо:
     * сервер сам обирає тиждень (понеділок–неділя; у суботу й неділю — наступний тиждень).
     * Після успіху активним стає саме щойно створений план, тож меню, кошик і підсумок показують його тиждень.
     */
    private suspend fun requestPlanGeneration(replacePurchased: Boolean = false, onResult: (PlanStatus) -> Unit) {
        repository.generatePlan(replacePurchased = replacePurchased)
            .onSuccess { plan ->
                val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                if (!_uiState.value.isLoggedIn) return@onSuccess
                _uiState.update {
                    it.copy(
                        isGeneratingPlan = false,
                        activePlan = plan,
                        planHistory = history,
                        selectedDayOfWeek = initialDayFor(plan.startDate),
                        infoMessage = if (plan.status == PlanStatus.FEASIBLE) {
                            "План харчування на ${formatPlanDateRange(plan.startDate)} успішно складено"
                        } else null
                    )
                }
                onResult(plan.status)
            }
            .onFailure { err ->
                if (err is PlanPurchasedException) {
                    // Куплений тиждень не замінюємо мовчки: питаємо користувача
                    pendingReplaceOnResult = onResult
                    _uiState.update {
                        it.copy(isGeneratingPlan = false, purchasedReplaceQuestion = err.message)
                    }
                    return@onFailure
                }
                handleAuthenticatedFailure(err) { msg ->
                    _uiState.update {
                        it.copy(isGeneratingPlan = false, errorMessage = msg)
                    }
                }
            }
    }

    /** Колбек генерації, яка чекає підтвердження заміни купленого тижня. */
    private var pendingReplaceOnResult: ((PlanStatus) -> Unit)? = null

    /** «Тиждень позначено як куплений. Замінити план?» → «Замінити». */
    fun confirmReplacePurchasedPlan() {
        val onResult = pendingReplaceOnResult ?: {}
        pendingReplaceOnResult = null
        if (_uiState.value.isGeneratingPlan) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(purchasedReplaceQuestion = null, isGeneratingPlan = true, errorMessage = null,
                    lastRefreshPricesResponse = null)
            }
            requestPlanGeneration(replacePurchased = true, onResult = onResult)
        }
    }

    /** «Залишити»: куплений план лишається без змін. */
    fun cancelReplacePurchasedPlan() {
        pendingReplaceOnResult = null
        _uiState.update {
            it.copy(purchasedReplaceQuestion = null, infoMessage = "Куплений план залишено без змін")
        }
    }

    /** День плану, який показати першим: сьогоднішній, якщо план його охоплює, інакше понеділок. */
    private fun initialDayFor(startDateIso: String?): Int {
        val start = parseIsoDateOrNull(startDateIso) ?: return 1
        val diff = java.time.temporal.ChronoUnit.DAYS.between(start, LocalDate.now()).toInt() + 1
        return if (diff in 1..7) diff else 1
    }

    fun selectDay(dayOfWeek: Int) {
        _uiState.update { it.copy(selectedDayOfWeek = dayOfWeek.coerceIn(1, 7)) }
    }

    fun openHistoryPlan(planId: Long, dayOfWeek: Int = 1, onOpened: () -> Unit = {}) {
        val targetDay = dayOfWeek.coerceIn(1, 7)
        if (_uiState.value.activePlan?.id == planId) {
            _uiState.update { it.copy(selectedDayOfWeek = targetDay) }
            onOpened()
            return
        }
        planSwitchJob?.cancel()
        planSwitchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSwitchingPlan = true, errorMessage = null) }
            repository.getPlan(planId)
                .onSuccess { plan ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSwitchingPlan = false,
                            activePlan = plan,
                            selectedDayOfWeek = targetDay,
                            lastRefreshPricesResponse = null
                        )
                    }
                    onOpened()
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSwitchingPlan = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun deleteHistoryPlan(planId: Long) {
        viewModelScope.launch {
            repository.deletePlan(planId)
                .onSuccess {
                    val remaining = _uiState.value.planHistory.filterNot { it.id == planId }
                    val deletingActive = _uiState.value.activePlan?.id == planId
                    val newActive = if (deletingActive) {
                        remaining.firstOrNull()?.let { repository.getPlan(it.id).getOrNull() }
                    } else {
                        _uiState.value.activePlan
                    }
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            planHistory = remaining,
                            activePlan = newActive,
                            selectedDayOfWeek = if (deletingActive) 1 else it.selectedDayOfWeek,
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
                    // Куплений план: сервер нічого не зберіг, показуємо поточні ціни тих самих упаковок
                    val updatedPlan = if (resp.purchased) null else repository.getPlan(resp.planId).getOrNull()
                    val products = repository.getProducts().getOrDefault(_uiState.value.products)
                    val recipes = repository.getRecipes().getOrDefault(_uiState.value.recipes)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update { state ->
                        state.copy(
                            isRefreshingPrices = false,
                            // Куплений план: «Разом до сплати» і «Підсумок» лишаються сумою покупки,
                            // рядки — з цінами покупки й підказкою сьогоднішньої ціни
                            activePlan = updatedPlan ?: state.activePlan?.copy(
                                shoppingCart = resp.shoppingCart
                            ),
                            products = products,
                            recipes = recipes,
                            lastRefreshPricesResponse = resp,
                            pendingReplanProposal = resp.takeIf { it.replanProposed && !it.purchased },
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

    /** «Перерахувати меню?» → «Так»: перераховуємо меню того ж тижня (ручні заміни скидаються). */
    fun acceptReplan() {
        val proposal = _uiState.value.pendingReplanProposal ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(pendingReplanProposal = null, isReplanning = true, errorMessage = null) }
            repository.replanWeek(proposal.planId)
                .onSuccess { plan ->
                    val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update { state ->
                        if (plan.status == PlanStatus.INFEASIBLE) {
                            // Старий план лишається (сервер нічого не видаляв)
                            state.copy(
                                isReplanning = false,
                                planHistory = history,
                                errorMessage = plan.infeasibilityReport?.primaryReason
                                    ?: "Перерахувати меню в межах бюджету не вдалося. Меню залишено без змін."
                            )
                        } else {
                            state.copy(
                                isReplanning = false,
                                activePlan = plan,
                                planHistory = history,
                                lastRefreshPricesResponse = null,
                                infoMessage = "Меню перераховано: нова вартість ${formatPrice(plan.totalCostUah)} " +
                                    "(ліміт ${formatPrice(proposal.maxWeeklyBudgetUah ?: plan.budgetLimitUah ?: 0.0)}). " +
                                    "Ручні заміни страв скинуто."
                            )
                        }
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isReplanning = false, errorMessage = msg) }
                    }
                }
        }
    }

    /** «Перерахувати меню?» → «Залишити»: меню й кошик лишаються, попередження про бюджет — у кошику. */
    fun declineReplan() {
        _uiState.update { it.copy(pendingReplanProposal = null) }
    }

    /** Знову показати діалог «Перерахувати меню?» для останньої відповіді «Оновити ціни». */
    fun reopenReplanProposal() {
        _uiState.update { state ->
            state.copy(pendingReplanProposal = state.lastRefreshPricesResponse?.takeIf { it.replanProposed && !it.purchased })
        }
    }

    /** Позначка «Я купив(ла)»: після неї «Оновити ціни» лише показує поточні ціни. */
    fun setPlanPurchased(planId: Long, purchased: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSettingPurchased = true, errorMessage = null) }
            repository.setPurchased(planId, purchased)
                .onSuccess { plan ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSettingPurchased = false,
                            activePlan = plan,
                            lastRefreshPricesResponse = null,
                            infoMessage = if (purchased) {
                                "Кошик позначено як куплений: «Оновити ціни» більше не змінює меню й кошик"
                            } else {
                                "Позначку «Я купив(ла)» знято"
                            }
                        )
                    }
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSettingPurchased = false, errorMessage = msg) }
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
        // Вартість страви — за опорною ціною за кг (найдешевша свіжа пропозиція або ціна каталогу)
        for (ing in recipe.ingredients) {
            val p = productsById[ing.productId] ?: continue
            val perKg = p.referencePricePerKgUah
                ?: if (p.packageSizeG > 0) p.priceUah * 1000.0 / p.packageSizeG else continue
            sum += perKg * ing.amountG / 1000.0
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

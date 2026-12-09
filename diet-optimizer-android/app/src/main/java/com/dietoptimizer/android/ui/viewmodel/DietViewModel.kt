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
import kotlinx.coroutines.flow.SharedFlow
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
    /**
     * Бюджет нового профілю: найменший, за якого профіль без домашніх запасів стабільно складається з лімітом
     * повторів 2 (10/10 генерацій при 2800 і 3000 ₴, при 2600 ₴ лише 2/10), і водночас мітка в редакторі.
     */
    val maxWeeklyBudgetUah: Int = 3000,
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
            // Пріоритети оптимізації (1-5) беремо з сервера, щоб вони не скидалися до 3 після перезапуску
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
    /** «Лише зберегти» в редакторі профілю: збереження без перегенерації меню. */
    val isSavingProfile: Boolean = false,
    val isRefreshingPrices: Boolean = false,
    val isSwapping: Boolean = false,
    val isPreviewLoading: Boolean = false,
    val isSavingPantry: Boolean = false,
    val isDeletingAccount: Boolean = false,
    val deleteAccountError: String? = null,

    val errorMessage: String? = null,
    val infoMessage: String? = null,

    val profile: ProfileResponse? = null,
    val profileDraft: ProfileDraft = ProfileDraft(),
    val products: List<ProductResponse> = emptyList(),
    val recipes: List<RecipeResponse> = emptyList(),
    val pantry: List<PantryItemResponse> = emptyList(),

    /** План вибраного тижня (null: на тиждень плану немає). */
    val activePlan: MealPlanResponse? = null,
    val planHistory: List<MealPlanSummaryResponse> = emptyList(),
    /** Понеділок вибраного тижня (ISO); спільний для «Меню», «Кошика» і «Підсумку». */
    val selectedWeekStart: String? = null,
    val selectedDayOfWeek: Int = 1,

    val swapPreview: SwapPreviewResponse? = null,
    val pendingSwapRecipeId: Long? = null,
    val lastRefreshPricesResponse: RefreshPricesResponse? = null,
    /** Відповідь «Оновити ціни» з пропозицією перерахувати меню: показуємо діалог «Перерахувати меню?». */
    val pendingReplanProposal: RefreshPricesResponse? = null,
    val isReplanning: Boolean = false,
    val isSettingPurchased: Boolean = false,
    /** Сервер відмовив замінити куплений тиждень: діалог «Тиждень позначено як куплений. Замінити план?». */
    val purchasedPlanNotice: String? = null
)

const val SWAP_DONE_MESSAGE = "Страву успішно замінено, кошик перераховано"

class DietViewModel(
    private val repository: DietRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DietUiState())
    val uiState: StateFlow<DietUiState> = _uiState.asStateFlow()

    private var dataLoadJob: Job? = null
    /** Зростає після кожного успішного збереження профілю: фонове завантаження не перезапише новіший профіль. */
    private var profileRevision = 0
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
            val profileRevisionAtStart = profileRevision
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
            val initialWeek = initialWeekFor(plans)
            val latestPlanRes = if (plans.isNotEmpty()) {
                repository.getPlanForWeek(initialWeek.toString())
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
                val profile = ProfileState.afterLoad(state.profile, loadedProfile, profileRevisionAtStart, profileRevision)
                state.copy(
                    hasLoadedInitialData = true,
                    isLoadingData = false,
                    hasPassword = loadedMe?.hasPassword ?: state.hasPassword,
                    profile = profile,
                    profileDraft = profile?.let { ProfileDraft.fromResponse(it) } ?: ProfileDraft(),
                    products = productsRes.getOrDefault(state.products),
                    recipes = recipesRes.getOrDefault(state.recipes),
                    pantry = pantryRes.getOrDefault(state.pantry),
                    planHistory = plans,
                    activePlan = latestPlan,
                    selectedWeekStart = initialWeek.toString(),
                    selectedDayOfWeek = initialDayFor(initialWeek.toString()),
                    errorMessage = profileRes.exceptionOrNull()?.message
                )
            }
            onComplete?.invoke(loadedProfile != null)
        }
    }

    /** Вхід у редагування профілю: форма показує збережений профіль, а не залишки незбереженої чернетки. */
    fun beginProfileEdit() {
        _uiState.update { it.copy(profileDraft = ProfileState.draftForEdit(it.profile, it.profileDraft)) }
    }

    /** Повернення на вкладку «Профіль»: перечитує профіль із сервера, щоб усі екрани бачили збережені значення. */
    fun refreshProfile() {
        if (!_uiState.value.isLoggedIn) return
        val revisionAtStart = profileRevision
        viewModelScope.launch {
            val loaded = repository.getProfile().getOrNull() ?: return@launch
            if (!_uiState.value.isLoggedIn) return@launch
            _uiState.update {
                val profile = ProfileState.afterLoad(it.profile, loaded, revisionAtStart, profileRevision)
                it.copy(profile = profile)
            }
        }
    }

    fun updateProfileDraft(transform: (ProfileDraft) -> ProfileDraft) {
        _uiState.update { it.copy(profileDraft = transform(it.profileDraft)) }
    }

    /** Перевірка чернетки профілю перед збереженням; null, якщо все гаразд. */
    private fun draftError(draft: ProfileDraft): String? {
        if (draft.minProtein > draft.maxProtein || draft.minFat > draft.maxFat || draft.minCarbs > draft.maxCarbs) {
            return "Мінімальне значення макронутрієнта не може перевищувати максимальне"
        }
        if (draft.allowedPrepTypes.isEmpty()) return "Оберіть хоча б один тип приготування"
        if (draft.maxWeeklyBudgetUah !in 100..50_000) return "Тижневий бюджет має бути від 100 до 50 000 ₴"
        val products = _uiState.value.products
        if (products.isNotEmpty() && products.all { draft.excludedProductIds.contains(it.id) }) {
            return "Не можна виключити всі продукти: залиште хоча б частину для формування раціону"
        }
        return null
    }

    /** «Лише зберегти»: зберігає профіль, меню тижня не перескладається. */
    fun saveProfileOnly(onSaved: () -> Unit) {
        val state = _uiState.value
        if (state.isSavingProfile || state.isGeneratingPlan) return
        val draft = state.profileDraft
        draftError(draft)?.let { msg ->
            _uiState.update { it.copy(errorMessage = msg) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingProfile = true, errorMessage = null) }
            repository.updateProfile(draft.toRequest())
                .onSuccess { saved ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    profileRevision++
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            profile = saved,
                            profileDraft = ProfileDraft.fromResponse(saved),
                            infoMessage = "Параметри збережено"
                        )
                    }
                    onSaved()
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSavingProfile = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun saveProfileAndGeneratePlan(onResult: (PlanStatus) -> Unit) {
        viewModelScope.launch {
            val draft = _uiState.value.profileDraft
            draftError(draft)?.let { msg ->
                _uiState.update { it.copy(errorMessage = msg) }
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
            profileRevision++
            _uiState.update { it.copy(profile = savedProfile, profileDraft = ProfileDraft.fromResponse(savedProfile)) }

            requestPlanGeneration(startDate = generationWeekOrNull(), onResult = onResult)
        }
    }

    /** «Скласти меню на цей тиждень»: план на вибраний тиждень (минулий тиждень: тиждень за замовчуванням). */
    fun generatePlanForSelectedWeek(onResult: ((PlanStatus) -> Unit)? = null) {
        generatePlanForWeek(generationWeekOrNull(), onResult)
    }

    /** Банер після «Я купив(ла)»: «Скласти меню на наступний тиждень». */
    fun generatePlanForNextWeek(onResult: ((PlanStatus) -> Unit)? = null) {
        val next = selectedWeek().plusWeeks(1)
        if (next.isAfter(maxWeekStart())) return
        generatePlanForWeek(next.toString(), onResult)
    }

    private fun generatePlanForWeek(startDate: String?, onResult: ((PlanStatus) -> Unit)?) {
        if (_uiState.value.isGeneratingPlan) return
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingPlan = true, errorMessage = null, lastRefreshPricesResponse = null) }
            requestPlanGeneration(startDate) { status -> onResult?.invoke(status) }
        }
    }

    /**
     * Спільна генерація плану. [startDate] (понеділок, ISO) задає тиждень; null: сервер обирає тиждень сам
     * (у суботу й неділю наступний). Після успіху вибраним стає тиждень нового плану, тож меню, кошик
     * і підсумок показують саме його.
     */
    private suspend fun requestPlanGeneration(startDate: String? = null, onResult: (PlanStatus) -> Unit) {
        repository.generatePlan(startDate)
            .onSuccess { plan ->
                val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                if (!_uiState.value.isLoggedIn) return@onSuccess
                val planWeek = parseIsoDateOrNull(plan.startDate)?.let(::mondayOf)
                _uiState.update {
                    it.copy(
                        isGeneratingPlan = false,
                        activePlan = plan,
                        planHistory = history,
                        selectedWeekStart = planWeek?.toString() ?: it.selectedWeekStart,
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
                    // Куплений тиждень не перескладається: пояснюємо, як змінити меню
                    _uiState.update {
                        it.copy(isGeneratingPlan = false, purchasedPlanNotice = err.message)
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

    fun dismissPurchasedPlanNotice() {
        _uiState.update { it.copy(purchasedPlanNotice = null) }
    }

    // ==================== Вибраний тиждень ====================

    private fun mondayOf(date: LocalDate): LocalDate =
        date.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))

    /** Понеділок поточного тижня. */
    fun currentWeekStart(): LocalDate = mondayOf(LocalDate.now())

    /** Найпізніший тиждень для нового плану (дзеркало PlanWeek.maxStart на бекенді). */
    fun maxWeekStart(): LocalDate = currentWeekStart().plusWeeks(MAX_WEEKS_AHEAD)

    /** Найраніший тиждень, до якого можна гортати назад: найстаріший збережений план або поточний тиждень. */
    fun minWeekStart(): LocalDate {
        val earliest = _uiState.value.planHistory
            .mapNotNull { parseIsoDateOrNull(it.startDate) }
            .minOrNull()
            ?.let(::mondayOf)
        val current = currentWeekStart()
        return if (earliest != null && earliest.isBefore(current)) earliest else current
    }

    private fun selectedWeek(): LocalDate =
        parseIsoDateOrNull(_uiState.value.selectedWeekStart) ?: currentWeekStart()

    /**
     * Чому не можна скласти меню вибраного тижня з редагування профілю: тиждень куплено. Тоді кнопка
     * неактивна з підказкою одразу, а не діалогом «Тиждень уже куплено» після двох кроків.
     */
    fun generationLockedReason(): String? {
        val week = generationWeekOrNull() ?: return null
        val plan = _uiState.value.activePlan ?: return null
        val planWeek = parseIsoDateOrNull(plan.startDate)?.let(::mondayOf)?.toString()
        return WeekLocks.generationLockedReason(week, planWeek, plan.purchasedAt)
    }

    /** Тиждень для генерації: вибраний, якщо він не в минулому; інакше вирішує сервер. */
    private fun generationWeekOrNull(): String? {
        val week = selectedWeek()
        return if (week.isBefore(currentWeekStart()) || week.isAfter(maxWeekStart())) null else week.toString()
    }

    /** Початковий тиждень: поточний, якщо на нього є план; інакше наступний з планом; інакше тиждень за замовчуванням. */
    private fun initialWeekFor(plans: List<MealPlanSummaryResponse>): LocalDate {
        val weeksWithPlans = plans.filter { it.status != PlanStatus.INFEASIBLE }
            .mapNotNull { parseIsoDateOrNull(it.startDate)?.let(::mondayOf) }
            .toSet()
        val current = currentWeekStart()
        return when {
            current in weeksWithPlans -> current
            current.plusWeeks(1) in weeksWithPlans -> current.plusWeeks(1)
            else -> com.dietoptimizer.android.ui.components.defaultPlanWeekStart(LocalDate.now())
        }
    }

    /** Стрілки тижневої смуги: назад до найстарішого плану, вперед до поточного + 2 тижні. */
    fun shiftWeek(deltaWeeks: Int) {
        val target = selectedWeek().plusWeeks(deltaWeeks.toLong())
        if (target.isBefore(minWeekStart()) || target.isAfter(maxWeekStart())) return
        selectWeek(target)
    }

    fun isSelectedWeekPast(): Boolean = selectedWeek().isBefore(currentWeekStart())

    /** Банер «Скласти меню на наступний тиждень»: план вибраного тижня куплено, а наступний тиждень ще без плану. */
    fun canPlanNextWeek(): Boolean {
        val state = _uiState.value
        if (state.activePlan?.purchasedAt == null) return false
        val next = selectedWeek().plusWeeks(1)
        if (next.isBefore(currentWeekStart()) || next.isAfter(maxWeekStart())) return false
        return state.planHistory.none { summary ->
            summary.status != PlanStatus.INFEASIBLE && parseIsoDateOrNull(summary.startDate)?.let(::mondayOf) == next
        }
    }

    fun goToCurrentWeek() {
        if (selectedWeek() != currentWeekStart()) selectWeek(currentWeekStart())
    }

    /** Робить тиждень вибраним і завантажує його план (або порожній стан, якщо плану немає). */
    fun selectWeek(monday: LocalDate, dayOfWeek: Int? = null, onOpened: () -> Unit = {}) {
        val week = mondayOf(monday)
        planSwitchJob?.cancel()
        _uiState.update {
            // План іншого тижня одразу знімається з екрана: поки новий тиждень вантажиться, показується
            // завантаження, а не меню чи позначка «Я купив(ла)» попереднього тижня
            it.copy(selectedWeekStart = week.toString(), isSwitchingPlan = true, errorMessage = null,
                lastRefreshPricesResponse = null, pendingReplanProposal = null,
                activePlan = it.activePlan?.takeIf { p -> WeekLocks.weekOf(p) == week.toString() })
        }
        planSwitchJob = viewModelScope.launch {
            repository.getPlanForWeek(week.toString())
                .onSuccess { plan ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSwitchingPlan = false,
                            activePlan = plan,
                            selectedDayOfWeek = (dayOfWeek ?: initialDayFor(week.toString())).coerceIn(1, 7)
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

    /** Меню ⋮ біля тижневої смуги: видалити план вибраного тижня (куплений спершу повертає запаси на бекенді). */
    fun deleteSelectedWeekPlan() {
        val planId = _uiState.value.activePlan?.id ?: return
        deleteHistoryPlan(planId)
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

    /** Відкрити збережений план з історії: його тиждень стає вибраним. */
    fun openHistoryPlan(planId: Long, dayOfWeek: Int = 1, onOpened: () -> Unit = {}) {
        val summary = _uiState.value.planHistory.find { it.id == planId }
        val week = parseIsoDateOrNull(summary?.startDate)?.let(::mondayOf)
        if (week != null) {
            selectWeek(week, dayOfWeek, onOpened)
        } else {
            onOpened()
        }
    }

    fun deleteHistoryPlan(planId: Long) {
        viewModelScope.launch {
            repository.deletePlan(planId)
                .onSuccess {
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    val remaining = repository.getPlans().getOrDefault(_uiState.value.planHistory.filterNot { it.id == planId })
                    // Видалення купленого плану повертає запаси на бекенді: перечитуємо їх
                    val pantry = repository.getPantry().getOrDefault(_uiState.value.pantry)
                    val deletingActive = _uiState.value.activePlan?.id == planId
                    val current = _uiState.value.activePlan
                    val newActive = if (deletingActive) {
                        repository.getPlanForWeek(selectedWeek().toString()).getOrNull()
                    } else if (current?.id != null && current.purchasedAt == null) {
                        repository.getPlan(current.id).getOrNull() ?: current
                    } else {
                        current
                    }
                    _uiState.update {
                        it.copy(
                            planHistory = remaining,
                            pantry = pantry,
                            activePlan = newActive,
                            lastRefreshPricesResponse = null,
                            selectedDayOfWeek = if (deletingActive) initialDayFor(it.selectedWeekStart) else it.selectedDayOfWeek,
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

    /**
     * Бекенд перераховує кошики некуплених тижнів за поточними запасами: після зміни запасів перечитуємо
     * відкритий план, якщо він не куплений і користувач досі на тому ж тижні.
     */
    private suspend fun reloadActivePlanAfterPantryChange() {
        val plan = _uiState.value.activePlan ?: return
        if (plan.purchasedAt != null || plan.id == null) return
        val fresh = repository.getPlan(plan.id).getOrNull() ?: return
        _uiState.update {
            if (it.activePlan?.id != fresh.id) it
            else it.copy(activePlan = WeekLocks.planForSelectedWeek(it.selectedWeekStart, it.activePlan, fresh))
        }
    }

    /**
     * Червоний банер «Запаси змінилися» → «Перерахувати»: той самий діалог «Перерахувати меню?», що й після
     * «Оновити ціни» (ручні заміни страв скидаються).
     */
    fun proposeReplanAfterPantryChange(message: String) {
        val plan = _uiState.value.activePlan ?: return
        val planId = plan.id ?: return
        val total = plan.weekTotalUah()
        _uiState.update {
            it.copy(
                pendingReplanProposal = RefreshPricesResponse(
                    planId = planId,
                    previousTotalCostUah = total,
                    newTotalCostUah = total,
                    deltaCostUah = 0.0,
                    maxWeeklyBudgetUah = plan.budgetLimitUah ?: it.profile?.maxWeeklyBudgetUah,
                    exceedsBudget = true,
                    usedFallbackSnapshot = false,
                    warning = message,
                    replanProposed = true,
                    replanProposal = "$message. Перерахувати меню тижня в межах бюджету? Ручні заміни страв буде скинуто."
                )
            )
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
                    reloadActivePlanAfterPantryChange()
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSavingPantry = false, errorMessage = msg) }
                    }
                }
        }
    }

    /** Видаляє один запис запасів (зокрема прострочений); бекенд пише рух у журнал. */
    fun deletePantryItem(productId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPantry = true, errorMessage = null) }
            repository.deletePantryItem(productId)
                .onSuccess { updated ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(isSavingPantry = false, pantry = updated, infoMessage = "Запис видалено із запасів")
                    }
                    reloadActivePlanAfterPantryChange()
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

    /** «Страву успішно замінено…»: одноразова подія для екрана страви, не поле стану (див. [OneShotEvents]). */
    private val swapDone = OneShotEvents<String>()
    val swapDoneEvents: SharedFlow<String> = swapDone.events

    fun confirmMealSwap(planId: Long, itemId: Long, newRecipeId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSwapping = true, errorMessage = null) }
            repository.confirmSwap(planId, itemId, newRecipeId)
                .onSuccess { updatedPlan ->
                    val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isSwapping = false,
                            activePlan = WeekLocks.planForSelectedWeek(it.selectedWeekStart, it.activePlan, updatedPlan),
                            planHistory = history,
                            swapPreview = null,
                            pendingSwapRecipeId = null,
                            lastRefreshPricesResponse = null
                        )
                    }
                    swapDone.send(SWAP_DONE_MESSAGE)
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
                        // Користувач уже перейшов на інший тиждень: оновлюємо лише довідники, план не чіпаємо
                        if (state.activePlan?.id != resp.planId) {
                            return@update state.copy(isRefreshingPrices = false, products = products, recipes = recipes)
                        }
                        state.copy(
                            isRefreshingPrices = false,
                            // Куплений план: «Разом до сплати» і «Підсумок» лишаються сумою покупки,
                            // рядки: з цінами покупки й підказкою сьогоднішньої ціни
                            activePlan = WeekLocks.planForSelectedWeek(
                                state.selectedWeekStart, state.activePlan,
                                updatedPlan ?: state.activePlan.copy(shoppingCart = resp.shoppingCart)
                            ),
                            products = products,
                            recipes = recipes,
                            lastRefreshPricesResponse = resp,
                            // Нічого не змінилося: без діалогу, червоний банер з «Перерахувати» лишається
                            pendingReplanProposal = resp.takeIf { it.replanProposed && !it.purchased && !it.unchanged },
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
    /** «Бюджет замалий» → «Взяти найдешевший тиждень (X ₴)»: збережений тиждень стає планом із BUDGET_EXCEEDED. */
    fun acceptCheapestWeek() {
        val report = _uiState.value.activePlan?.infeasibilityReport ?: return
        val planId = report.cheapestPlanId ?: return
        if (_uiState.value.isGeneratingPlan) return
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingPlan = true, errorMessage = null) }
            repository.acceptCheapest(planId)
                .onSuccess { plan ->
                    val history = repository.getPlans().getOrDefault(_uiState.value.planHistory)
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    _uiState.update {
                        it.copy(
                            isGeneratingPlan = false,
                            activePlan = WeekLocks.planForSelectedWeek(it.selectedWeekStart, it.activePlan, plan),
                            planHistory = history,
                            infoMessage = "Взято найдешевший тиждень за ${formatPrice(plan.weekTotalUah())}, понад бюджет"
                        )
                    }
                }
                .onFailure { err ->
                    if (err is PlanPurchasedException) {
                        _uiState.update { it.copy(isGeneratingPlan = false, purchasedPlanNotice = err.message) }
                        return@onFailure
                    }
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isGeneratingPlan = false, errorMessage = msg) }
                    }
                }
        }
    }

    /** «Збільшити бюджет до N ₴ і скласти»: зберігає профіль з новим бюджетом і складає меню того ж тижня. */
    fun raiseBudgetAndGenerate(budgetUah: Double? = null, onResult: ((PlanStatus) -> Unit)? = null) {
        val state = _uiState.value
        val plan = state.activePlan ?: return
        // Бюджет із кнопки «Оновити ціни» (план понад бюджет) або з відповіді «Бюджет замалий»
        val newBudget = (budgetUah ?: plan.infeasibilityReport?.suggestedBudgetUah)?.roundToInt() ?: return
        val profile = state.profile ?: return
        if (state.isGeneratingPlan) return
        val week = parseIsoDateOrNull(plan.startDate)?.let(::mondayOf)?.toString() ?: generationWeekOrNull()
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingPlan = true, errorMessage = null, lastRefreshPricesResponse = null) }
            val request = ProfileDraft.fromResponse(profile).copy(maxWeeklyBudgetUah = newBudget).toRequest()
            val update = repository.updateProfile(request)
            if (update.isFailure) {
                handleAuthenticatedFailure(update.exceptionOrNull() ?: Exception()) { msg ->
                    _uiState.update { it.copy(isGeneratingPlan = false, errorMessage = msg) }
                }
                return@launch
            }
            val saved = update.getOrThrow()
            profileRevision++
            _uiState.update { it.copy(profile = saved, profileDraft = ProfileDraft.fromResponse(saved)) }
            requestPlanGeneration(startDate = week) { status -> onResult?.invoke(status) }
        }
    }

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
                                activePlan = WeekLocks.planForSelectedWeek(state.selectedWeekStart, state.activePlan, plan),
                                planHistory = history,
                                lastRefreshPricesResponse = null,
                                infoMessage = "Меню перераховано: нова вартість ${formatPrice(plan.weekTotalUah())} " +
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

    /** «Перерахувати меню?» → «Залишити»: меню й кошик лишаються, попередження про бюджет лишається в кошику. */
    fun declineReplan() {
        _uiState.update { it.copy(pendingReplanProposal = null) }
    }

    /** Знову показати діалог «Перерахувати меню?» для останньої відповіді «Оновити ціни». */
    fun reopenReplanProposal() {
        _uiState.update { state ->
            state.copy(pendingReplanProposal = state.lastRefreshPricesResponse?.takeIf { it.replanProposed && !it.purchased })
        }
    }

    /** Позначка «Я купив(ла)»: бекенд оновлює запаси за журналом, тож після відповіді перечитуємо їх. */
    fun setPlanPurchased(planId: Long, purchased: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSettingPurchased = true, errorMessage = null) }
            repository.setPurchased(planId, purchased)
                .onSuccess { plan ->
                    if (!_uiState.value.isLoggedIn) return@onSuccess
                    repository.getPantry().onSuccess { pantry -> _uiState.update { it.copy(pantry = pantry) } }
                    _uiState.update {
                        it.copy(
                            isSettingPurchased = false,
                            activePlan = WeekLocks.planForSelectedWeek(it.selectedWeekStart, it.activePlan, plan),
                            lastRefreshPricesResponse = null,
                            infoMessage = if (purchased) {
                                "Кошик позначено як куплений: запаси оновлено, «Оновити ціни» більше не змінює меню й кошик"
                            } else {
                                "Позначку «Я купив(ла)» знято, запаси повернуто"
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
                    reloadActivePlanAfterPantryChange()
                }
                .onFailure { err ->
                    handleAuthenticatedFailure(err) { msg ->
                        _uiState.update { it.copy(isSavingPantry = false, errorMessage = msg) }
                    }
                }
        }
    }

    fun estimateRecipeCostUah(recipeId: Long): Double {
        val recipe = _uiState.value.recipes.find { it.id == recipeId } ?: return 0.0
        val productsById = _uiState.value.products.associateBy { it.id }
        var sum = 0.0
        // Вартість страви: за опорною ціною за кг (найдешевша свіжа пропозиція або ціна каталогу)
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
        /** На скільки тижнів уперед можна скласти план (як PlanWeek.MAX_WEEKS_AHEAD на бекенді). */
        const val MAX_WEEKS_AHEAD = 2L
    }

    class Factory(private val repository: DietRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DietViewModel(repository) as T
        }
    }
}

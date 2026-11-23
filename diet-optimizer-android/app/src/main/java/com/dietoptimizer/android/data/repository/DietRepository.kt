package com.dietoptimizer.android.data.repository

import com.dietoptimizer.android.BuildConfig
import com.dietoptimizer.android.data.local.CalculatorPrefs
import com.dietoptimizer.android.data.local.TokenStore
import com.dietoptimizer.android.data.remote.*
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import retrofit2.HttpException
import java.io.IOException

class SessionExpiredException : Exception("Сесія закінчилася. Увійдіть ще раз")

class EmailNotVerifiedException(
    val email: String,
    val resendCooldownSeconds: Int = 0,
    val codeSent: Boolean = false,
    message: String = "Підтвердіть електронну пошту за допомогою 6-значного коду"
) : Exception(message)

class VerificationLockedException(
    val email: String?,
    val retryAfterSeconds: Int,
    message: String
) : Exception(message)

class DietRepository(
    private val api: DietApiService,
    private val tokenStore: TokenStore,
    private val calculatorPrefs: CalculatorPrefs,
    private val gson: Gson,
    private val sessionExpiredFlow: MutableSharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)
) {
    val tokenFlow: Flow<String?> = tokenStore.tokenFlow
    val emailFlow: Flow<String?> = tokenStore.emailFlow
    val sessionExpiredEvents: SharedFlow<Unit> = sessionExpiredFlow.asSharedFlow()

    suspend fun loadInitialToken(): String? = tokenStore.loadInitialToken()

    suspend fun logout() {
        val currentRefresh = tokenStore.getRefreshTokenBlocking()
        try {
            api.logout(LogoutRequest(currentRefresh))
        } catch (_: Exception) {
            // Best-effort remote logout
        }
        tokenStore.clearSession()
    }

    suspend fun register(email: String, password: String): Result<RegisterResponse> {
        val trimmedEmail = email.trim()
        return authFlowCall(trimmedEmail) {
            api.register(RegisterRequest(trimmedEmail, password))
        }
    }

    suspend fun verifyEmail(email: String, code: String): Result<AuthResponse> {
        val trimmedEmail = email.trim()
        return authFlowCall(trimmedEmail) {
            val resp = api.verifyEmail(VerifyEmailRequest(trimmedEmail, code.trim()))
            tokenStore.saveSession(resp.resolvedAccessToken(), resp.refreshToken, resp.email)
            resp
        }
    }

    suspend fun resendCode(email: String): Result<RegisterResponse> {
        val trimmedEmail = email.trim()
        return authFlowCall(trimmedEmail) {
            api.resendCode(ResendCodeRequest(trimmedEmail))
        }
    }

    suspend fun login(email: String, password: String): Result<AuthResponse> {
        val trimmedEmail = email.trim()
        return authFlowCall(trimmedEmail) {
            val resp = api.login(LoginRequest(trimmedEmail, password))
            tokenStore.saveSession(resp.resolvedAccessToken(), resp.refreshToken, resp.email)
            resp
        }
    }

    private suspend fun <T> authFlowCall(email: String, block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: HttpException) {
            val parsed = parseBackendError(e)
            when {
                e.code() == 403 && parsed?.code == "EMAIL_NOT_VERIFIED" -> Result.failure(
                    EmailNotVerifiedException(
                        email = email,
                        resendCooldownSeconds = parsed.resendCooldownSeconds ?: 0,
                        codeSent = parsed.codeSent ?: false,
                        message = parsed.error ?: "Підтвердіть електронну пошту за допомогою 6-значного коду"
                    )
                )
                e.code() == 429 && parsed?.code == "VERIFICATION_LOCKED" -> Result.failure(
                    VerificationLockedException(
                        email = email,
                        retryAfterSeconds = parsed.retryAfterSeconds ?: 180,
                        message = parsed.error ?: "Забагато невірних спроб. Спробуйте пізніше"
                    )
                )
                else -> Result.failure(Exception(formatHttpError(e, parsed)))
            }
        } catch (_: IOException) {
            Result.failure(Exception(connectionErrorMessage()))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Сталася невідома помилка"))
        }
    }

    suspend fun deleteAccount(password: String): Result<Unit> = safeCall {
        val response = api.deleteAccount(DeleteAccountRequest(password))
        if (!response.isSuccessful) {
            throw HttpException(response)
        }
        tokenStore.clearSession()
        calculatorPrefs.clear()
    }

    suspend fun exportUserData(): Result<String> = safeCall {
        val rawJson = api.exportUserData().string()
        try {
            val prettyGson = GsonBuilder().setPrettyPrinting().create()
            prettyGson.toJson(JsonParser.parseString(rawJson))
        } catch (_: Exception) {
            rawJson
        }
    }

    suspend fun getProfile(): Result<ProfileResponse?> = safeCall {
        try {
            api.getProfile()
        } catch (e: HttpException) {
            if (e.code() == 404) null else throw e
        }
    }

    suspend fun updateProfile(request: ProfileRequest): Result<ProfileResponse> = safeCall {
        api.updateProfile(request)
    }

    suspend fun getPantry(): Result<List<PantryItemResponse>> = safeCall { api.getPantry() }

    suspend fun updatePantry(items: List<PantryItemRequest>): Result<List<PantryItemResponse>> = safeCall {
        api.updatePantry(PantryUpdateRequest(items))
    }

    suspend fun clearPantry(): Result<Unit> = safeCall {
        val response = api.clearPantry()
        if (!response.isSuccessful) {
            throw HttpException(response)
        }
    }

    suspend fun getProducts(query: String? = null): Result<List<ProductResponse>> = safeCall {
        api.getProducts(query)
    }

    suspend fun getRecipes(
        mealType: MealType? = null,
        prepType: PrepType? = null,
        tag: String? = null
    ): Result<List<RecipeResponse>> = safeCall {
        api.getRecipes(mealType, prepType, tag)
    }

    suspend fun generatePlan(startDate: String? = null): Result<MealPlanResponse> = safeCall {
        api.generatePlan(GeneratePlanRequest(startDate))
    }

    suspend fun getPlans(): Result<List<MealPlanSummaryResponse>> = safeCall { api.getPlans() }

    suspend fun getPlan(id: Long): Result<MealPlanResponse> = safeCall { api.getPlan(id) }

    suspend fun deletePlan(id: Long): Result<Unit> = safeCall {
        val response = api.deletePlan(id)
        if (!response.isSuccessful) {
            throw HttpException(response)
        }
    }

    suspend fun previewSwap(planId: Long, itemId: Long, newRecipeId: Long): Result<SwapPreviewResponse> = safeCall {
        api.previewSwap(planId, itemId, SwapRecipeRequest(newRecipeId))
    }

    suspend fun confirmSwap(planId: Long, itemId: Long, newRecipeId: Long): Result<MealPlanResponse> = safeCall {
        api.confirmSwap(planId, itemId, SwapRecipeRequest(newRecipeId))
    }

    suspend fun refreshCartPrices(planId: Long): Result<RefreshPricesResponse> = safeCall {
        api.refreshCartPrices(planId)
    }

    suspend fun carryOverLeftovers(planId: Long): Result<CarryOverLeftoversResponse> = safeCall {
        api.carryOverLeftovers(planId)
    }

    private suspend fun <T> safeCall(
        handleUnauthorized: Boolean = true,
        block: suspend () -> T
    ): Result<T> {
        return try {
            Result.success(block())
        } catch (e: HttpException) {
            if (handleUnauthorized && e.code() == 401) {
                tokenStore.clearSession()
                sessionExpiredFlow.tryEmit(Unit)
                return Result.failure(SessionExpiredException())
            }
            val parsed = parseBackendError(e)
            Result.failure(Exception(formatHttpError(e, parsed)))
        } catch (_: IOException) {
            Result.failure(Exception(connectionErrorMessage()))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Сталася невідома помилка"))
        }
    }

    private fun connectionErrorMessage(): String =
        "Не вдалося підключитися до сервера. Перевірте, чи запущений бекенд (${BuildConfig.BASE_URL.trimEnd('/')})."

    private fun parseBackendError(e: HttpException): BackendErrorResponse? {
        val rawBody = try {
            e.response()?.errorBody()?.string()
        } catch (_: Exception) {
            null
        }
        if (rawBody.isNullOrBlank()) return null
        return try {
            gson.fromJson(rawBody, BackendErrorResponse::class.java)
        } catch (_: Exception) {
            null
        }
    }

    private fun formatHttpError(e: HttpException, parsed: BackendErrorResponse?): String {
        val details = parsed?.details?.values?.joinToString("; ")
        if (!details.isNullOrBlank()) {
            return details
        }
        if (!parsed?.error.isNullOrBlank()) {
            return translateCommonError(parsed.error!!)
        }
        return when (e.code()) {
            400 -> "Некоректні дані запиту"
            401, 403 -> "Невірні облікові дані або сесія закінчилася"
            404 -> "Запитаний ресурс не знайдено"
            409 -> "Користувач із таким email вже зареєстрований"
            429 -> "Забагато запитів. Спробуйте за хвилину"
            else -> "Помилка сервера (${e.code()})"
        }
    }

    private fun translateCommonError(msg: String): String = when {
        msg.contains("Invalid email or password", ignoreCase = true) -> "Невірний email або пароль"
        msg.contains("already registered", ignoreCase = true) -> "Цей email вже зареєстровано"
        msg.contains("Nutrition profile must be configured", ignoreCase = true) -> "Спочатку налаштуйте профіль харчування"
        else -> msg
    }
}

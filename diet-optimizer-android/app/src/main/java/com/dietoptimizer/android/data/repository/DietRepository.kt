package com.dietoptimizer.android.data.repository

import com.dietoptimizer.android.data.local.TokenStore
import com.dietoptimizer.android.data.remote.*
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import retrofit2.HttpException
import java.io.IOException

class DietRepository(
    private val api: DietApiService,
    private val tokenStore: TokenStore,
    private val gson: Gson
) {
    val tokenFlow: Flow<String?> = tokenStore.tokenFlow
    val emailFlow: Flow<String?> = tokenStore.emailFlow

    suspend fun loadInitialToken(): String? = tokenStore.loadInitialToken()

    suspend fun logout() {
        tokenStore.clearSession()
    }

    suspend fun register(email: String, password: String): Result<AuthResponse> = safeCall {
        val resp = api.register(RegisterRequest(email.trim(), password))
        tokenStore.saveSession(resp.token, resp.email)
        resp
    }

    suspend fun login(email: String, password: String): Result<AuthResponse> = safeCall {
        val resp = api.login(LoginRequest(email.trim(), password))
        tokenStore.saveSession(resp.token, resp.email)
        resp
    }

    suspend fun getProfile(): Result<ProfileResponse> = safeCall { api.getProfile() }

    suspend fun updateProfile(request: ProfileRequest): Result<ProfileResponse> = safeCall {
        api.updateProfile(request)
    }

    suspend fun getPantry(): Result<List<PantryItemResponse>> = safeCall { api.getPantry() }

    suspend fun updatePantry(items: List<PantryItemRequest>): Result<List<PantryItemResponse>> = safeCall {
        api.updatePantry(PantryUpdateRequest(items))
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

    private suspend fun <T> safeCall(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: HttpException) {
            Result.failure(Exception(parseHttpError(e)))
        } catch (e: IOException) {
            Result.failure(Exception("Не вдалося підключитися до сервера. Перевірте, чи запущений бекенд (10.0.2.2:8080)."))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Сталася невідома помилка"))
        }
    }

    private fun parseHttpError(e: HttpException): String {
        val rawBody = try {
            e.response()?.errorBody()?.string()
        } catch (_: Exception) {
            null
        }
        if (!rawBody.isNullOrBlank()) {
            try {
                val parsed = gson.fromJson(rawBody, BackendErrorResponse::class.java)
                val details = parsed?.details?.values?.joinToString("; ")
                if (!details.isNullOrBlank()) {
                    return details
                }
                if (!parsed?.error.isNullOrBlank()) {
                    return translateCommonError(parsed.error!!)
                }
            } catch (_: Exception) {
                // fallback below
            }
        }
        return when (e.code()) {
            400 -> "Некоректні дані запиту"
            401, 403 -> "Невірні облікові дані або сесія закінчилася"
            404 -> "Запитаний ресурс не знайдено"
            409 -> "Користувач із таким email вже зареєстрований"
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

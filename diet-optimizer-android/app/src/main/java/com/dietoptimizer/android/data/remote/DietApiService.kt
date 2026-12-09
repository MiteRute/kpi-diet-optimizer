package com.dietoptimizer.android.data.remote

import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.*

interface DietApiService {

    @POST("api/auth/register")
    suspend fun register(@Body request: RegisterRequest): RegisterResponse

    @POST("api/auth/verify-email")
    suspend fun verifyEmail(@Body request: VerifyEmailRequest): AuthResponse

    @POST("api/auth/resend-code")
    suspend fun resendCode(@Body request: ResendCodeRequest): RegisterResponse

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): AuthResponse

    @POST("api/auth/google")
    suspend fun loginWithGoogle(@Body request: GoogleAuthRequest): AuthResponse

    @POST("api/auth/refresh")
    fun refreshTokenSync(@Body request: RefreshTokenRequest): Call<AuthResponse>

    @POST("api/auth/logout")
    suspend fun logout(@Body request: LogoutRequest): Response<Unit>

    @GET("api/users/me")
    suspend fun getMe(): UserMeResponse

    @HTTP(method = "DELETE", path = "api/users/me", hasBody = true)
    suspend fun deleteAccount(@Body request: DeleteAccountRequest): Response<Unit>

    @GET("api/users/me/export")
    suspend fun exportUserData(): ResponseBody

    @GET("api/profile")
    suspend fun getProfile(): ProfileResponse

    @PUT("api/profile")
    suspend fun updateProfile(@Body request: ProfileRequest): ProfileResponse

    @GET("api/pantry")
    suspend fun getPantry(): List<PantryItemResponse>

    @PUT("api/pantry")
    suspend fun updatePantry(@Body request: PantryUpdateRequest): List<PantryItemResponse>

    @DELETE("api/pantry")
    suspend fun clearPantry(): Response<Unit>

    @DELETE("api/pantry/{productId}")
    suspend fun deletePantryItem(@Path("productId") productId: Long): List<PantryItemResponse>

    @GET("api/products")
    suspend fun getProducts(@Query("q") query: String? = null): List<ProductResponse>

    @GET("api/recipes")
    suspend fun getRecipes(
        @Query("mealType") mealType: MealType? = null,
        @Query("prepType") prepType: PrepType? = null,
        @Query("tag") tag: String? = null
    ): List<RecipeResponse>

    @POST("api/plans/generate")
    suspend fun generatePlan(@Body request: GeneratePlanRequest = GeneratePlanRequest()): MealPlanResponse

    @GET("api/plans")
    suspend fun getPlans(): List<MealPlanSummaryResponse>

    /** План тижня (204 = на тиждень плану немає). */
    @GET("api/plans/by-week")
    suspend fun getPlanForWeek(@Query("startDate") startDate: String): Response<MealPlanResponse>

    @GET("api/plans/{id}")
    suspend fun getPlan(@Path("id") id: Long): MealPlanResponse

    @DELETE("api/plans/{id}")
    suspend fun deletePlan(@Path("id") id: Long): Response<Unit>

    @POST("api/plans/{id}/items/{itemId}/swap-preview")
    suspend fun previewSwap(
        @Path("id") planId: Long,
        @Path("itemId") itemId: Long,
        @Body request: SwapRecipeRequest
    ): SwapPreviewResponse

    @PUT("api/plans/{id}/items/{itemId}")
    suspend fun confirmSwap(
        @Path("id") planId: Long,
        @Path("itemId") itemId: Long,
        @Body request: SwapRecipeRequest
    ): MealPlanResponse

    @POST("api/plans/{id}/cart/refresh-prices")
    suspend fun refreshCartPrices(@Path("id") planId: Long): RefreshPricesResponse

    @POST("api/plans/{id}/accept-cheapest")
    suspend fun acceptCheapest(@Path("id") planId: Long): MealPlanResponse

    @POST("api/plans/{id}/replan")
    suspend fun replanWeek(@Path("id") planId: Long): MealPlanResponse

    @PUT("api/plans/{id}/purchased")
    suspend fun setPurchased(@Path("id") planId: Long, @Body request: PurchasedRequest): MealPlanResponse
}

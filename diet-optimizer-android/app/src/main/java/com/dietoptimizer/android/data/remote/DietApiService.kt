package com.dietoptimizer.android.data.remote

import retrofit2.Response
import retrofit2.http.*

interface DietApiService {

    @POST("api/auth/register")
    suspend fun register(@Body request: RegisterRequest): AuthResponse

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): AuthResponse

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

    @POST("api/plans/{id}/carry-over-leftovers")
    suspend fun carryOverLeftovers(@Path("id") planId: Long): CarryOverLeftoversResponse
}

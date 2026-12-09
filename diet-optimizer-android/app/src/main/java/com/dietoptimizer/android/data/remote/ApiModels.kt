package com.dietoptimizer.android.data.remote

import com.google.gson.annotations.SerializedName

// ==================== Enums ====================

enum class MealType {
    BREAKFAST,
    LUNCH,
    DINNER,
    SNACK
}

enum class PrepType {
    READY_MADE,
    SEMI_FINISHED,
    FROM_SCRATCH
}

enum class PlanStatus {
    FEASIBLE,
    INFEASIBLE
}

enum class ShelfLifeCategory {
    SHORT,
    MEDIUM,
    LONG
}

// ==================== Auth ====================

data class RegisterRequest(
    val email: String,
    val password: String
)

data class RegisterResponse(
    val requiresVerification: Boolean = true,
    val email: String,
    val resendCooldownSeconds: Int = 60,
    val codeSent: Boolean = true
)

data class VerifyEmailRequest(
    val email: String,
    val code: String
)

data class ResendCodeRequest(
    val email: String
)

data class RefreshTokenRequest(
    val refreshToken: String
)

data class LogoutRequest(
    val refreshToken: String? = null
)

data class DeleteAccountRequest(
    val password: String? = null,
    val confirmationText: String? = null
)

data class LoginRequest(
    val email: String,
    val password: String
)

data class GoogleAuthRequest(
    val idToken: String
)

data class UserMeResponse(
    val id: Long,
    val email: String,
    val role: String,
    val emailVerified: Boolean = true,
    val hasPassword: Boolean = true
)

data class AuthResponse(
    val accessToken: String? = null,
    val token: String? = null,
    val refreshToken: String? = null,
    val userId: Long,
    val email: String,
    val role: String,
    val hasPassword: Boolean = true
) {
    fun resolvedAccessToken(): String = accessToken?.takeIf { it.isNotBlank() } ?: token.orEmpty()
}

// ==================== Profile ====================

data class ProfileRequest(
    val targetCalories: Int,
    val minProtein: Int,
    val maxProtein: Int,
    val minFat: Int,
    val maxFat: Int,
    val minCarbs: Int,
    val maxCarbs: Int,
    val maxWeeklyBudgetUah: Double,
    val maxCookTimeMin: Int,
    val mealsPerDay: Int,
    val allowedPrepTypes: Set<PrepType>,
    val excludedProductIds: Set<Long>,
    val priorityCost: Int,
    val priorityMacros: Int,
    val priorityTime: Int,
    val priorityVariety: Int
)

data class ProfileResponse(
    val id: Long,
    val userId: Long,
    val targetCalories: Int,
    val minProtein: Int,
    val maxProtein: Int,
    val minFat: Int,
    val maxFat: Int,
    val minCarbs: Int,
    val maxCarbs: Int,
    val maxWeeklyBudgetUah: Double,
    val maxCookTimeMin: Int,
    val mealsPerDay: Int,
    val allowedPrepTypes: Set<PrepType> = emptySet(),
    val excludedProductIds: Set<Long> = emptySet(),
    val priorityCost: Int,
    val priorityMacros: Int,
    val priorityTime: Int,
    val priorityVariety: Int
)

// ==================== Pantry ====================

data class PantryItemRequest(
    val productId: Long,
    val quantityG: Int
)

data class PantryUpdateRequest(
    val items: List<PantryItemRequest>
)

data class PantryItemResponse(
    val id: Long,
    val productId: Long,
    val productName: String,
    val packageSizeG: Int,
    val quantityG: Int,
    /** ISO дата-час додавання; від неї рахується термін придатності. */
    val addedAt: String? = null,
    /** ISO дата-час, коли запас стає непридатним; null = без терміну. */
    val expiresAt: String? = null,
    /** Термін минув: у розрахунку меню не враховується. */
    val expired: Boolean = false
)

// ==================== Catalog ====================

data class ProductResponse(
    val id: Long,
    val name: String,
    val packageSizeG: Int,
    val priceUah: Double,
    val caloriesPer100g: Double,
    val proteinPer100g: Double,
    val fatPer100g: Double,
    val carbsPer100g: Double,
    val fiberPer100g: Double = 0.0,
    val priceUpdatedAt: String?,
    val source: String?,
    @SerializedName("isPriceStale")
    val isPriceStale: Boolean = false,
    @SerializedName("isPerishable")
    val isPerishable: Boolean = false,
    val shelfLifeCategory: ShelfLifeCategory? = null,
    val displayUnit: String = "г",
    val unitWeightG: Int = 1,
    val allergenTags: List<String> = emptyList(),
    /** Опорна ціна за кг: найдешевша свіжа пропозиція магазину, інакше ціна каталогу. */
    val referencePricePerKgUah: Double? = null
) {
    fun effectiveShelfLife(): ShelfLifeCategory =
        shelfLifeCategory ?: if (isPerishable) ShelfLifeCategory.SHORT else ShelfLifeCategory.LONG
}

data class RecipeIngredientResponse(
    val productId: Long,
    val productName: String,
    val amountG: Int
)

data class RecipeResponse(
    val id: Long,
    val name: String,
    val mealType: MealType,
    val prepType: PrepType,
    val cookTimeMin: Int,
    val portionWeightG: Int,
    val tags: List<String> = emptyList(),
    val calories: Double,
    val protein: Double,
    val fat: Double,
    val carbs: Double,
    val fiberG: Double = 0.0,
    val ingredients: List<RecipeIngredientResponse> = emptyList(),
    val estimatedCostUah: Double? = null
)

// ==================== Meal Plans & Cart ====================

data class GeneratePlanRequest(
    val startDate: String? = null
)

data class PlanWarningDto(
    val code: String,
    val message: String,
    val dayOfWeek: Int? = null,
    val recipeId: Long? = null,
    val productId: Long? = null
)

data class InfeasibilityReportDto(
    val primaryReason: String,
    val estimatedMinBudgetUah: Double? = null,
    val userMaxBudgetUah: Double? = null,
    val secondaryFactors: List<String> = emptyList(),
    val suggestions: List<String> = emptyList(),
    /** true: решатель не знайшов жодного тижня за відведений час, нерозв'язність не доведена: «Спробувати ще раз». */
    val timedOut: Boolean = false,
    /** true: найдешевший знайдений тиждень (без КБЖВ і різноманітності) дорожчий за бюджет: «Бюджет замалий». */
    val budgetTooSmall: Boolean = false,
    val cheapestWeekCostUah: Double? = null,
    /** Мінімум × 1,15, вгору до 100 ₴: «Збільшити бюджет до N ₴ і скласти». */
    val suggestedBudgetUah: Double? = null,
    /** Збережений прихований найдешевший тиждень для «Взяти найдешевший тиждень». */
    val cheapestPlanId: Long? = null
)

data class MealPlanItemResponse(
    val id: Long,
    val dayOfWeek: Int,
    val mealType: MealType,
    val slotIndex: Int,
    val recipeId: Long,
    val recipeName: String,
    val prepType: PrepType,
    val cookTimeMin: Int,
    val portionWeightG: Int,
    val calories: Double,
    val protein: Double,
    val fat: Double,
    val carbs: Double,
    val fiberG: Double = 0.0,
    val ingredientAdjustments: Map<Long, Int> = emptyMap()
)

data class MealPlanDayResponse(
    val dayOfWeek: Int,
    val calories: Double,
    val protein: Double,
    val fat: Double,
    val carbs: Double,
    val fiberG: Double = 0.0
)

/** Конкретний товар магазину в рядку кошика; offerId = null: упаковка каталогу. */
data class CartOfferLineResponse(
    val offerId: Long? = null,
    val title: String,
    val packageSizeG: Int,
    val unitPriceUah: Double,
    val oldPriceUah: Double? = null,
    @SerializedName("isPromo")
    val isPromo: Boolean = false,
    val packagesToBuy: Int,
    val totalCostUah: Double,
    @SerializedName("isPriceStale")
    val isPriceStale: Boolean = false,
    @SerializedName("isWeighted")
    val isWeighted: Boolean = false,
    /** Сторінка товару Сільпо (https://silpo.ua/product/<slug>); null: резерв каталогу. */
    val productUrl: String? = null,
    /** Лише після «Оновити ціни» купленого плану: сьогоднішня ціна тієї ж пропозиції. */
    val currentPriceUah: Double? = null,
    /** Орієнтовна ціна каталогу, а не товар Сільпо: сірим, з позначкою, без посилання. */
    @SerializedName("isCatalogFallback")
    val isCatalogFallback: Boolean = false
)

/**
 * Рядок кошика: продукт і куплені пропозиції [offers]. [packageSizeG]/[unitPriceUah] null,
 * коли куплено кілька різних пропозицій.
 */
/**
 * Залишок менше 20 г (20 мл) у кошику не показується і вважається з'їденим (як на бекенді: такі залишки
 * не потрапляють у запаси, `MealPlanService.MIN_PANTRY_LEFTOVER_G`).
 */
const val MIN_VISIBLE_LEFTOVER_G = 20

data class ShoppingCartItemResponse(
    val id: Long? = null,
    val productId: Long,
    val productName: String,
    val packageSizeG: Int? = null,
    val unitPriceUah: Double? = null,
    val packagesToBuy: Int,
    val totalNeededG: Int,
    val pantryUsedG: Int,
    val leftoverG: Int,
    val totalCostUah: Double,
    @SerializedName("isPriceStale")
    val isPriceStale: Boolean = false,
    @SerializedName("isPerishable")
    val isPerishable: Boolean = false,
    val shelfLifeCategory: ShelfLifeCategory? = null,
    val displayUnit: String = "г",
    val unitWeightG: Int = 1,
    @SerializedName("isWeighted")
    val isWeighted: Boolean = false,
    /** Куплено грамів (сума упаковок усіх пропозицій). */
    val purchasedG: Int? = null,
    val offers: List<CartOfferLineResponse> = emptyList()
) {
    fun effectiveShelfLife(): ShelfLifeCategory =
        shelfLifeCategory ?: if (isPerishable) ShelfLifeCategory.SHORT else ShelfLifeCategory.LONG

    /** Залишок, який показуємо: менше [MIN_VISIBLE_LEFTOVER_G] вважається з'їденим (0). */
    fun visibleLeftoverG(): Int = if (leftoverG < MIN_VISIBLE_LEFTOVER_G) 0 else leftoverG

    /** Куплені грами: з сервера, або (старі відповіді) упаковки × розмір. */
    fun boughtGrams(): Int = purchasedG
        ?: offers.sumOf { it.packageSizeG * it.packagesToBuy }.takeIf { offers.isNotEmpty() }
        ?: packagesToBuy * (packageSizeG ?: 0)
}

data class MealPlanSummaryResponse(
    val id: Long,
    val startDate: String,
    val status: PlanStatus,
    val totalCostUah: Double,
    val avgCalories: Double,
    val avgProtein: Double,
    val avgFat: Double,
    val avgCarbs: Double,
    val totalCookTimeMin: Int,
    val createdAt: String? = null
)

data class MealPlanResponse(
    val id: Long? = null,
    val startDate: String,
    val status: PlanStatus,
    val totalCostUah: Double,
    val budgetLimitUah: Double? = null,
    val avgCalories: Double,
    val avgProtein: Double,
    val avgFat: Double,
    val avgCarbs: Double,
    val avgDailyFiberG: Double = 0.0,
    val avgDailyTefKcal: Double = 0.0,
    val avgDailyEffectiveKcal: Double = 0.0,
    val totalCookTimeMin: Int,
    val warnings: List<PlanWarningDto> = emptyList(),
    val infeasibilityReport: InfeasibilityReportDto? = null,
    val items: List<MealPlanItemResponse> = emptyList(),
    val days: List<MealPlanDayResponse> = emptyList(),
    val shoppingCart: List<ShoppingCartItemResponse> = emptyList(),
    val createdAt: String? = null,
    /** Позначка «Я купив(ла)»: null, кошик ще не куплено. */
    val purchasedAt: String? = null,
    /** «Сільпо, Одеса, вул. Євгена Танцюри, 51»: звідки ціни кошика; null: ціни каталогу. */
    val priceSource: String? = null,
    /** Найдешевший тиждень, свідомо взятий понад бюджет: «Оновити ціни» не пропонує перерахунок. */
    val acceptedOverBudget: Boolean = false
)

/**
 * Вартість тижня: одне джерело для «Підсумку», «Кошика» і «Меню». Сума рядків кошика (як на сервері,
 * `MealPlan.cartTotalUah`), тож навіть план із підміненими рядками не покаже двох різних сум.
 */
fun MealPlanResponse.weekTotalUah(): Double =
    if (shoppingCart.isEmpty()) totalCostUah
    else Math.round(shoppingCart.sumOf { it.totalCostUah } * 100) / 100.0

data class PurchasedRequest(
    val purchased: Boolean
)

data class SwapRecipeRequest(
    val newRecipeId: Long
)

data class DailyMacrosDto(
    val calories: Double,
    val protein: Double,
    val fat: Double,
    val carbs: Double
)

data class SwapPreviewResponse(
    val itemId: Long,
    val dayOfWeek: Int,
    val currentRecipeId: Long,
    val currentRecipeName: String,
    val newRecipeId: Long,
    val newRecipeName: String,
    val currentDayMacros: DailyMacrosDto,
    val newDayMacros: DailyMacrosDto,
    val deltaDayMacros: DailyMacrosDto,
    val currentWeeklyCostUah: Double,
    val newWeeklyCostUah: Double,
    val deltaWeeklyCostUah: Double,
    val currentTotalLeftoverG: Int,
    val newTotalLeftoverG: Int,
    val deltaTotalLeftoverG: Int,
    val perishableLeftoverGrams: Int = 0,
    val perishableLeftoverDeltaGrams: Int = 0,
    val exceedsBudget: Boolean,
    val projectedCart: List<ShoppingCartItemResponse> = emptyList(),
    /** Порушення меж плану після заміни (ккал дня ±8 %, час готування, ліміт повторів); заміна дозволена. */
    val violations: List<PlanWarningDto> = emptyList()
)

data class RefreshPricesResponse(
    val planId: Long,
    val previousTotalCostUah: Double,
    val newTotalCostUah: Double,
    val deltaCostUah: Double,
    val maxWeeklyBudgetUah: Double? = null,
    val exceedsBudget: Boolean,
    val usedFallbackSnapshot: Boolean,
    val warning: String? = null,
    val shoppingCart: List<ShoppingCartItemResponse> = emptyList(),
    /** Зміни підбору упаковок, напр. «Гречка: 1000 г × 2 → 850 г × 2». */
    val packageChanges: List<String> = emptyList(),
    /** true: ціни перевищили бюджет; меню не змінено, сервер пропонує перерахувати ([replanProposal]). */
    val replanProposed: Boolean = false,
    val replanProposal: String? = null,
    /** true: план куплено: оновлено лише показані ціни, у БД нічого не змінилося. */
    val purchased: Boolean = false,
    /** План, взятий понад бюджет: замість «Перерахувати меню?» кнопка «Збільшити бюджет до N ₴ і скласти». */
    val suggestedBudgetUah: Double? = null,
    /** Було = стало (підсумок, ціни, упаковки): діалог «Перерахувати меню?» не відкривається сам. */
    val unchanged: Boolean = false
)

data class BackendErrorResponse(
    val status: Int? = null,
    val code: String? = null,
    val error: String? = null,
    val resendCooldownSeconds: Int? = null,
    val codeSent: Boolean? = null,
    val retryAfterSeconds: Int? = null,
    val details: Map<String, String>? = null
)

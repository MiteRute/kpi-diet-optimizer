package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dietoptimizer.android.data.remote.MealPlanItemResponse
import com.dietoptimizer.android.data.remote.RecipeResponse
import com.dietoptimizer.android.data.remote.SwapPreviewResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import kotlin.math.max

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DishDetailScreen(
    planId: Long,
    planStartDate: String?,
    item: MealPlanItemResponse,
    recipeDetails: RecipeResponse?,
    uiState: DietUiState,
    snackbarHostState: SnackbarHostState,
    estimateRecipeCost: (Long) -> Double,
    onBack: () -> Unit,
    onPreviewSwap: (Long, Long, Long) -> Unit,
    onConfirmSwap: (Long, Long, Long) -> Unit,
    onClearPreview: () -> Unit,
    /** Не null: заміна страви недоступна (куплений план), текст пояснює чому. */
    swapLockedReason: String? = null,
    /** Одноразові повідомлення після заміни: показуються тут і більше ніде. */
    swapDoneEvents: Flow<String> = emptyFlow()
) {
    var showSwapSheet by remember { mutableStateOf(false) }

    LaunchedEffect(swapDoneEvents) {
        swapDoneEvents.collect { message ->
            showSwapSheet = false
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        }
    }

    DisposableEffect(item.id) {
        onDispose { onClearPreview() }
    }

    val swapPreview = uiState.swapPreview?.takeIf { it.itemId == item.id }
    val estCost = estimateRecipeCost(item.recipeId)
    val alternativeRecipes = remember(uiState.recipes, item.mealType, item.recipeId) {
        uiState.recipes.filter { it.mealType == item.mealType && it.id != item.recipeId }
    }

    Scaffold(
        containerColor = DietColors.AppBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            DietSnackbarHost(hostState = snackbarHostState)
        },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DietColors.AppBackground)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                        tint = DietColors.TextPrimary
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "${planDayShortWeekday(planStartDate, item.dayOfWeek)} · ${item.mealType.ukLabel()}",
                    style = MaterialTheme.typography.titleMedium,
                    color = DietColors.TextPrimary
                )
            }
        },
        bottomBar = {
            Surface(
                color = DietColors.CardSurface,
                border = BorderStroke(1.dp, DietColors.CardBorder)
            ) {
              Column(modifier = Modifier.navigationBarsPadding()) {
                if (swapLockedReason != null) {
                    Text(
                        text = swapLockedReason,
                        style = MaterialTheme.typography.labelMedium,
                        color = DietColors.TextSecondary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedDietButton(
                        text = "Залишити",
                        modifier = Modifier.weight(0.42f),
                        enabled = !uiState.isSwapping && !uiState.isPreviewLoading,
                        onClick = onBack
                    )
                    PrimaryGreenButton(
                        text = if (uiState.isPreviewLoading) "Розрахунок..." else "Замінити страву",
                        loading = uiState.isPreviewLoading,
                        modifier = Modifier.weight(0.58f),
                        enabled = swapLockedReason == null,
                        onClick = { showSwapSheet = true }
                    )
                }
              }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Soft-green rounded top header with minimalist plate/cutlery icon
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = DietColors.SoftGreenBg,
                border = BorderStroke(1.dp, DietColors.SoftGreenBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(DietColors.CardSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Restaurant,
                            contentDescription = null,
                            tint = DietColors.PrimaryGreen,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = item.recipeName,
                        style = MaterialTheme.typography.titleLarge,
                        color = DietColors.TextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    SoftPillBadge(text = item.prepType.ukLabel())
                }
            }

            // 3 equal white stat cards in a row (Порція, Час, Вартість: no truncation)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DishStatCard(
                    label = "Порція",
                    value = "${item.portionWeightG} г",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                DishStatCard(
                    label = "Час",
                    value = "${item.cookTimeMin} хв",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                DishStatCard(
                    label = "Вартість",
                    value = if (estCost > 0) "~${formatPrice(estCost)}" else "невідомо",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }

            // Macro Card with 3 colored progress bars
            DietCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Харчова цінність", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${formatKcal(item.calories)} ккал",
                        fontWeight = FontWeight.Bold,
                        color = DietColors.PrimaryGreen,
                        fontSize = 16.sp
                    )
                }
                Spacer(Modifier.height(14.dp))
                val totalMacros = max(1.0, item.protein + item.fat + item.carbs)
                MacroProgressBar(
                    label = "Білки",
                    valueText = formatGrams(item.protein),
                    progress = (item.protein / totalMacros).toFloat(),
                    color = DietColors.MacroProtein
                )
                Spacer(Modifier.height(12.dp))
                MacroProgressBar(
                    label = "Жири",
                    valueText = formatGrams(item.fat),
                    progress = (item.fat / totalMacros).toFloat(),
                    color = DietColors.MacroFat
                )
                Spacer(Modifier.height(12.dp))
                MacroProgressBar(
                    label = "Вуглеводи",
                    valueText = formatGrams(item.carbs),
                    progress = (item.carbs / totalMacros).toFloat(),
                    color = DietColors.MacroCarbs
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = DietColors.CardBorder)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Клітковина: ${formatGrams(item.fiberG)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DietColors.TextSecondary,
                    fontWeight = FontWeight.Medium
                )
            }

            // Ingredients as full-width card with light-gray rounded pills (#F2F4F0)
            if (recipeDetails != null && recipeDetails.ingredients.isNotEmpty()) {
                DietCard(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Інгредієнти", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    val productsById = uiState.products.associateBy { it.id }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        recipeDetails.ingredients.forEach { ing ->
                            val prod = productsById[ing.productId]
                            val adjustedAmountG = ing.amountG + (item.ingredientAdjustments[ing.productId] ?: 0)
                            val amountLabel = formatProductAmount(
                                grams = adjustedAmountG,
                                displayUnit = prod?.displayUnit ?: "г",
                                unitWeightG = prod?.unitWeightG ?: 1
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(DietColors.PillGray)
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "${ing.productName} · $amountLabel",
                                    fontSize = 13.sp,
                                    color = DietColors.TextPrimary,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    // Alternative recipes picker dialog (no accidental swipe-to-dismiss during scroll)
    if (showSwapSheet) {
        AlternativeRecipesDialog(
            recipes = alternativeRecipes,
            estimateRecipeCost = estimateRecipeCost,
            onSelect = { chosen ->
                showSwapSheet = false
                onPreviewSwap(planId, item.id, chosen.id)
            },
            onDismiss = { showSwapSheet = false }
        )
    }

    // Immediate popup dialog showing «Наслідки заміни» with perishable leftovers & aligned buttons
    if (swapPreview != null) {
        SwapConsequencesDialog(
            preview = swapPreview,
            isSwapping = uiState.isSwapping,
            onKeepCurrent = onClearPreview,
            onChooseAnother = {
                onClearPreview()
                showSwapSheet = true
            },
            onConfirmSwap = { onConfirmSwap(planId, item.id, swapPreview.newRecipeId) }
        )
    }
}

@Composable
private fun DishStatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    DietCard(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = DietColors.TextSecondary,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = DietColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SwapConsequencesDialog(
    preview: SwapPreviewResponse,
    isSwapping: Boolean,
    onKeepCurrent: () -> Unit,
    onChooseAnother: () -> Unit,
    onConfirmSwap: () -> Unit
) {
    val perishableDeltaSign = if (preview.perishableLeftoverDeltaGrams > 0) "+" else ""

    Dialog(
        onDismissRequest = { if (!isSwapping) onKeepCurrent() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                shape = RoundedCornerShape(22.dp),
                color = DietColors.CardSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(DietColors.WarningBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = DietColors.WarningText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Наслідки заміни",
                            style = MaterialTheme.typography.titleLarge,
                            color = DietColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onKeepCurrent,
                            enabled = !isSwapping,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрити", tint = DietColors.TextSecondary)
                        }
                    }

                    Text(
                        text = "Нова страва: ${preview.newRecipeName}",
                        color = DietColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = DietColors.WarningBg,
                        border = BorderStroke(1.dp, DietColors.WarningBorder)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            DeltaRow(
                                "Калорії за день",
                                "${formatKcal(preview.newDayMacros.calories)}\u00A0ккал (${formatDelta(preview.deltaDayMacros.calories, "ккал")})"
                            )
                            DeltaRow(
                                "Зміна Б / Ж / В",
                                "${formatDelta(preview.deltaDayMacros.protein, "г")} / ${formatDelta(preview.deltaDayMacros.fat, "г")} / ${formatDelta(preview.deltaDayMacros.carbs, "г")}"
                            )
                            DeltaRow(
                                "Кошик (тиждень)",
                                "${formatPrice(preview.newWeeklyCostUah)} (${formatPriceDelta(preview.deltaWeeklyCostUah)})"
                            )
                            DeltaRow(
                                "Свіжі залишки",
                                "${preview.perishableLeftoverGrams}\u00A0г ($perishableDeltaSign${preview.perishableLeftoverDeltaGrams}\u00A0г)"
                            )
                        }
                    }

                    if (preview.exceedsBudget) {
                        Text(
                            text = "Увага: після заміни вартість кошика перевищить встановлений тижневий бюджет!",
                            color = DietColors.ErrorText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                    // Порушення меж плану: показуємо, але «Підтвердити» лишається доступною
                    preview.violations.forEach { violation ->
                        Text(
                            text = "• ${violation.message}",
                            color = DietColors.ErrorText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            lineHeight = 17.sp
                        )
                    }

                    TextButton(
                        onClick = onChooseAnother,
                        enabled = !isSwapping,
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = "Обрати іншу страву",
                            color = DietColors.PrimaryGreen,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedDietButton(
                            text = "Залишити",
                            modifier = Modifier.weight(0.46f),
                            enabled = !isSwapping,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            onClick = onKeepCurrent
                        )
                        PrimaryGreenButton(
                            text = if (isSwapping) "Збереження..." else "Підтвердити",
                            loading = isSwapping,
                            modifier = Modifier.weight(0.54f),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            onClick = onConfirmSwap
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeltaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = DietColors.WarningText.copy(alpha = 0.85f),
            fontSize = 12.5.sp,
            softWrap = false,
            modifier = Modifier.padding(end = 8.dp)
        )
        Text(
            text = value,
            color = DietColors.WarningText,
            fontWeight = FontWeight.Bold,
            fontSize = 12.5.sp,
            textAlign = TextAlign.End,
            maxLines = 2
        )
    }
}

/**
 * Full-height rounded modal dialog for picking replacement recipe (no accidental swipe-to-dismiss).
 */
@Composable
private fun AlternativeRecipesDialog(
    recipes: List<RecipeResponse>,
    estimateRecipeCost: (Long) -> Double,
    onSelect: (RecipeResponse) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .fillMaxHeight(0.80f),
                shape = RoundedCornerShape(24.dp),
                color = DietColors.CardSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Оберіть альтернативну страву",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрити", tint = DietColors.TextSecondary)
                        }
                    }
                    Text(
                        text = "Після вибору відкриється розрахунок змін КБЖВ та бюджету",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(14.dp))

                    if (recipes.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Немає інших рецептів для цього прийому їжі.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(recipes, key = { it.id }) { recipe ->
                                val estCost = estimateRecipeCost(recipe.id)
                                DietCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    containerColor = DietColors.AppBackground,
                                    contentPadding = PaddingValues(14.dp),
                                    onClick = { onSelect(recipe) }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = recipe.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontSize = 15.sp
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = "${formatKcal(recipe.calories)} ккал · Б ${recipe.protein.toInt()}г · Ж ${recipe.fat.toInt()}г · В ${recipe.carbs.toInt()}г",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = DietColors.TextSecondary
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = "${recipe.prepType.ukLabel()} · ${recipe.cookTimeMin} хв" +
                                                        if (estCost > 0) " · ~${formatPrice(estCost)}" else "",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = DietColors.PrimaryGreen
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = null,
                                            tint = DietColors.PrimaryGreen
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedDietButton(
                        text = "Закрити",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

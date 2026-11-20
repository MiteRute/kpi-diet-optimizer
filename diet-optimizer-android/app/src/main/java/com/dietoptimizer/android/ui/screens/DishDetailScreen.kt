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
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.MealPlanItemResponse
import com.dietoptimizer.android.data.remote.RecipeResponse
import com.dietoptimizer.android.data.remote.SwapPreviewResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import kotlin.math.max

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DishDetailScreen(
    planId: Long,
    item: MealPlanItemResponse,
    recipeDetails: RecipeResponse?,
    uiState: DietUiState,
    estimateRecipeCost: (Long) -> Double,
    onBack: () -> Unit,
    onPreviewSwap: (Long, Long, Long) -> Unit,
    onConfirmSwap: (Long, Long, Long) -> Unit,
    onClearPreview: () -> Unit
) {
    var showSwapSheet by remember { mutableStateOf(false) }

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
                    text = "${dayShortName(item.dayOfWeek)} · ${item.mealType.ukLabel()}",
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedDietButton(
                        text = "Залишити",
                        modifier = Modifier.weight(0.42f),
                        enabled = !uiState.isSwapping,
                        onClick = {
                            if (swapPreview != null) {
                                onClearPreview()
                            } else {
                                onBack()
                            }
                        }
                    )
                    if (swapPreview != null) {
                        PrimaryGreenButton(
                            text = if (uiState.isSwapping) "Збереження..." else "Підтвердити заміну",
                            loading = uiState.isSwapping,
                            modifier = Modifier.weight(0.58f),
                            onClick = { onConfirmSwap(planId, item.id, swapPreview.newRecipeId) }
                        )
                    } else {
                        PrimaryGreenButton(
                            text = "Замінити страву",
                            modifier = Modifier.weight(0.58f),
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

            // 3 equal white stat cards in a row (Порція, Приготування, Вартість)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DishStatCard(
                    label = "Порція",
                    value = "${item.portionWeightG} г",
                    modifier = Modifier.weight(1f)
                )
                DishStatCard(
                    label = "Приготування",
                    value = "${item.cookTimeMin} хв",
                    modifier = Modifier.weight(1f)
                )
                DishStatCard(
                    label = "Вартість",
                    value = if (estCost > 0) "~${formatPrice(estCost)}" else "—",
                    modifier = Modifier.weight(1f)
                )
            }

            // Macro Card with 3 colored progress bars
            DietCard {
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
            }

            // Ingredients as light-gray rounded pills (#F2F4F0)
            if (recipeDetails != null && recipeDetails.ingredients.isNotEmpty()) {
                DietCard {
                    Text(text = "Інгредієнти", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        recipeDetails.ingredients.forEach { ing ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(DietColors.PillGray)
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "${ing.productName} · ${ing.amountG} г",
                                    fontSize = 13.sp,
                                    color = DietColors.TextPrimary,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // Loading indicator while swap preview is being computed
            if (uiState.isPreviewLoading) {
                DietCard(
                    containerColor = DietColors.WarningBg,
                    borderColor = DietColors.WarningBorder
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = DietColors.WarningText
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Розраховуємо наслідки заміни страви...",
                            color = DietColors.WarningText,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Amber «Наслідки заміни» warning box when previewing swap
            if (swapPreview != null) {
                SwapConsequencesCard(
                    preview = swapPreview,
                    onChooseAnother = { showSwapSheet = true }
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showSwapSheet) {
        AlternativeRecipesSheet(
            recipes = alternativeRecipes,
            estimateRecipeCost = estimateRecipeCost,
            onSelect = { chosen ->
                showSwapSheet = false
                onPreviewSwap(planId, item.id, chosen.id)
            },
            onDismiss = { showSwapSheet = false }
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
            fontSize = 15.sp,
            color = DietColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SwapConsequencesCard(
    preview: SwapPreviewResponse,
    onChooseAnother: () -> Unit
) {
    DietCard(
        containerColor = DietColors.WarningBg,
        borderColor = DietColors.WarningBorder
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = DietColors.WarningText,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Наслідки заміни",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = DietColors.WarningText,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onChooseAnother, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Інша страва", color = DietColors.WarningText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Нова страва: ${preview.newRecipeName}",
            color = DietColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(10.dp))

        DeltaRow("Калорії за день", "${formatKcal(preview.newDayMacros.calories)} ккал (${formatDelta(preview.deltaDayMacros.calories, "ккал")})")
        DeltaRow(
            "Б / Ж / В (дельта)",
            "${formatDelta(preview.deltaDayMacros.protein, "г")} / ${formatDelta(preview.deltaDayMacros.fat, "г")} / ${formatDelta(preview.deltaDayMacros.carbs, "г")}"
        )
        DeltaRow(
            "Кошик за тиждень",
            "${formatPrice(preview.newWeeklyCostUah)} (${formatPriceDelta(preview.deltaWeeklyCostUah)})"
        )
        DeltaRow(
            "Залишки продуктів",
            "${preview.newTotalLeftoverG} г (${if (preview.deltaTotalLeftoverG > 0) "+" else ""}${preview.deltaTotalLeftoverG} г)"
        )

        if (preview.exceedsBudget) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Увага: після заміни вартість кошика перевищить встановлений тижневий бюджет!",
                color = DietColors.ErrorText,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun DeltaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = DietColors.WarningText.copy(alpha = 0.85f), fontSize = 13.sp)
        Spacer(Modifier.width(8.dp))
        Text(text = value, color = DietColors.WarningText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlternativeRecipesSheet(
    recipes: List<RecipeResponse>,
    estimateRecipeCost: (Long) -> Double,
    onSelect: (RecipeResponse) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DietColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(text = "Оберіть альтернативну страву", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Після вибору ви побачите попередній розрахунок змін КБЖВ та бюджету",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(14.dp))

            if (recipes.isEmpty()) {
                Text(
                    text = "Немає інших рецептів для цього прийому їжі.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(recipes, key = { it.id }) { recipe ->
                        val estCost = estimateRecipeCost(recipe.id)
                        DietCard(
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
        }
    }
}

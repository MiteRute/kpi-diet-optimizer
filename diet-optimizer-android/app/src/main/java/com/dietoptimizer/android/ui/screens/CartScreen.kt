package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.data.remote.ShelfLifeCategory
import com.dietoptimizer.android.data.remote.ShoppingCartItemResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@Composable
fun CartScreen(
    uiState: DietUiState,
    onRefreshPrices: (Long) -> Unit,
    onCarryOverLeftovers: (Long) -> Unit,
    onGoToProfileSetup: () -> Unit,
    onGoToSummary: () -> Unit
) {
    val plan = uiState.activePlan
    val profile = uiState.profile

    if (plan?.status == PlanStatus.INFEASIBLE) {
        InfeasiblePlanStateCard(
            title = "Кошик не сформовано",
            subtitle = "Останній розрахунок не зміг задовольнити всі обмеження одночасно. Перегляньте діагностику або оновіть параметри профілю.",
            onViewDiagnostics = onGoToSummary,
            onSetupClick = onGoToProfileSetup
        )
        return
    }

    if (plan == null || plan.status != PlanStatus.FEASIBLE || plan.id == null) {
        EmptyPlanStateCard(
            icon = Icons.Rounded.ShoppingCart,
            title = "Кошик порожній",
            subtitle = "Складіть план на 7 днів, щоб отримати список покупок з урахуванням упаковок і запасів.",
            buttonText = "Налаштувати профіль",
            onButtonClick = onGoToProfileSetup
        )
        return
    }

    val cartItems = plan.shoppingCart
    val staleCount = cartItems.count { it.isPriceStale }
    val budgetLimit = plan.budgetLimitUah ?: profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble()
    val refreshWarning = uiState.lastRefreshPricesResponse?.takeIf { it.planId == plan.id }?.warning
    val totalPackages = cartItems.sumOf {
        when {
            it.packagesToBuy <= 0 -> 0
            it.isWeighted -> 1
            else -> it.packagesToBuy
        }
    }
    val perishableLeftover = cartItems
        .filter { it.effectiveShelfLife() == ShelfLifeCategory.SHORT }
        .sumOf { it.leftoverG }
    val carryOverItems = cartItems.filter {
        it.leftoverG > 0 && it.effectiveShelfLife() != ShelfLifeCategory.SHORT
    }
    val overBudget = plan.totalCostUah > budgetLimit
    val pantryByProductId = uiState.pantry.associate { it.productId to it.quantityG }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
        // Pinned Header — hide duplicate top refresh button when amber stale-price banner is shown
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "Кошик покупок", style = MaterialTheme.typography.headlineMedium)
            if (staleCount == 0) {
                OutlinedButton(
                    onClick = { onRefreshPrices(plan.id) },
                    enabled = !uiState.isRefreshingPrices,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DietColors.CardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DietColors.CardSurface,
                        contentColor = DietColors.PrimaryGreen
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (uiState.isRefreshingPrices) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = DietColors.PrimaryGreen
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Оновити ціни", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top amber stale-price banner
            if (staleCount > 0) {
                item {
                    StatusBannerCard(
                        title = "Ціни на $staleCount ${productWordForm(staleCount)} не оновлювалися понад 7 днів",
                        subtitle = "Рекомендуємо оновити ціни перед покупкою",
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = DietColors.WarningBg,
                        borderColor = DietColors.WarningBorder,
                        contentColor = DietColors.WarningText,
                        action = {
                            OutlinedButton(
                                onClick = { onRefreshPrices(plan.id) },
                                enabled = !uiState.isRefreshingPrices,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DietColors.WarningText),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                if (uiState.isRefreshingPrices) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = DietColors.WarningText
                                    )
                                } else {
                                    Text(
                                        text = "Оновити",
                                        color = DietColors.WarningText,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    )
                }
            }

            // Refresh prices budget warning if triggered
            if (!refreshWarning.isNullOrBlank()) {
                item {
                    StatusBannerCard(
                        title = "Увага після оновлення цін",
                        subtitle = refreshWarning,
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = DietColors.ErrorBg,
                        borderColor = DietColors.ErrorBorder,
                        contentColor = DietColors.ErrorText
                    )
                }
            }

            // Dark forest-green total summary card AT THE TOP with 3 equal-width & equal-height tiles
            item {
                DarkHeroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Разом до сплати",
                                color = DietColors.DarkForestMutedText,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatPrice(plan.totalCostUah),
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        SoftPillBadge(
                            text = "Бюджет: ${formatPrice(budgetLimit)}",
                            bgColor = if (overBudget) DietColors.ErrorBg else DietColors.DarkForestTile,
                            borderColor = if (overBudget) DietColors.ErrorBorder else DietColors.PrimaryGreen,
                            textColor = if (overBudget) DietColors.ErrorText else Color.White
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DarkHeroStatTile(
                            label = "Позицій",
                            value = "${cartItems.size}",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        DarkHeroStatTile(
                            label = "Упаковок",
                            value = "$totalPackages шт",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        DarkHeroStatTile(
                            label = "Залишки",
                            value = "$perishableLeftover\u00A0г",
                            labelMaxLines = 1,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }

            // Clean white container with dividers for shopping items
            item {
                DietCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    cartItems.forEachIndexed { idx, item ->
                        CartItemRow(
                            item = item,
                            pantryTotalG = pantryByProductId[item.productId] ?: 0
                        )
                        if (idx < cartItems.lastIndex) {
                            HorizontalDivider(
                                color = DietColors.CardBorder,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }

            if (carryOverItems.isNotEmpty()) {
                item {
                    val alreadyCarriedOver = plan.leftoversCarriedOver
                    DietCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = if (alreadyCarriedOver) DietColors.CardSurface else DietColors.SoftGreenBg,
                        borderColor = if (alreadyCarriedOver) DietColors.CardBorder else DietColors.SoftGreenBorder
                    ) {
                        Text(
                            text = "Залишки на наступний тиждень (${carryOverItems.size} поз.)",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (alreadyCarriedOver) DietColors.TextSecondary else DietColors.PrimaryGreen
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (alreadyCarriedOver) {
                                "Залишки середнього та тривалого зберігання з цього плану вже додано до ваших «Домашніх запасів»."
                            } else {
                                "Продукти середнього та тривалого зберігання можна перенести в «Домашні запаси» для наступного плану."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary,
                            lineHeight = 17.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { onCarryOverLeftovers(plan.id) },
                            enabled = !alreadyCarriedOver && !uiState.isCarryingOverLeftovers,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (alreadyCarriedOver) DietColors.CardBorder else DietColors.PrimaryGreen
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (alreadyCarriedOver) DietColors.AppBackground else DietColors.CardSurface,
                                contentColor = DietColors.PrimaryGreen,
                                disabledContainerColor = DietColors.AppBackground,
                                disabledContentColor = DietColors.TextSecondary
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            if (uiState.isCarryingOverLeftovers) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = DietColors.PrimaryGreen
                                )
                                Spacer(Modifier.width(8.dp))
                            } else if (!alreadyCarriedOver) {
                                Icon(
                                    imageVector = Icons.Rounded.Inventory2,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = when {
                                    alreadyCarriedOver -> "Залишки вже перенесено ✓"
                                    uiState.isCarryingOverLeftovers -> "Перенесення..."
                                    else -> "Перенести залишки в домашні запаси"
                                },
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CartItemRow(
    item: ShoppingCartItemResponse,
    pantryTotalG: Int
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.productName,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.sp
                )
                Spacer(Modifier.height(3.dp))
                val buySummary = when {
                    item.packagesToBuy <= 0 -> "Покрито домашніми запасами"
                    item.isWeighted -> {
                        val boughtGrams = item.packagesToBuy * item.packageSizeG
                        "$boughtGrams\u00A0г · на вагу"
                    }
                    else -> {
                        val packAmount = formatProductAmount(item.packageSizeG, item.displayUnit, item.unitWeightG)
                        "$packAmount × ${item.packagesToBuy}\u00A0уп."
                    }
                }
                Text(
                    text = buySummary,
                    style = MaterialTheme.typography.labelMedium,
                    color = DietColors.PrimaryGreen,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = formatPrice(item.totalCostUah),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = DietColors.TextPrimary
            )
        }

        Spacer(Modifier.height(5.dp))
        val subtitleText = if (item.packagesToBuy == 0 && item.pantryUsedG > 0) {
            val usedPantryText = formatProductAmount(item.pantryUsedG, item.displayUnit, item.unitWeightG)
            val remainingAtHome = (pantryTotalG - item.pantryUsedG).coerceAtLeast(0)
            if (remainingAtHome > 0) {
                val remainingText = formatProductAmount(remainingAtHome, item.displayUnit, item.unitWeightG)
                "З домашніх запасів: $usedPantryText · залишиться вдома $remainingText"
            } else {
                "З домашніх запасів: $usedPantryText"
            }
        } else {
            val usedText = formatProductAmount(item.totalNeededG, item.displayUnit, item.unitWeightG)
            val pantryPart = if (item.pantryUsedG > 0) {
                " (з запасів ${formatProductAmount(item.pantryUsedG, item.displayUnit, item.unitWeightG)})"
            } else ""
            if (item.leftoverG <= 0) {
                "Використано $usedText$pantryPart"
            } else {
                val leftoverText = formatProductAmount(item.leftoverG, item.displayUnit, item.unitWeightG)
                val leftoverPart = when (item.effectiveShelfLife()) {
                    ShelfLifeCategory.SHORT -> "залишок $leftoverText"
                    ShelfLifeCategory.MEDIUM -> "на наступний тиждень: $leftoverText"
                    ShelfLifeCategory.LONG -> "у домашній запас: $leftoverText"
                }
                "Використано $usedText$pantryPart · $leftoverPart"
            }
        }

        Text(
            text = subtitleText,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 13.sp
        )

        if (item.isPriceStale) {
            Spacer(Modifier.height(6.dp))
            SoftPillBadge(
                text = "Ціна неактуальна",
                bgColor = DietColors.WarningBg,
                borderColor = DietColors.WarningBorder,
                textColor = DietColors.WarningText
            )
        }
    }
}

private fun productWordForm(count: Int): String = when {
    count % 10 == 1 && count % 100 != 11 -> "товар"
    count % 10 in 2..4 && count % 100 !in 12..14 -> "товари"
    else -> "товарів"
}

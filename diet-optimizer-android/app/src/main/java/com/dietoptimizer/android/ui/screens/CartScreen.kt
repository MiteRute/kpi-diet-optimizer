package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.data.remote.ShoppingCartItemResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@Composable
fun CartScreen(
    uiState: DietUiState,
    onRefreshPrices: (Long) -> Unit,
    onGoToProfileSetup: () -> Unit
) {
    val plan = uiState.activePlan
    val profile = uiState.profile

    if (plan == null || plan.status != PlanStatus.FEASIBLE || plan.id == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DietColors.AppBackground)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DietCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ShoppingCart,
                        contentDescription = null,
                        tint = DietColors.PrimaryGreen,
                        modifier = Modifier.size(42.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(text = "Кошик порожній", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Складіть план харчування на 7 днів, щоб отримати оптимізований список покупок з урахуванням упаковок і домашніх запасів.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(16.dp))
                    PrimaryGreenButton(
                        text = "Скласти меню",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onGoToProfileSetup
                    )
                }
            }
        }
        return
    }

    val cartItems = plan.shoppingCart
    val staleCount = cartItems.count { it.isPriceStale }
    val budgetLimit = profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble()
    val refreshWarning = uiState.lastRefreshPricesResponse?.takeIf { it.planId == plan.id }?.warning

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = "Кошик покупок", style = MaterialTheme.typography.headlineMedium)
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
                            Text(
                                text = "Оновити",
                                color = DietColors.WarningText,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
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

        // Clean white container with dividers
        item {
            DietCard(contentPadding = PaddingValues(vertical = 6.dp)) {
                cartItems.forEachIndexed { idx, item ->
                    CartItemRow(item = item)
                    if (idx < cartItems.lastIndex) {
                        HorizontalDivider(
                            color = DietColors.CardBorder,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }

        // Bottom dark forest-green total summary card
        item {
            val totalPackages = cartItems.sumOf { it.packagesToBuy }
            val totalLeftover = cartItems.sumOf { it.leftoverG }
            val overBudget = plan.totalCostUah > budgetLimit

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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DarkHeroStatTile(
                        label = "Позицій",
                        value = "${cartItems.size}",
                        modifier = Modifier.weight(1f)
                    )
                    DarkHeroStatTile(
                        label = "Упаковок",
                        value = "$totalPackages шт",
                        modifier = Modifier.weight(1f)
                    )
                    DarkHeroStatTile(
                        label = "Залишок",
                        value = "$totalLeftover г",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun CartItemRow(item: ShoppingCartItemResponse) {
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
                val buySummary = if (item.packagesToBuy > 0) {
                    "${item.packageSizeG} г × ${item.packagesToBuy} уп."
                } else {
                    "Покрито домашніми запасами"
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
        val pantryText = if (item.pantryUsedG > 0) " (з запасів ${item.pantryUsedG} г)" else ""
        Text(
            text = "Використано ${item.totalNeededG} г$pantryText · залишок ${item.leftoverG} г",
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

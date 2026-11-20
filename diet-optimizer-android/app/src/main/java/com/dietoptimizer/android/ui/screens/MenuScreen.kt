package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.MealPlanItemResponse
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import java.time.LocalDate

@Composable
fun MenuScreen(
    uiState: DietUiState,
    estimateRecipeCost: (Long) -> Double,
    onSelectDay: (Int) -> Unit,
    onOpenDishDetail: (MealPlanItemResponse) -> Unit,
    onGoToProfileSetup: () -> Unit,
    onGoToSummary: () -> Unit
) {
    val plan = uiState.activePlan
    val profile = uiState.profile

    if (uiState.isLoadingData && plan == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DietColors.AppBackground),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = DietColors.PrimaryGreen)
        }
        return
    }

    if (plan == null || plan.status == PlanStatus.INFEASIBLE) {
        EmptyMenuState(
            isInfeasible = plan?.status == PlanStatus.INFEASIBLE,
            onSetupClick = onGoToProfileSetup,
            onViewDiagnostics = onGoToSummary
        )
        return
    }

    val selectedDay = uiState.selectedDayOfWeek
    val dayItems = plan.items
        .filter { it.dayOfWeek == selectedDay }
        .sortedBy { it.slotIndex }

    val dayCalories = dayItems.sumOf { it.calories }
    val dayProtein = dayItems.sumOf { it.protein }
    val dayFat = dayItems.sumOf { it.fat }
    val dayCarbs = dayItems.sumOf { it.carbs }

    val budgetLimit = profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Cost Pill
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Меню на тиждень",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val overBudget = plan.totalCostUah > budgetLimit
                SoftPillBadge(
                    text = "${formatPrice(plan.totalCostUah)} / ${formatPrice(budgetLimit)}",
                    bgColor = if (overBudget) DietColors.WarningBg else DietColors.SoftGreenBg,
                    borderColor = if (overBudget) DietColors.WarningBorder else DietColors.SoftGreenBorder,
                    textColor = if (overBudget) DietColors.WarningText else DietColors.PrimaryGreen
                )
            }
        }

        // 7 Day Pills (Пн..Нд)
        item {
            val baseDate = try {
                LocalDate.parse(plan.startDate)
            } catch (_: Exception) {
                null
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                (1..7).forEach { day ->
                    val active = day == selectedDay
                    val dayNum = baseDate?.plusDays((day - 1).toLong())?.dayOfMonth?.toString() ?: "$day"
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) DietColors.PrimaryGreen else DietColors.CardSurface,
                        border = BorderStroke(1.dp, if (active) DietColors.PrimaryGreen else DietColors.CardBorder),
                        onClick = { onSelectDay(day) }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = dayShortName(day),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (active) DietColors.CardSurface.copy(alpha = 0.85f) else DietColors.TextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = dayNum,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) DietColors.CardSurface else DietColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Dark Forest Hero Card (Daily Summary)
        item {
            DarkHeroCard {
                Text(
                    text = formatPlanDayDate(plan.startDate, selectedDay),
                    color = DietColors.DarkForestMutedText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formatKcal(dayCalories),
                        color = DietColors.CardSurface,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "ккал за день",
                        color = DietColors.DarkForestMutedText,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DarkHeroStatTile(
                        label = "Білки",
                        value = formatGrams(dayProtein),
                        modifier = Modifier.weight(1f)
                    )
                    DarkHeroStatTile(
                        label = "Жири",
                        value = formatGrams(dayFat),
                        modifier = Modifier.weight(1f)
                    )
                    DarkHeroStatTile(
                        label = "Вуглеводи",
                        value = formatGrams(dayCarbs),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Meal Cards
        items(dayItems, key = { it.id }) { meal ->
            val estCost = estimateRecipeCost(meal.recipeId)
            val costPart = if (estCost > 0.0) " · ~${formatPrice(estCost)}" else ""

            DietCard(onClick = { onOpenDishDetail(meal) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = meal.mealType.ukLabel().uppercase(),
                            color = DietColors.PrimaryGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = meal.recipeName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${formatKcal(meal.calories)} ккал$costPart · ${meal.cookTimeMin} хв",
                            style = MaterialTheme.typography.bodyMedium,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Деталі",
                        tint = DietColors.TextSecondary
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun EmptyMenuState(
    isInfeasible: Boolean,
    onSetupClick: () -> Unit,
    onViewDiagnostics: () -> Unit
) {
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
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = DietColors.PrimaryGreen,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (isInfeasible) "План не вдалося скласти" else "Ще немає активного меню",
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (isInfeasible) {
                        "Останній розрахунок повернув статус INFEASIBLE. Перегляньте рекомендації або оновіть параметри профілю."
                    } else {
                        "Налаштуйте калорії, КБЖВ, тижневий бюджет та згенеруйте оптимальний план харчування на 7 днів."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(18.dp))
                if (isInfeasible) {
                    PrimaryGreenButton(
                        text = "Переглянути діагностику",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onViewDiagnostics
                    )
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedDietButton(
                    text = "Налаштувати профіль і скласти меню",
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = DietColors.PrimaryGreen,
                    textColor = DietColors.PrimaryGreen,
                    onClick = onSetupClick
                )
            }
        }
    }
}

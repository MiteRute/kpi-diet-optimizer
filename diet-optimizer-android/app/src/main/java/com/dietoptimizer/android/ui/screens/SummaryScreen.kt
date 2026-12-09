package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.InfeasibilityReportDto
import com.dietoptimizer.android.data.remote.MealPlanItemResponse
import com.dietoptimizer.android.data.remote.MealPlanResponse
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.data.remote.weekTotalUah
import com.dietoptimizer.android.data.remote.PlanWarningDto
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.WeekLocks
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import kotlin.math.roundToInt

@Composable
fun SummaryScreen(
    uiState: DietUiState,
    onEditParameters: () -> Unit,
    onEditGenerationParams: () -> Unit,
    onOpenWarningDish: (MealPlanItemResponse) -> Unit,
    onRetryGenerate: () -> Unit = {},
    onAcceptCheapest: () -> Unit = {},
    onRaiseBudget: () -> Unit = {},
    isPastWeek: Boolean = false,
    onGoToCurrentWeek: () -> Unit = {}
) {
    val plan = uiState.activePlan
    val profile = uiState.profile

    if (plan == null && profile != null && uiState.isSwitchingPlan) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = DietColors.PrimaryGreen)
        }
        return
    }

    if (plan == null && profile != null) {
        EmptyWeekStateCard(
            screenTitle = "Підсумок плану",
            icon = Icons.Rounded.BarChart,
            title = "Підсумку ще немає",
            subtitle = if (isPastWeek) {
                "На цей минулий тиждень плану немає."
            } else {
                "На цей тиждень меню ще немає. Тут з'являться вартість тижня, час готування, середня калорійність і попередження."
            },
            buttonText = when {
                isPastWeek -> "До поточного тижня"
                uiState.isGeneratingPlan -> "Генерація плану..."
                else -> "Скласти меню на цей тиждень"
            },
            onButtonClick = {
                when {
                    isPastWeek -> onGoToCurrentWeek()
                    !uiState.isGeneratingPlan -> onRetryGenerate()
                }
            },
            paramsText = if (isPastWeek) null else generationParamsLine(profile),
            onEditParams = onEditGenerationParams
        )
        return
    }

    if (plan == null) {
        EmptyWeekStateCard(
            screenTitle = "Підсумок плану",
            icon = Icons.Rounded.BarChart,
            title = "Немає результатів оптимізації",
            subtitle = "Налаштуйте профіль та натисніть «Скласти меню», щоб побачити підсумок або діагностику.",
            buttonText = "Налаштувати профіль",
            onButtonClick = onEditParameters
        )
        return
    }

    if (plan.status == PlanStatus.INFEASIBLE) {
        InfeasibleSummaryContent(
            plan = plan,
            isGenerating = uiState.isGeneratingPlan,
            onEditParameters = onEditParameters,
            onRetryGenerate = onRetryGenerate,
            onAcceptCheapest = onAcceptCheapest,
            onRaiseBudget = onRaiseBudget
        )
    } else {
        FeasibleSummaryContent(
            plan = plan,
            budgetLimit = plan.budgetLimitUah ?: profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble(),
            targetCalories = profile?.targetCalories ?: uiState.profileDraft.targetCalories,
            onEditParameters = onEditParameters,
            onOpenWarningDish = onOpenWarningDish,
            // Куплений тиждень не перескладається: кнопка неактивна з підказкою, без діалогу після двох кроків
            regenerateLockedReason = WeekLocks.regenerateLockedReason(uiState.selectedWeekStart, plan)
        )
    }
}

@Composable
private fun FeasibleSummaryContent(
    plan: MealPlanResponse,
    budgetLimit: Double,
    targetCalories: Int,
    onEditParameters: () -> Unit,
    onOpenWarningDish: (MealPlanItemResponse) -> Unit,
    regenerateLockedReason: String? = null
) {
    // Попередження про час одним блоком («дні 1, 4, 5, 7»): і для старих планів з окремим на кожен день
    val warnings = groupCookTimeWarnings(plan.warnings)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
        Text(
            text = "Підсумок плану",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
        )

        WeekStripSlot(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .padding(bottom = 8.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Soft-green banner «План складено»; with any warning: yellow «План складено з обмеженнями»
            item {
                if (warnings.isEmpty()) {
                    StatusBannerCard(
                        title = "План складено",
                        subtitle = "Оптимізовано на 7 днів з урахуванням бюджету, упаковок та КБЖВ",
                        icon = Icons.Rounded.CheckCircle,
                        backgroundColor = DietColors.SoftGreenBg,
                        borderColor = DietColors.SoftGreenBorder,
                        contentColor = DietColors.PrimaryGreen
                    )
                } else {
                    StatusBannerCard(
                        title = "План складено з обмеженнями",
                        subtitle = warnings.map { warningTitle(it.code) }.distinct().joinToString(" · "),
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = DietColors.WarningBg,
                        borderColor = DietColors.WarningBorder,
                        contentColor = DietColors.WarningText
                    )
                }
            }

            // 2 side-by-side metric cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DietCard(modifier = Modifier.weight(1f)) {
                        Text(text = "Вартість тижня", style = MaterialTheme.typography.labelMedium, color = DietColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = formatPrice(plan.weekTotalUah()),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = DietColors.PrimaryGreen
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "ліміт ${formatPrice(budgetLimit)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary
                        )
                    }
                    DietCard(modifier = Modifier.weight(1f)) {
                        Text(text = "Час готування", style = MaterialTheme.typography.labelMedium, color = DietColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        val hours = plan.totalCookTimeMin / 60
                        val mins = plan.totalCookTimeMin % 60
                        val timeStr = if (hours > 0) "${hours}г ${mins}хв" else "${mins} хв"
                        Text(
                            text = timeStr,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = DietColors.TextPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "~${plan.totalCookTimeMin / 7} хв / день",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary
                        )
                    }
                }
            }

            // Avg daily calories + 3 inner #F6F7F4 macro tiles
            item {
                DietCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Середня за день",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${formatKcal(plan.avgCalories)} ккал",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = DietColors.TextPrimary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        SoftPillBadge(text = "Ціль: ${formatInt(targetCalories)} ккал")
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LightMacroTile(
                            label = "Білки",
                            value = formatGrams(plan.avgProtein),
                            accent = DietColors.MacroProtein,
                            modifier = Modifier.weight(1f)
                        )
                        LightMacroTile(
                            label = "Жири",
                            value = formatGrams(plan.avgFat),
                            accent = DietColors.MacroFat,
                            modifier = Modifier.weight(1f)
                        )
                        LightMacroTile(
                            label = "Вуглеводи",
                            value = formatGrams(plan.avgCarbs),
                            accent = DietColors.MacroCarbs,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = DietColors.CardBorder)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Клітковина: ${formatGrams(plan.avgDailyFiberG)} / день",
                        style = MaterialTheme.typography.labelMedium,
                        color = DietColors.TextSecondary
                    )
                    val tefKcal = plan.avgDailyTefKcal.roundToInt()
                    if (tefKcal > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Витрати на травлення (TEF): ~${formatInt(tefKcal)} ккал/день (вже враховано у цілі)",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary,
                            lineHeight = 17.sp
                        )
                    }
                }
            }

            // Warnings section
            if (warnings.isNotEmpty()) {
                item {
                    Text(text = "Попередження (${warnings.size})", style = MaterialTheme.typography.titleMedium)
                }
                items(warnings) { warning ->
                    WarningItemCard(
                        warning = warning,
                        plan = plan,
                        onOpenWarningDish = onOpenWarningDish
                    )
                }
            }

            item {
                OutlinedDietButton(
                    text = "Змінити параметри і перерахувати",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = regenerateLockedReason == null,
                    borderColor = DietColors.PrimaryGreen,
                    textColor = DietColors.PrimaryGreen,
                    onClick = onEditParameters
                )
                if (regenerateLockedReason != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = regenerateLockedReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = DietColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun LightMacroTile(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DietColors.AppBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text = label, fontSize = 12.sp, color = DietColors.TextSecondary)
        Spacer(Modifier.height(4.dp))
        Text(text = value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = accent)
    }
}

/**
 * Кілька COOK_TIME_EXCEEDED з окремими днями (старі плани) → одне: «Час готування перевищує ліміт: дні 1, 4, 5, 7».
 * Нові плани вже приходять з одним згрупованим попередженням.
 */
internal fun groupCookTimeWarnings(warnings: List<PlanWarningDto>): List<PlanWarningDto> {
    val perDay = warnings.filter { it.code == "COOK_TIME_EXCEEDED" && it.dayOfWeek != null }
    if (perDay.size <= 1) return warnings
    val days = perDay.mapNotNull { it.dayOfWeek }.distinct().sorted()
    val grouped = PlanWarningDto(
        code = "COOK_TIME_EXCEEDED",
        message = "Час готування перевищує ліміт: дні ${days.joinToString(", ")}."
    )
    val firstIndex = warnings.indexOf(perDay.first())
    return warnings.filterNot { it in perDay }.toMutableList().apply { add(firstIndex.coerceAtMost(size), grouped) }
}

/** Читабельний заголовок попередження замість коду. */
internal fun warningTitle(code: String): String = when (code) {
    "VARIETY_RELAXED" -> "Різноманітність послаблена"
    "COOK_TIME_EXCEEDED" -> "Перевищено час приготування"
    "STALE_PRICE" -> "Застаріла ціна продукту"
    "BUDGET_EXCEEDED" -> "Перевищено тижневий бюджет"
    "VARIETY_EXCEEDED" -> "Перевищено ліміт повторів страви"
    "CALORIES_OUT_OF_RANGE" -> "Калорійність тижня поза межами"
    "CALORIES_DAY_OUT_OF_RANGE" -> "Калорійність дня поза межами"
    "PANTRY_RECALCULATED" -> "Запаси змінилися"
    else -> "Попередження"
}

@Composable
private fun WarningItemCard(
    warning: PlanWarningDto,
    plan: MealPlanResponse,
    onOpenWarningDish: (MealPlanItemResponse) -> Unit
) {
    // М'які обмеження (ціна, різноманітність): жовті; перевищення бюджету / часу: червоні
    val isSoft = warning.code == "STALE_PRICE" || warning.code == "VARIETY_RELAXED" || warning.code == "VARIETY_EXCEEDED" ||
        warning.code == "PANTRY_RECALCULATED"
    val bg = if (isSoft) DietColors.WarningBg else DietColors.ErrorBg
    val border = if (isSoft) DietColors.WarningBorder else DietColors.ErrorBorder
    val contentColor = if (isSoft) DietColors.WarningText else DietColors.ErrorText

    val matchingItem = if (warning.recipeId != null) {
        plan.items.find {
            it.recipeId == warning.recipeId && (warning.dayOfWeek == null || it.dayOfWeek == warning.dayOfWeek)
        }
    } else null

    DietCard(
        containerColor = bg,
        borderColor = border
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = if (isSoft) Icons.Rounded.WarningAmber else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = warningTitle(warning.code),
                    color = contentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = warning.message,
                    color = contentColor.copy(alpha = 0.92f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }
        if (matchingItem != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onOpenWarningDish(matchingItem) },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, contentColor),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = DietColors.CardSurface,
                    contentColor = contentColor
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("Подивитися страву", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

/**
 * «Бюджет замалий»: взяти вже знайдений найдешевший тиждень (з BUDGET_EXCEEDED) або підняти бюджет
 * до мінімуму × 1,15 (вгору до 100 ₴) і скласти меню знову.
 */
@Composable
internal fun BudgetTooSmallActions(
    report: InfeasibilityReportDto,
    isGenerating: Boolean,
    onAcceptCheapest: () -> Unit,
    onRaiseBudget: () -> Unit
) {
    val cheapest = report.cheapestWeekCostUah ?: return
    val over = (cheapest - (report.userMaxBudgetUah ?: cheapest)).coerceAtLeast(0.0)
    Column(modifier = Modifier.fillMaxWidth()) {
        if (report.cheapestPlanId != null) {
            TwoLineDietButton(
                title = "Взяти найдешевший тиждень",
                subtitle = "${formatInt(cheapest.roundToInt())} ₴",
                modifier = Modifier.fillMaxWidth(),
                enabled = !isGenerating,
                onClick = onAcceptCheapest
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "на ${formatInt(over.roundToInt())} ₴ більше бюджету, без оптимізації КБЖВ і різноманітності",
                style = MaterialTheme.typography.bodySmall,
                color = DietColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
        }
        report.suggestedBudgetUah?.let { budget ->
            TwoLineDietButton(
                title = "Збільшити бюджет до ${formatInt(budget.roundToInt())} ₴",
                subtitle = "і скласти меню",
                modifier = Modifier.fillMaxWidth(),
                enabled = !isGenerating,
                outlined = true,
                onClick = onRaiseBudget
            )
        }
    }
}

@Composable
private fun InfeasibleSummaryContent(
    plan: MealPlanResponse,
    isGenerating: Boolean,
    onEditParameters: () -> Unit,
    onRetryGenerate: () -> Unit,
    onAcceptCheapest: () -> Unit,
    onRaiseBudget: () -> Unit
) {
    val report = plan.infeasibilityReport
    // «Бюджет замалий» має власні дії; «Спробувати ще раз» лише коли справді забракло часу
    val budgetTooSmall = report?.budgetTooSmall == true && report.cheapestWeekCostUah != null
    val timedOut = report?.timedOut == true && !budgetTooSmall

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
        Text(
            text = "Діагностика плану",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
        )

        WeekStripSlot(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .padding(bottom = 8.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Не встигли (таймаут): жовтий банер і повтор; доведена нерозв'язність: червоний
            item {
                if (budgetTooSmall) {
                    StatusBannerCard(
                        title = "Бюджет замалий",
                        subtitle = "Навіть найдешевший тиждень дорожчий за бюджет",
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = DietColors.WarningBg,
                        borderColor = DietColors.WarningBorder,
                        contentColor = DietColors.WarningText
                    )
                } else if (timedOut) {
                    StatusBannerCard(
                        title = "Не встигли знайти план",
                        subtitle = "Пошук обмежено в часі, план може існувати. Спробуйте ще раз.",
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = DietColors.WarningBg,
                        borderColor = DietColors.WarningBorder,
                        contentColor = DietColors.WarningText
                    )
                } else {
                    StatusBannerCard(
                        title = "Допустимого плану не знайдено",
                        subtitle = "Оптимізатор не зміг задовольнити всі жорсткі обмеження одночасно",
                        icon = Icons.Rounded.ErrorOutline,
                        backgroundColor = DietColors.ErrorBg,
                        borderColor = DietColors.ErrorBorder,
                        contentColor = DietColors.ErrorText
                    )
                }
            }
            if (budgetTooSmall && report != null) {
                item {
                    BudgetTooSmallActions(
                        report = report,
                        isGenerating = isGenerating,
                        onAcceptCheapest = onAcceptCheapest,
                        onRaiseBudget = onRaiseBudget
                    )
                }
            }
            if (timedOut) {
                item {
                    PrimaryGreenButton(
                        text = if (isGenerating) "Складаємо план…" else "Спробувати ще раз",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { if (!isGenerating) onRetryGenerate() }
                    )
                }
            }

            // Primary cause card with estimated minimum budget
            if (report != null) {
                item {
                    DietCard(modifier = Modifier.fillMaxWidth()) {
                        Text(text = "Основна причина", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = report.primaryReason,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (report.estimatedMinBudgetUah != null && report.userMaxBudgetUah != null) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DietColors.ErrorBg)
                                        .padding(12.dp)
                                ) {
                                    Text("Ваш бюджет", fontSize = 12.sp, color = DietColors.ErrorText)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = formatPrice(report.userMaxBudgetUah),
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = DietColors.ErrorText
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DietColors.SoftGreenBg)
                                        .padding(12.dp)
                                ) {
                                    Text("Мін. оцінка", fontSize = 12.sp, color = DietColors.PrimaryGreen)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = formatPrice(report.estimatedMinBudgetUah),
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = DietColors.PrimaryGreen
                                    )
                                }
                            }
                        }
                    }
                }

                // Secondary factors
                if (report.secondaryFactors.isNotEmpty()) {
                    item {
                        DietCard(modifier = Modifier.fillMaxWidth()) {
                            Text(text = "Додаткові фактори", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            report.secondaryFactors.forEach { factor ->
                                Row(modifier = Modifier.padding(vertical = 3.dp)) {
                                    Text("• ", color = DietColors.TextSecondary, fontWeight = FontWeight.Bold)
                                    Text(text = factor, style = MaterialTheme.typography.bodyMedium, color = DietColors.TextPrimary)
                                }
                            }
                        }
                    }
                }

                // Highlight top recommendation card in soft green (#E6F2EA) + remaining suggestions
                if (report.suggestions.isNotEmpty()) {
                    item {
                        DietCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = DietColors.SoftGreenBg,
                            borderColor = DietColors.SoftGreenBorder
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Lightbulb,
                                    contentDescription = null,
                                    tint = DietColors.PrimaryGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Головна рекомендація",
                                    color = DietColors.PrimaryGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = report.suggestions.first(),
                                color = DietColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp
                            )
                        }
                    }

                    if (report.suggestions.size > 1) {
                        item {
                            DietCard(modifier = Modifier.fillMaxWidth()) {
                                Text(text = "Інші кроки", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(8.dp))
                                report.suggestions.drop(1).forEach { sug ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        color = DietColors.AppBackground,
                                        border = BorderStroke(1.dp, DietColors.CardBorder)
                                    ) {
                                        Text(
                                            text = sug,
                                            modifier = Modifier.padding(12.dp),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = DietColors.TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                PrimaryGreenButton(
                    text = "Змінити параметри",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onEditParameters
                )
            }
        }
    }
}

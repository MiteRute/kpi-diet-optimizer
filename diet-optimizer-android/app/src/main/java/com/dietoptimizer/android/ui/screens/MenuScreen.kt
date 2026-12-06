package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.MealPlanItemResponse
import com.dietoptimizer.android.data.remote.MealPlanSummaryResponse
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Composable
fun MenuScreen(
    uiState: DietUiState,
    estimateRecipeCost: (Long) -> Double,
    onSelectDay: (Int) -> Unit,
    onSelectPlan: (planId: Long, dayOfWeek: Int) -> Unit,
    onOpenDishDetail: (MealPlanItemResponse) -> Unit,
    onGenerateCurrentWeekPlan: () -> Unit,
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

    if (plan == null) {
        EmptyPlanStateCard(
            icon = Icons.Rounded.CalendarMonth,
            title = "Ще немає активного меню",
            subtitle = "Налаштуйте калорії, КБЖВ, тижневий бюджет та згенеруйте оптимальний план харчування на 7 днів.",
            buttonText = "Налаштувати профіль",
            onButtonClick = onGoToProfileSetup
        )
        return
    }

    if (plan.status == PlanStatus.INFEASIBLE) {
        InfeasiblePlanStateCard(
            title = "План не вдалося скласти",
            subtitle = "Останній розрахунок не зміг задовольнити всі обмеження одночасно. Перегляньте діагностику або оновіть параметри профілю.",
            onViewDiagnostics = onGoToSummary,
            onSetupClick = onGoToProfileSetup
        )
        return
    }

    val selectedDay = uiState.selectedDayOfWeek
    val pagerState = rememberPagerState(
        initialPage = (selectedDay - 1).coerceIn(0, 6),
        pageCount = { 7 }
    )
    val coroutineScope = rememberCoroutineScope()

    // Sync pager swipe -> ViewModel selectedDay
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                val day = page + 1
                if (day != uiState.selectedDayOfWeek) {
                    onSelectDay(day)
                }
            }
    }

    // Sync external selectedDay / plan changes -> pager
    LaunchedEffect(plan.id, selectedDay) {
        val targetPage = (selectedDay - 1).coerceIn(0, 6)
        if (pagerState.currentPage != targetPage) {
            pagerState.scrollToPage(targetPage)
        }
    }

    var showHistorySheet by remember { mutableStateOf(false) }

    val orderedPlans = remember(uiState.planHistory) {
        uiState.planHistory
            .filter { it.status == PlanStatus.FEASIBLE }
            .sortedWith(
                compareByDescending<MealPlanSummaryResponse> { parseIsoDateOrNull(it.startDate) ?: LocalDate.MIN }
                    .thenByDescending { it.createdAt.orEmpty() }
                    .thenByDescending { it.id }
            )
    }
    val currentPlanIndex = remember(orderedPlans, plan.id) {
        orderedPlans.indexOfFirst { it.id == plan.id }
    }
    val olderPlan = if (currentPlanIndex >= 0) orderedPlans.getOrNull(currentPlanIndex + 1) else null
    val newerPlan = if (currentPlanIndex > 0) orderedPlans[currentPlanIndex - 1] else null

    val budgetLimit = plan.budgetLimitUah ?: profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble()
    val overBudget = plan.totalCostUah > budgetLimit
    val baseDate = parseIsoDateOrNull(plan.startDate)
    val planDurationDays = (plan.days.maxOfOrNull { it.dayOfWeek } ?: 7).coerceAtLeast(1)
    val lastPlanDate = baseDate?.plusDays((planDurationDays - 1).toLong())
    val today = LocalDate.now()
    val activeCoversToday = baseDate != null && lastPlanDate != null &&
        !today.isBefore(baseDate) && !today.isAfter(lastPlanDate)
    // Тиждень, на який сервер складе план без дати (у вихідні — наступний понеділок)
    val defaultWeekStart = remember(today) { defaultPlanWeekStart(today) }
    val currentWeekPlan = remember(orderedPlans, today) {
        orderedPlans.firstOrNull { summary ->
            val start = parseIsoDateOrNull(summary.startDate) ?: return@firstOrNull false
            val end = start.plusDays(6)
            !today.isBefore(start) && !today.isAfter(end)
        }
    }
    val defaultWeekPlanExists = remember(orderedPlans, defaultWeekStart) {
        orderedPlans.any { parseIsoDateOrNull(it.startDate) == defaultWeekStart }
    }
    // Банер «скласти план» не показуємо, якщо вже є план, що охоплює сьогодні, або план на тиждень за замовчуванням
    val hasCurrentWeekPlan = activeCoversToday || currentWeekPlan != null || defaultWeekPlanExists
    val showExpiredWeekBanner = !hasCurrentWeekPlan
    val returnToCurrentPlan = if (!activeCoversToday && currentWeekPlan != null && currentWeekPlan.id != plan.id) {
        currentWeekPlan
    } else {
        null
    }

    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 48.dp.toPx() } }
    val latestOlderPlan by rememberUpdatedState(olderPlan)
    val latestNewerPlan by rememberUpdatedState(newerPlan)
    val latestSwitching by rememberUpdatedState(uiState.isSwitchingPlan)
    val latestOnSelectPlan by rememberUpdatedState(onSelectPlan)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
        // Pinned compact header + week switcher + 7-day pill bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Меню на тиждень",
                style = MaterialTheme.typography.headlineMedium,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            SoftPillBadge(
                text = "${formatInt(plan.totalCostUah.roundToInt())} / ${formatInt(budgetLimit.roundToInt())}\u00A0₴",
                bgColor = if (overBudget) DietColors.WarningBg else DietColors.SoftGreenBg,
                borderColor = if (overBudget) DietColors.WarningBorder else DietColors.SoftGreenBorder,
                textColor = if (overBudget) DietColors.WarningText else DietColors.PrimaryGreen,
                fontSize = 11.sp,
                horizontalPadding = 8.dp,
                verticalPadding = 4.dp
            )
        }

        // Compact Week Navigation Bar (< date range + calendar icon >)
        WeekNavigationBar(
            dateRangeText = formatPlanDateRange(plan.startDate, planDurationDays),
            canGoOlder = olderPlan != null && !uiState.isSwitchingPlan,
            canGoNewer = newerPlan != null && !uiState.isSwitchingPlan,
            isSwitching = uiState.isSwitchingPlan,
            onGoOlder = { olderPlan?.let { onSelectPlan(it.id, 1) } },
            onGoNewer = { newerPlan?.let { onSelectPlan(it.id, 1) } },
            onOpenHistory = { showHistorySheet = true },
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .padding(bottom = 8.dp)
        )

        // Pinned 7 Day Pills (synced with HorizontalPager; horizontal swipe switches saved weeks)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 10.dp)
                .pointerInput(Unit) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onDragCancel = { totalDrag = 0f },
                        onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                        onDragEnd = {
                            if (!latestSwitching) {
                                when {
                                    totalDrag > swipeThresholdPx -> latestOlderPlan?.let { latestOnSelectPlan(it.id, 1) }
                                    totalDrag < -swipeThresholdPx -> latestNewerPlan?.let { latestOnSelectPlan(it.id, 1) }
                                }
                            }
                            totalDrag = 0f
                        }
                    )
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            (1..7).forEach { day ->
                val active = day == (pagerState.currentPage + 1)
                val dateForDay = baseDate?.plusDays((day - 1).toLong())
                val dayNum = dateForDay?.dayOfMonth?.toString() ?: "$day"
                val weekdayLabel = planDayShortWeekday(plan.startDate, day)
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = if (active) DietColors.PrimaryGreen else DietColors.CardSurface,
                    border = BorderStroke(1.dp, if (active) DietColors.PrimaryGreen else DietColors.CardBorder),
                    onClick = {
                        onSelectDay(day)
                        coroutineScope.launch { pagerState.scrollToPage(day - 1) }
                    }
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = weekdayLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (active) Color.White.copy(alpha = 0.88f) else DietColors.TextSecondary
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = dayNum,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) Color.White else DietColors.TextPrimary
                        )
                    }
                }
            }
        }

        if (showExpiredWeekBanner) {
            ExpiredWeekBannerCard(
                isGenerating = uiState.isGeneratingPlan,
                targetIsNextWeek = defaultWeekStart.isAfter(today),
                onGenerateClick = onGenerateCurrentWeekPlan,
                modifier = Modifier
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 10.dp)
            )
        } else if (returnToCurrentPlan != null) {
            ReturnToCurrentWeekLink(
                enabled = !uiState.isSwitchingPlan,
                onClick = {
                    val targetStart = parseIsoDateOrNull(returnToCurrentPlan.startDate)
                    val targetDay = if (targetStart != null) {
                        val diff = ChronoUnit.DAYS.between(targetStart, today).toInt() + 1
                        if (diff in 1..7) diff else 1
                    } else 1
                    onSelectPlan(returnToCurrentPlan.id, targetDay)
                },
                modifier = Modifier
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 8.dp)
            )
        }

        // Horizontally swipeable days — each day scrolls vertically (DarkHeroCard + Meals together)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            val dayOfWeek = page + 1
            val dayItems = plan.items
                .filter { it.dayOfWeek == dayOfWeek }
                .sortedBy { it.slotIndex }

            val daySummary = plan.days.find { it.dayOfWeek == dayOfWeek }
            val dayCalories = daySummary?.calories ?: dayItems.sumOf { it.calories }
            val dayProtein = daySummary?.protein ?: dayItems.sumOf { it.protein }
            val dayFat = daySummary?.fat ?: dayItems.sumOf { it.fat }
            val dayCarbs = daySummary?.carbs ?: dayItems.sumOf { it.carbs }
            val dayFiber = daySummary?.fiberG ?: dayItems.sumOf { it.fiberG }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Dark Forest Hero Card (scrolls with meals)
                item {
                    DarkHeroCard {
                        Text(
                            text = formatPlanDayDate(plan.startDate, dayOfWeek),
                            color = DietColors.DarkForestMutedText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = formatKcal(dayCalories),
                                color = Color.White,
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DarkHeroStatTile(
                                label = "Білки",
                                value = formatGrams(dayProtein),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            DarkHeroStatTile(
                                label = "Жири",
                                value = formatGrams(dayFat),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            DarkHeroStatTile(
                                label = "Вуглеводи",
                                value = formatGrams(dayCarbs),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Клітковина: ${formatGrams(dayFiber)}",
                            color = DietColors.DarkForestMutedText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Meal Cards
                items(dayItems, key = { it.id }) { meal ->
                    val estCost = estimateRecipeCost(meal.recipeId)
                    val costPart = if (estCost > 0.0) " · ~${formatPrice(estCost)}" else ""

                    DietCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenDishDetail(meal) }
                    ) {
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
            }
        }
    }

    if (showHistorySheet) {
        val selectedDate = baseDate?.plusDays((selectedDay - 1).toLong())
        PlanHistorySheet(
            orderedPlans = orderedPlans,
            activePlanId = plan.id,
            activePlanStartDate = baseDate,
            selectedDate = selectedDate,
            activePlanDurationDays = planDurationDays,
            onSelectPlan = onSelectPlan,
            onDismiss = { showHistorySheet = false }
        )
    }
}

@Composable
private fun WeekNavigationBar(
    dateRangeText: String,
    canGoOlder: Boolean,
    canGoNewer: Boolean,
    isSwitching: Boolean,
    onGoOlder: () -> Unit,
    onGoNewer: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = DietColors.CardSurface,
        border = BorderStroke(1.dp, DietColors.CardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onGoOlder,
                enabled = canGoOlder,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = "Попередній тиждень",
                    tint = if (canGoOlder) DietColors.TextPrimary else DietColors.TextSecondary.copy(alpha = 0.32f),
                    modifier = Modifier.size(20.dp)
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenHistory)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = dateRangeText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = DietColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(6.dp))
                if (isSwitching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = DietColors.PrimaryGreen,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = "Історія планів",
                        tint = DietColors.PrimaryGreen,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            IconButton(
                onClick = onGoNewer,
                enabled = canGoNewer,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Наступний тиждень",
                    tint = if (canGoNewer) DietColors.TextPrimary else DietColors.TextSecondary.copy(alpha = 0.32f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ReturnToCurrentWeekLink(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = DietColors.SoftGreenBg.copy(alpha = 0.7f),
            border = BorderStroke(1.dp, DietColors.SoftGreenBorder),
            enabled = enabled,
            onClick = onClick
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "Повернутися до поточного тижня",
                    color = DietColors.PrimaryGreen,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = DietColors.PrimaryGreen,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun ExpiredWeekBannerCard(
    isGenerating: Boolean,
    onGenerateClick: () -> Unit,
    /** true у вихідні: сервер складе план на наступний тиждень. */
    targetIsNextWeek: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = DietColors.WarningBg,
        border = BorderStroke(1.dp, DietColors.WarningBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(DietColors.WarningText.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = DietColors.WarningText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (targetIsNextWeek) "Скоро новий тиждень" else "Почався новий тиждень",
                        color = DietColors.WarningText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (targetIsNextWeek) {
                            "Складіть меню на наступний тиждень — з понеділка по неділю."
                        } else {
                            "Цей план складено на минулий тиждень. Згенеруйте актуальне меню на поточний тиждень."
                        },
                        color = DietColors.WarningText.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onGenerateClick,
                enabled = !isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DietColors.WarningText,
                    contentColor = Color.White,
                    disabledContainerColor = DietColors.WarningText.copy(alpha = 0.72f),
                    disabledContentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Генерація плану...",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                } else {
                    Text(
                        text = if (targetIsNextWeek) "Скласти на наступний тиждень" else "Оновити на цей тиждень",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

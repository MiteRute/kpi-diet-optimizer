package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import com.dietoptimizer.android.data.remote.weekTotalUah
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
    /** Вибраний тиждень минув: лише перегляд, без генерації. */
    isPastWeek: Boolean,
    estimateRecipeCost: (Long) -> Double,
    onSelectDay: (Int) -> Unit,
    /** Свайп по днях: -1 попередній тиждень, +1 наступний. */
    onShiftWeek: (Int) -> Unit,
    onOpenDishDetail: (MealPlanItemResponse) -> Unit,
    onGenerateWeekPlan: () -> Unit,
    onGoToCurrentWeek: () -> Unit,
    onGoToProfileSetup: () -> Unit,
    onEditGenerationParams: () -> Unit,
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

    if (plan == null && profile != null && !uiState.isSwitchingPlan) {
        if (isPastWeek) {
            EmptyWeekStateCard(
                screenTitle = "Меню на тиждень",
                icon = Icons.Rounded.CalendarMonth,
                title = "На цей тиждень плану немає",
                subtitle = "Минулі тижні доступні лише для перегляду.",
                buttonText = "До поточного тижня",
                onButtonClick = onGoToCurrentWeek
            )
        } else {
            EmptyWeekStateCard(
                screenTitle = "Меню на тиждень",
                icon = Icons.Rounded.CalendarMonth,
                title = "На цей тиждень меню ще немає",
                subtitle = "Складемо меню на 7 днів з урахуванням бюджету, КБЖВ і домашніх запасів. Це займе до 30 секунд.",
                buttonText = if (uiState.isGeneratingPlan) "Генерація плану..." else "Скласти меню на цей тиждень",
                onButtonClick = { if (!uiState.isGeneratingPlan) onGenerateWeekPlan() },
                paramsText = generationParamsLine(profile),
                onEditParams = onEditGenerationParams
            )
        }
        return
    }

    if (plan == null && uiState.isSwitchingPlan) {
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
        EmptyWeekStateCard(
            screenTitle = "Меню на тиждень",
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
            screenTitle = "Меню на тиждень",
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

    val budgetLimit = plan.budgetLimitUah ?: profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble()
    val overBudget = plan.weekTotalUah() > budgetLimit
    val baseDate = parseIsoDateOrNull(plan.startDate)
    val planDurationDays = (plan.days.maxOfOrNull { it.dayOfWeek } ?: 7).coerceAtLeast(1)
    val lastPlanDate = baseDate?.plusDays((planDurationDays - 1).toLong())
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 48.dp.toPx() } }
    val latestSwitching by rememberUpdatedState(uiState.isSwitchingPlan)
    val latestOnShiftWeek by rememberUpdatedState(onShiftWeek)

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
                text = "${formatInt(plan.weekTotalUah().roundToInt())} / ${formatInt(budgetLimit.roundToInt())}\u00A0₴",
                bgColor = if (overBudget) DietColors.WarningBg else DietColors.SoftGreenBg,
                borderColor = if (overBudget) DietColors.WarningBorder else DietColors.SoftGreenBorder,
                textColor = if (overBudget) DietColors.WarningText else DietColors.PrimaryGreen,
                fontSize = 11.sp,
                horizontalPadding = 8.dp,
                verticalPadding = 4.dp
            )
        }

        WeekStripSlot(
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
                                    totalDrag > swipeThresholdPx -> latestOnShiftWeek(-1)
                                    totalDrag < -swipeThresholdPx -> latestOnShiftWeek(1)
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

        // Horizontally swipeable days: each day scrolls vertically (DarkHeroCard + Meals together)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            // Кожен день має свій список; при зміні дня або тижня він повертається на початок,
            // щоб картка дня не лишалася обрізаною
            val dayListState = rememberLazyListState()
            LaunchedEffect(pagerState.currentPage, uiState.selectedWeekStart, plan.id) {
                if (pagerState.currentPage == page && dayListState.firstVisibleItemIndex + dayListState.firstVisibleItemScrollOffset > 0) {
                    dayListState.scrollToItem(0)
                }
            }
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
                state = dayListState,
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
}

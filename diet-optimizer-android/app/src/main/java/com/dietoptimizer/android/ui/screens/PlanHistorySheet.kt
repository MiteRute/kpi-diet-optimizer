package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dietoptimizer.android.data.remote.MealPlanSummaryResponse
import com.dietoptimizer.android.ui.components.formatYearMonthUk
import com.dietoptimizer.android.ui.components.parseIsoDateOrNull
import com.dietoptimizer.android.ui.theme.DietColors
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil

private val CALENDAR_WEEKDAY_LABELS = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanHistorySheet(
    orderedPlans: List<MealPlanSummaryResponse>,
    activePlanId: Long?,
    activePlanStartDate: LocalDate?,
    selectedDate: LocalDate?,
    activePlanDurationDays: Int,
    onSelectPlan: (planId: Long, dayOfWeek: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val parentNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val safeBottomPadding = maxOf(parentNavBarBottom, 36.dp) + 12.dp

    var displayedMonth by remember(selectedDate, activePlanStartDate) {
        mutableStateOf(YearMonth.from(selectedDate ?: activePlanStartDate ?: LocalDate.now()))
    }
    val today = remember { LocalDate.now() }

    val activeDateToDay = remember(activePlanStartDate, activePlanDurationDays) {
        val map = LinkedHashMap<LocalDate, Int>()
        if (activePlanStartDate != null) {
            val safeDays = activePlanDurationDays.coerceAtLeast(1)
            for (day in 1..safeDays) {
                map[activePlanStartDate.plusDays((day - 1).toLong())] = day
            }
        }
        map
    }

    val otherDateToPlan = remember(orderedPlans, activePlanId) {
        val map = HashMap<LocalDate, Pair<MealPlanSummaryResponse, Int>>()
        for (summary in orderedPlans) {
            if (summary.id == activePlanId) continue
            val start = parseIsoDateOrNull(summary.startDate) ?: continue
            for (day in 1..7) {
                val date = start.plusDays((day - 1).toLong())
                if (!map.containsKey(date)) {
                    map[date] = summary to day
                }
            }
        }
        map
    }

    // Modal sheet via Dialog (same non-swipeable pattern as the exclusions & pantry modals)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding(),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = DietColors.CardSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = safeBottomPadding)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Історія планів",
                            style = MaterialTheme.typography.titleLarge
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Закрити",
                                tint = DietColors.TextSecondary
                            )
                        }
                    }

                    MiniMonthCalendarCard(
                        displayedMonth = displayedMonth,
                        today = today,
                        activeDateToDay = activeDateToDay,
                        otherDateToPlan = otherDateToPlan,
                        onPreviousMonth = { displayedMonth = displayedMonth.minusMonths(1) },
                        onNextMonth = { displayedMonth = displayedMonth.plusMonths(1) },
                        onDayClick = { date ->
                            val activeDay = activeDateToDay[date]
                            val otherMatch = otherDateToPlan[date]
                            if (activeDay != null && activePlanId != null) {
                                onSelectPlan(activePlanId, activeDay)
                                onDismiss()
                            } else if (otherMatch != null) {
                                onSelectPlan(otherMatch.first.id, otherMatch.second)
                                onDismiss()
                            }
                        },
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )

                    Spacer(Modifier.height(12.dp))

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(DietColors.SoftGreenBg)
                                    .border(1.dp, DietColors.SoftGreenBorder, RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "Відкритий тиждень",
                                fontSize = 12.sp,
                                color = DietColors.TextSecondary
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(DietColors.PrimaryGreen)
                            )
                            Text(
                                text = "Інші збережені тижні (натисніть на дату)",
                                fontSize = 12.sp,
                                color = DietColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniMonthCalendarCard(
    displayedMonth: YearMonth,
    today: LocalDate,
    activeDateToDay: Map<LocalDate, Int>,
    otherDateToPlan: Map<LocalDate, Pair<MealPlanSummaryResponse, Int>>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDayClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val weeks = remember(displayedMonth) {
        val firstOfMonth = displayedMonth.atDay(1)
        val leadingDays = firstOfMonth.dayOfWeek.value - 1
        val daysInMonth = displayedMonth.lengthOfMonth()
        val rowCount = maxOf(5, ceil((leadingDays + daysInMonth) / 7.0).toInt())
        val gridStart = firstOfMonth.minusDays(leadingDays.toLong())
        List(rowCount * 7) { offset -> gridStart.plusDays(offset.toLong()) }.chunked(7)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = DietColors.AppBackground,
        border = BorderStroke(1.dp, DietColors.CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            // Month + year header with < > navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onPreviousMonth,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Попередній місяць",
                        tint = DietColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = formatYearMonthUk(displayedMonth),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = DietColors.TextPrimary
                )
                IconButton(
                    onClick = onNextMonth,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Наступний місяць",
                        tint = DietColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // Weekday labels row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                CALENDAR_WEEKDAY_LABELS.forEach { dayLabel ->
                    Text(
                        text = dayLabel,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DietColors.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // Fixed-height calendar grid (5 or 6 full rows evenly distributed across 240.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                weeks.forEach { week ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        week.forEach { date ->
                            val isCurrentMonth = date.month == displayedMonth.month && date.year == displayedMonth.year
                            val isInActivePlan = activeDateToDay.containsKey(date)
                            val hasOtherPlan = otherDateToPlan.containsKey(date)
                            val isSelectable = isInActivePlan || hasOtherPlan
                            val isToday = date == today

                            val cellBg = when {
                                isInActivePlan && isCurrentMonth -> DietColors.SoftGreenBg
                                isInActivePlan -> DietColors.SoftGreenBg.copy(alpha = 0.45f)
                                else -> Color.Transparent
                            }
                            val cellBorder = when {
                                isInActivePlan && isToday && isCurrentMonth ->
                                    BorderStroke(1.5.dp, DietColors.PrimaryGreen)
                                isInActivePlan && isToday ->
                                    BorderStroke(1.dp, DietColors.PrimaryGreen.copy(alpha = 0.45f))
                                isInActivePlan && isCurrentMonth ->
                                    BorderStroke(1.dp, DietColors.SoftGreenBorder)
                                isInActivePlan ->
                                    BorderStroke(1.dp, DietColors.SoftGreenBorder.copy(alpha = 0.45f))
                                isToday && isCurrentMonth ->
                                    BorderStroke(1.dp, DietColors.CardBorder)
                                isToday ->
                                    BorderStroke(1.dp, DietColors.CardBorder.copy(alpha = 0.6f))
                                else -> null
                            }
                            val textColor = when {
                                isInActivePlan && isCurrentMonth -> DietColors.PrimaryGreen
                                isInActivePlan -> DietColors.PrimaryGreen.copy(alpha = 0.52f)
                                hasOtherPlan && isCurrentMonth -> DietColors.TextPrimary
                                hasOtherPlan -> DietColors.TextPrimary.copy(alpha = 0.45f)
                                isToday && isCurrentMonth -> DietColors.TextPrimary
                                isToday -> DietColors.TextSecondary.copy(alpha = 0.55f)
                                isCurrentMonth -> DietColors.TextSecondary
                                else -> DietColors.TextSecondary.copy(alpha = 0.34f)
                            }
                            val dotColor = when {
                                !isInActivePlan && hasOtherPlan && isCurrentMonth -> DietColors.PrimaryGreen
                                !isInActivePlan && hasOtherPlan -> DietColors.PrimaryGreen.copy(alpha = 0.45f)
                                else -> Color.Transparent
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cellBg)
                                    .then(
                                        if (cellBorder != null) {
                                            Modifier.border(cellBorder, RoundedCornerShape(10.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .then(
                                        if (isSelectable) {
                                            Modifier.clickable { onDayClick(date) }
                                        } else {
                                            Modifier
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = date.dayOfMonth.toString(),
                                        fontSize = 13.sp,
                                        fontWeight = if (isInActivePlan || hasOtherPlan || isToday) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        color = textColor,
                                        lineHeight = 14.sp
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(4.5.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.dietoptimizer.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.ui.theme.DietColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val WEEK_STRIP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")

/**
 * Тижнева смуга поточного екрана. Обгортка вкладок «Меню», «Кошик», «Підсумок» передає її сюди,
 * а кожен екран ставить [WeekStripSlot] під свій заголовок. Поза цими вкладками null.
 */
val LocalWeekStrip = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

/** Місце тижневої смуги під заголовком екрана (нічого, якщо смуги немає). */
@Composable
fun WeekStripSlot(modifier: Modifier = Modifier) {
    val strip = LocalWeekStrip.current ?: return
    Box(modifier = modifier.fillMaxWidth()) { strip() }
}

/** Заголовок екрана й тижнева смуга під ним для порожнього стану (план тижня відсутній або недопустимий). */
@Composable
fun WeekScreenHeader(title: String?) {
    if (LocalWeekStrip.current == null || title == null) return
    Text(
        text = title,
        style = MaterialTheme.typography.headlineMedium,
        fontSize = 20.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
    )
    WeekStripSlot(modifier = Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp))
}

/** «08.12 - 14.12» для тижня з понеділком [weekStart]. */
fun formatWeekStrip(weekStart: LocalDate): String =
    "${weekStart.format(WEEK_STRIP_FORMAT)} - ${weekStart.plusDays(6).format(WEEK_STRIP_FORMAT)}"

/**
 * Тижнева смуга «< 08.12 - 14.12 >» над «Меню», «Кошиком» і «Підсумком»: один вибраний тиждень на всі вкладки.
 * Натиск на дати повертає до поточного тижня; меню ⋮ видаляє план вибраного тижня (з підтвердженням).
 */
@Composable
fun PlanWeekStrip(
    weekStart: LocalDate,
    caption: String?,
    canGoPrev: Boolean,
    canGoNext: Boolean,
    isSwitching: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onGoToCurrentWeek: () -> Unit,
    canDeletePlan: Boolean,
    planPurchased: Boolean,
    onDeletePlan: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = DietColors.CardSurface,
            border = BorderStroke(1.dp, DietColors.CardBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrev, enabled = canGoPrev && !isSwitching, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "Попередній тиждень",
                        tint = if (canGoPrev) DietColors.TextPrimary else DietColors.TextSecondary.copy(alpha = 0.32f),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onGoToCurrentWeek)
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = formatWeekStrip(weekStart),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DietColors.TextPrimary
                    )
                    if (isSwitching) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = DietColors.PrimaryGreen,
                            strokeWidth = 2.dp
                        )
                    }
                }
                IconButton(onClick = onNext, enabled = canGoNext && !isSwitching, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Наступний тиждень",
                        tint = if (canGoNext) DietColors.TextPrimary else DietColors.TextSecondary.copy(alpha = 0.32f),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Дії з планом тижня",
                            tint = DietColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = DietColors.CardSurface
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Видалити план тижня",
                                    color = if (canDeletePlan) DietColors.ErrorText else DietColors.TextSecondary
                                )
                            },
                            enabled = canDeletePlan,
                            onClick = {
                                menuOpen = false
                                confirmDelete = true
                            }
                        )
                    }
                }
            }
        }
        if (caption != null) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelMedium,
                color = DietColors.TextSecondary,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp)
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = DietColors.CardSurface,
            title = { Text("Видалити план на ${formatWeekStrip(weekStart)}?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = if (planPurchased) {
                        "План позначено «Я купив(ла)». Спершу домашні запаси повернуться до стану до покупки, потім план буде видалено."
                    } else {
                        "Меню й кошик цього тижня буде видалено."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDeletePlan()
                }) {
                    Text("Видалити", color = DietColors.ErrorText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Скасувати", color = DietColors.TextSecondary)
                }
            }
        )
    }
}

package com.dietoptimizer.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dietoptimizer.android.data.remote.MealType
import com.dietoptimizer.android.data.remote.PrepType
import com.dietoptimizer.android.ui.theme.DietColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val numberFormatSymbols = DecimalFormatSymbols(Locale.US).apply {
    groupingSeparator = ' '
    decimalSeparator = '.'
}
private val intGroupingFormat = DecimalFormat("#,###", numberFormatSymbols)
private val priceFormat = DecimalFormat("#,##0.00", numberFormatSymbols)

fun formatInt(value: Int): String = intGroupingFormat.format(value)
fun formatKcal(value: Double): String = intGroupingFormat.format(value.roundToInt())
fun formatGrams(value: Double): String = "${value.roundToInt()}\u00A0г"
fun formatPrice(value: Double): String = "${priceFormat.format(value)}\u00A0₴"

fun formatProductAmount(grams: Int, displayUnit: String = "г", unitWeightG: Int = 1): String {
    if (displayUnit == "шт" && unitWeightG > 0) {
        val pieces = (grams.toDouble() / unitWeightG.toDouble()).roundToInt()
        return "$pieces\u00A0шт"
    }
    val unit = displayUnit.ifBlank { "г" }
    return "$grams\u00A0$unit"
}
fun formatDelta(value: Double, unit: String): String {
    val rounded = value.roundToInt()
    val sign = if (rounded > 0) "+" else ""
    return "$sign$rounded\u00A0$unit"
}

fun formatPriceDelta(value: Double): String {
    val sign = if (value > 0.005) "+" else ""
    return "$sign${priceFormat.format(value)}\u00A0₴"
}

fun MealType.ukLabel(): String = when (this) {
    MealType.BREAKFAST -> "Сніданок"
    MealType.LUNCH -> "Обід"
    MealType.DINNER -> "Вечеря"
    MealType.SNACK -> "Перекус"
}

fun PrepType.ukLabel(): String = when (this) {
    PrepType.READY_MADE -> "Готова їжа"
    PrepType.SEMI_FINISHED -> "Напівфабрикати"
    PrepType.FROM_SCRATCH -> "Приготування з нуля"
}

fun dayShortName(dayOfWeek: Int): String = when (dayOfWeek) {
    1 -> "Пн"
    2 -> "Вт"
    3 -> "Ср"
    4 -> "Чт"
    5 -> "Пт"
    6 -> "Сб"
    7 -> "Нд"
    else -> "Д$dayOfWeek"
}

fun planDayShortWeekday(startDateIso: String?, planDayIndex: Int): String {
    if (startDateIso.isNullOrBlank()) return dayShortName(planDayIndex)
    return try {
        val actualDate = LocalDate.parse(startDateIso).plusDays((planDayIndex - 1).toLong())
        dayShortName(actualDate.dayOfWeek.value)
    } catch (_: Exception) {
        dayShortName(planDayIndex)
    }
}

private val UK_MONTHS_NOMINATIVE = listOf(
    "Січень", "Лютий", "Березень", "Квітень", "Травень", "Червень",
    "Липень", "Серпень", "Вересень", "Жовтень", "Листопад", "Грудень"
)

private val UK_MONTHS_GENITIVE = listOf(
    "січня", "лютого", "березня", "квітня", "травня", "червня",
    "липня", "серпня", "вересня", "жовтня", "листопада", "грудня"
)

private val UK_MONTHS_SHORT = listOf(
    "січ.", "лют.", "бер.", "квіт.", "трав.", "черв.",
    "лип.", "серп.", "вер.", "жовт.", "лис.", "груд."
)

fun parseIsoDateOrNull(isoDate: String?): LocalDate? {
    if (isoDate.isNullOrBlank()) return null
    return try {
        LocalDate.parse(isoDate)
    } catch (_: Exception) {
        null
    }
}

/**
 * Понеділок тижня, на який сервер складе план без дати (дзеркало PlanWeek.defaultStart на бекенді):
 * у суботу й неділю: наступний понеділок, інакше, понеділок поточного тижня.
 */
fun defaultPlanWeekStart(today: LocalDate): LocalDate {
    val dow = today.dayOfWeek
    return if (dow == java.time.DayOfWeek.SATURDAY || dow == java.time.DayOfWeek.SUNDAY) {
        today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))
    } else {
        today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
    }
}

fun formatPlanDateRange(startDateIso: String?, durationDays: Int = 7): String {
    val start = parseIsoDateOrNull(startDateIso) ?: return startDateIso.orEmpty()
    val safeDays = durationDays.coerceAtLeast(1)
    val end = start.plusDays((safeDays - 1).toLong())
    return if (start.year == end.year && start.month == end.month) {
        "${start.dayOfMonth}-${end.dayOfMonth} ${UK_MONTHS_GENITIVE[start.monthValue - 1]}"
    } else {
        "${start.dayOfMonth} ${UK_MONTHS_SHORT[start.monthValue - 1]} - ${end.dayOfMonth} ${UK_MONTHS_SHORT[end.monthValue - 1]}"
    }
}

fun formatYearMonthUk(yearMonth: YearMonth): String {
    return "${UK_MONTHS_NOMINATIVE[yearMonth.monthValue - 1]} ${yearMonth.year}"
}

fun formatPlanDayDate(startDateIso: String?, dayOfWeek: Int): String {
    if (startDateIso.isNullOrBlank()) return "День $dayOfWeek"
    return try {
        val base = LocalDate.parse(startDateIso)
        val date = base.plusDays((dayOfWeek - 1).toLong())
        val formatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("uk-UA"))
        date.format(formatter).replaceFirstChar { it.uppercaseChar() }
    } catch (_: Exception) {
        "День $dayOfWeek"
    }
}

@Composable
fun DietCard(
    modifier: Modifier = Modifier,
    containerColor: Color = DietColors.CardSurface,
    borderColor: Color = DietColors.CardBorder,
    cornerRadius: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier.then(
            if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
        ),
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun AppLogoBadge(size: Dp = 44.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(DietColors.PrimaryGreen),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Restaurant,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

@Composable
fun PrimaryGreenButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = DietColors.PrimaryGreen,
            contentColor = Color.White,
            disabledContainerColor = DietColors.PrimaryGreen.copy(alpha = 0.45f),
            disabledContentColor = Color.White
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Кнопка з двома рядками: [title] і під ним [subtitle] (сума, наслідок). Висота за вмістом (від 52 dp), текст
 * переноситься, а не обрізається: на 360 dp і при великому шрифті нічого не ховається за «…».
 */
@Composable
fun TwoLineDietButton(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    outlined: Boolean = false
) {
    // Колір тексту задаємо явно: тема дає LocalTextStyle з кольором, і він перебиває contentColor кнопки
    val content: @Composable RowScope.(Color) -> Unit = { textColor ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = textColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                color = textColor,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center
            )
        }
    }
    val sized = modifier.heightIn(min = 52.dp)
    val padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    if (outlined) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = sized,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (enabled) DietColors.PrimaryGreen else DietColors.CardBorder),
            contentPadding = padding,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = DietColors.CardSurface,
                contentColor = DietColors.PrimaryGreen,
                disabledContainerColor = DietColors.CardSurface,
                disabledContentColor = DietColors.TextSecondary.copy(alpha = 0.6f)
            ),
            content = { content(Color.Unspecified) }
        )
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = sized,
            shape = RoundedCornerShape(14.dp),
            contentPadding = padding,
            colors = ButtonDefaults.buttonColors(
                containerColor = DietColors.PrimaryGreen,
                contentColor = Color.White,
                disabledContainerColor = DietColors.PrimaryGreen.copy(alpha = 0.45f),
                disabledContentColor = Color.White
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
            content = { content(Color.White) }
        )
    }
}

@Composable
fun OutlinedDietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color = DietColors.CardBorder,
    textColor: Color = DietColors.TextPrimary,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (enabled) borderColor else DietColors.CardBorder),
        contentPadding = contentPadding,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = DietColors.CardSurface,
            contentColor = textColor,
            disabledContainerColor = DietColors.CardSurface,
            disabledContentColor = DietColors.TextSecondary.copy(alpha = 0.6f)
        )
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CircularStepperButton(
    isIncrement: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val bgColor = if (isIncrement) DietColors.PrimaryGreen else DietColors.CardSurface
    val tintColor = if (isIncrement) Color.White else DietColors.TextPrimary
    val border = if (isIncrement) null else BorderStroke(1.dp, DietColors.CardBorder)

    Surface(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = if (enabled) bgColor else bgColor.copy(alpha = 0.4f),
        border = border
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isIncrement) Icons.Default.Add else Icons.Default.Remove,
                contentDescription = if (isIncrement) "Збільшити" else "Зменшити",
                tint = tintColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MacroProgressBar(
    label: String,
    valueText: String,
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = DietColors.TextPrimary, fontWeight = FontWeight.Medium)
            Text(text = valueText, style = MaterialTheme.typography.bodyMedium, color = DietColors.TextSecondary, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(DietColors.MacroTrack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
    }
}

/**
 * Повзунок пріоритету 1-5 (крок 1): зелений трек і бігунок, над бігунком, темна пігулка з білою цифрою.
 */
@Composable
fun PrioritySliderItem(
    title: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    enabled: Boolean = true,
    subtitle: String? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp)
        if (subtitle != null) {
            Text(text = subtitle, style = MaterialTheme.typography.labelMedium, color = DietColors.TextSecondary)
        }
        Spacer(Modifier.height(6.dp))
        // Пігулка зі значенням рухається разом із бігунком: трек Slider відступає на півширини бігунка (10.dp) з боків
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val badgeWidth = 28.dp
            val thumbHalf = 10.dp
            val fraction = (value.coerceIn(1, 5) - 1) / 4f
            val centerX = thumbHalf + (maxWidth - thumbHalf * 2) * fraction
            Box(
                modifier = Modifier
                    .offset(x = centerX - badgeWidth / 2)
                    .width(badgeWidth)
                    .clip(RoundedCornerShape(8.dp))
                    .background(DietColors.CharcoalBadge)
                    .padding(vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = value.toString(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(1, 5)) },
            enabled = enabled,
            valueRange = 1f..5f,
            steps = 3,
            colors = SliderDefaults.colors(
                thumbColor = DietColors.PrimaryGreen,
                activeTrackColor = DietColors.PrimaryGreen,
                inactiveTrackColor = DietColors.MacroTrack,
                // Усі 5 поділок видимі: білі на активній частині, напівпрозорі зелені на неактивній
                // (раніше колір неактивних поділок збігався з треком #E6EAE4, і поділка «4» зникала)
                activeTickColor = Color.White,
                inactiveTickColor = DietColors.PrimaryGreen.copy(alpha = 0.45f)
            )
        )
    }
}

/** «Бюджет 3 000 ₴ · вартість 3 · КБЖВ 3 · час 3 · різноманітність 5»: назви пріоритетів як у профілі. */
fun generationParamsLine(profile: com.dietoptimizer.android.data.remote.ProfileResponse?): String? {
    profile ?: return null
    return "Бюджет ${formatInt(profile.maxWeeklyBudgetUah.roundToInt())} ₴ · " +
        "вартість ${profile.priorityCost} · КБЖВ ${profile.priorityMacros} · " +
        "час ${profile.priorityTime} · різноманітність ${profile.priorityVariety}"
}

@Composable
/**
 * Порожній стан тижня на «Меню», «Кошик» і «Підсумок»: один компонент, тож картка стоїть у тому самому місці
 * (від верху, не по центру) і має ту саму ширину; іконка, заголовок, опис (тексти розраховані на три рядки,
 * без резервування порожніх рядків), однаковий відступ до кнопки, далі рядок параметрів і «Змінити параметри».
 * Між екранами відрізняються лише іконка, заголовок і опис.
 */
fun EmptyWeekStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    buttonText: String,
    onButtonClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Заголовок екрана: показується разом із тижневою смугою над карткою. */
    screenTitle: String? = null,
    /** Звичайний текст під кнопкою: поточні параметри генерації (сам не натискається). */
    paramsText: String? = null,
    /** Текстова кнопка «Змінити параметри» під [paramsText]: редагування профілю з кроку 1. */
    onEditParams: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
      WeekScreenHeader(screenTitle)
      Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = EMPTY_WEEK_CARD_TOP, bottom = 24.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        DietCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = DietColors.PrimaryGreen,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = DietColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(EMPTY_WEEK_BUTTON_GAP))
                PrimaryGreenButton(
                    text = buttonText,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onButtonClick
                )
                if (paramsText != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = paramsText,
                        style = MaterialTheme.typography.bodySmall,
                        color = DietColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (onEditParams != null) {
                        TextButton(onClick = onEditParams) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = DietColors.PrimaryGreen
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Змінити параметри",
                                style = MaterialTheme.typography.labelLarge,
                                color = DietColors.PrimaryGreen
                            )
                        }
                    }
                }
            }
        }
    }
      }
}

@Composable
fun InfeasiblePlanStateCard(
    title: String,
    subtitle: String,
    onViewDiagnostics: () -> Unit,
    onSetupClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Заголовок екрана: показується разом із тижневою смугою над карткою. */
    screenTitle: String? = null
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
      WeekScreenHeader(screenTitle)
      Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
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
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = DietColors.ErrorText,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                PrimaryGreenButton(
                    text = "Переглянути діагностику",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onViewDiagnostics
                )
                Spacer(Modifier.height(10.dp))
                OutlinedDietButton(
                    text = "Налаштувати профіль",
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = DietColors.PrimaryGreen,
                    textColor = DietColors.PrimaryGreen,
                    onClick = onSetupClick
                )
            }
        }
    }
      }
}

@Composable
fun StatusBannerCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    backgroundColor: Color,
    borderColor: Color,
    contentColor: Color,
    action: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = contentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = contentColor.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
            if (action != null) {
                Spacer(Modifier.width(8.dp))
                action()
            }
        }
    }
}

@Composable
fun DarkHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = DietColors.DarkForest
    ) {
        Column(modifier = Modifier.padding(18.dp), content = content)
    }
}

@Composable
fun DarkHeroStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    labelMaxLines: Int = 1,
    valueMaxLines: Int = 1,
    backgroundColor: Color = DietColors.DarkForestTile,
    labelColor: Color = DietColors.DarkForestMutedText,
    valueColor: Color = Color.White,
    /** Додатковий рядок під значенням (напр. «45 ₴» під «320 г»). */
    secondaryValue: String? = null,
    /** Підпис завжди в один рядок: шрифт зменшується (до 7 sp), поки підпис не вміститься. */
    fitLabelToOneLine: Boolean = false
) {
    // Підпис і значення одне під одним угорі плитки; плитки ряду мають однакову висоту (fillMaxHeight),
    // тож вільне місце лишається внизу, а не між підписом і числом
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Top
    ) {
        if (fitLabelToOneLine) {
            var labelSize by remember(label) { mutableStateOf(11.sp) }
            var fitted by remember(label) { mutableStateOf(false) }
            Text(
                text = label,
                color = labelColor,
                fontSize = labelSize,
                lineHeight = 14.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier.drawWithContent { if (fitted) drawContent() },
                onTextLayout = { layout ->
                    if (layout.didOverflowWidth && labelSize.value > 7f) {
                        labelSize = (labelSize.value - 0.5f).sp
                    } else {
                        fitted = true
                    }
                }
            )
        } else {
            Text(
                text = label,
                color = labelColor,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = labelMaxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            maxLines = valueMaxLines,
            overflow = TextOverflow.Ellipsis
        )
        if (secondaryValue != null) {
            Text(
                text = secondaryValue,
                color = valueColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SelectableDietChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedBgColor: Color = DietColors.SoftGreenBg,
    unselectedBgColor: Color = DietColors.AppBackground,
    selectedBorderColor: Color = DietColors.PrimaryGreen,
    unselectedBorderColor: Color = DietColors.CardBorder,
    selectedTextColor: Color = DietColors.PrimaryGreen,
    unselectedTextColor: Color = DietColors.TextPrimary,
    fontSize: TextUnit = 13.sp,
    horizontalPadding: Dp = 12.dp,
    verticalPadding: Dp = 7.dp
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (selected) selectedBgColor else unselectedBgColor,
        border = BorderStroke(1.dp, if (selected) selectedBorderColor else unselectedBorderColor),
        enabled = enabled,
        onClick = onClick
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding),
                color = if (selected) selectedTextColor else unselectedTextColor,
                fontWeight = FontWeight.Medium,
                fontSize = fontSize,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun SoftPillBadge(
    text: String,
    bgColor: Color = DietColors.SoftGreenBg,
    borderColor: Color = DietColors.SoftGreenBorder,
    textColor: Color = DietColors.PrimaryGreen,
    fontSize: TextUnit = 12.sp,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 5.dp
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .padding(horizontal = horizontalPadding, vertical = verticalPadding)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DietSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
    ) { data ->
        key(data) {
            val dismissState = rememberSwipeToDismissBoxState(
                confirmValueChange = { value ->
                    if (value == SwipeToDismissBoxValue.StartToEnd || value == SwipeToDismissBoxValue.EndToStart) {
                        data.dismiss()
                        true
                    } else {
                        false
                    }
                }
            )
            SwipeToDismissBox(
                state = dismissState,
                backgroundContent = {},
                enableDismissFromStartToEnd = true,
                enableDismissFromEndToStart = true
            ) {
                Snackbar(
                    modifier = Modifier.padding(12.dp),
                    containerColor = Color(0xFF10261A),
                    contentColor = Color.White,
                    actionContentColor = DietColors.SoftGreenBg,
                    action = data.visuals.actionLabel?.let { actionLabel ->
                        {
                            TextButton(onClick = { data.performAction() }) {
                                Text(
                                    text = actionLabel,
                                    color = DietColors.SoftGreenBg,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                ) {
                    Text(
                        text = data.visuals.message,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
                    )
                }
            }
        }
    }
}

@Composable
fun PlanGeneratingDialog() {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = DietColors.CardSurface,
            border = BorderStroke(1.dp, DietColors.CardBorder),
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(DietColors.SoftGreenBg),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(30.dp),
                        color = DietColors.PrimaryGreen,
                        strokeWidth = 3.dp
                    )
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "Генеруємо меню на тиждень",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Оптимізуємо раціон на 7 днів за вашими збереженими параметрами, бюджетом та КБЖВ. Зачекайте кілька секунд…",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

/** Відступ картки порожнього тижня від тижневої смуги і від опису до кнопки: однакові на всіх трьох екранах. */
private val EMPTY_WEEK_CARD_TOP = 24.dp
private val EMPTY_WEEK_BUTTON_GAP = 20.dp

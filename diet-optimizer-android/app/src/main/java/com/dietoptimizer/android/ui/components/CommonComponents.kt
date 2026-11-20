package com.dietoptimizer.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.MealType
import com.dietoptimizer.android.data.remote.PrepType
import com.dietoptimizer.android.ui.theme.DietColors
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val numberFormatSymbols = DecimalFormatSymbols(Locale.US).apply {
    groupingSeparator = ' '
    decimalSeparator = '.'
}
private val intGroupingFormat = DecimalFormat("#,###", numberFormatSymbols)
private val priceFormat = DecimalFormat("#,##0.##", numberFormatSymbols)

fun formatInt(value: Int): String = intGroupingFormat.format(value)
fun formatKcal(value: Double): String = intGroupingFormat.format(value.roundToInt())
fun formatGrams(value: Double): String = "${value.roundToInt()} г"
fun formatPrice(value: Double): String = "${priceFormat.format(value)} ₴"
fun formatDelta(value: Double, unit: String): String {
    val rounded = value.roundToInt()
    val sign = if (rounded > 0) "+" else ""
    return "$sign$rounded $unit"
}

fun formatPriceDelta(value: Double): String {
    val sign = if (value > 0.005) "+" else ""
    return "$sign${priceFormat.format(value)} ₴"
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

fun formatPlanDayDate(startDateIso: String?, dayOfWeek: Int): String {
    if (startDateIso.isNullOrBlank()) return "День $dayOfWeek"
    return try {
        val base = LocalDate.parse(startDateIso)
        val date = base.plusDays((dayOfWeek - 1).toLong())
        val formatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("uk", "UA"))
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
    loading: Boolean = false
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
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
        Text(text = text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
fun OutlinedDietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    borderColor: Color = DietColors.CardBorder,
    textColor: Color = DietColors.TextPrimary
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = DietColors.CardSurface,
            contentColor = textColor
        )
    ) {
        Text(text = text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
fun PrioritySliderItem(
    title: String,
    subtitle: String,
    value: Int,
    onValueChange: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp)
                Text(text = subtitle, style = MaterialTheme.typography.labelMedium, color = DietColors.TextSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(DietColors.CharcoalBadge)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$value / 5",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt().coerceIn(1, 5)) },
            valueRange = 1f..5f,
            steps = 3,
            colors = SliderDefaults.colors(
                thumbColor = DietColors.PrimaryGreen,
                activeTrackColor = DietColors.PrimaryGreen,
                inactiveTrackColor = DietColors.MacroTrack,
                activeTickColor = Color.White,
                inactiveTickColor = DietColors.CardBorder
            )
        )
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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DietColors.DarkForestTile)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text = label, color = DietColors.DarkForestMutedText, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text(text = value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
fun SoftPillBadge(
    text: String,
    bgColor: Color = DietColors.SoftGreenBg,
    borderColor: Color = DietColors.SoftGreenBorder,
    textColor: Color = DietColors.PrimaryGreen
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

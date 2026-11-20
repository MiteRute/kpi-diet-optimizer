package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.PrepType
import com.dietoptimizer.android.data.remote.ProductResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import com.dietoptimizer.android.ui.viewmodel.ProfileDraft
import kotlin.math.roundToInt

private val DIETARY_PREFERENCES = listOf(
    "Високобілкове",
    "Вегетаріанське",
    "Без лактози",
    "Без глютену",
    "Збалансоване"
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ProfileSetupScreen(
    uiState: DietUiState,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onUpdateDraft: ((ProfileDraft) -> ProfileDraft) -> Unit,
    onSubmitAndGenerate: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var showProductPicker by remember { mutableStateOf(false) }
    val draft = uiState.profileDraft

    Scaffold(
        containerColor = DietColors.AppBackground,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DietColors.AppBackground)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showBackButton || step == 2) {
                        IconButton(
                            onClick = {
                                if (step == 2) step = 1 else onBack()
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                tint = DietColors.TextPrimary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Крок $step з 2",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.PrimaryGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (step == 1) "Профіль харчування" else "Бюджет і приготування",
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                // 2-segment progress bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(DietColors.PrimaryGreen)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (step == 2) DietColors.PrimaryGreen else DietColors.CardBorder)
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                color = DietColors.CardSurface,
                border = BorderStroke(1.dp, DietColors.CardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step == 1) {
                        PrimaryGreenButton(
                            text = "Далі: бюджет і час",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { step = 2 }
                        )
                    } else {
                        OutlinedDietButton(
                            text = "Назад",
                            modifier = Modifier.weight(0.38f),
                            enabled = !uiState.isGeneratingPlan,
                            onClick = { step = 1 }
                        )
                        PrimaryGreenButton(
                            text = if (uiState.isGeneratingPlan) "Оптимізація..." else "Скласти меню",
                            loading = uiState.isGeneratingPlan,
                            modifier = Modifier.weight(0.62f),
                            onClick = onSubmitAndGenerate
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                StatusBannerCard(
                    title = "Перевірте параметри",
                    subtitle = uiState.errorMessage,
                    icon = Icons.Rounded.ErrorOutline,
                    backgroundColor = DietColors.ErrorBg,
                    borderColor = DietColors.ErrorBorder,
                    contentColor = DietColors.ErrorText
                )
            }

            if (step == 1) {
                Step1NutritionContent(
                    draft = draft,
                    products = uiState.products,
                    onUpdateDraft = onUpdateDraft,
                    onOpenProductPicker = { showProductPicker = true }
                )
            } else {
                Step2BudgetAndPrepContent(
                    draft = draft,
                    onUpdateDraft = onUpdateDraft
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showProductPicker) {
        ProductExclusionBottomSheet(
            products = uiState.products,
            excludedIds = draft.excludedProductIds,
            onToggleProduct = { productId ->
                onUpdateDraft { current ->
                    val updated = current.excludedProductIds.toMutableSet()
                    if (!updated.add(productId)) updated.remove(productId)
                    current.copy(excludedProductIds = updated)
                }
            },
            onDismiss = { showProductPicker = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step1NutritionContent(
    draft: ProfileDraft,
    products: List<ProductResponse>,
    onUpdateDraft: ((ProfileDraft) -> ProfileDraft) -> Unit,
    onOpenProductPicker: () -> Unit
) {
    // Calories Card
    DietCard {
        Text(
            text = "Денна норма калорій",
            style = MaterialTheme.typography.bodyMedium,
            color = DietColors.TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            CircularStepperButton(
                isIncrement = false,
                enabled = draft.targetCalories > 1000,
                onClick = { onUpdateDraft { it.copy(targetCalories = (it.targetCalories - 100).coerceAtLeast(1000)) } }
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${formatInt(draft.targetCalories)} ккал",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = DietColors.TextPrimary
                )
                Text(
                    text = "на день",
                    style = MaterialTheme.typography.labelMedium,
                    color = DietColors.TextSecondary
                )
            }
            CircularStepperButton(
                isIncrement = true,
                enabled = draft.targetCalories < 4500,
                onClick = { onUpdateDraft { it.copy(targetCalories = (it.targetCalories + 100).coerceAtMost(4500)) } }
            )
        }
    }

    // Macro Ranges Card (Protein green, Fat amber, Carbs blue)
    DietCard {
        Text(text = "Діапазони КБЖВ (г / день)", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(14.dp))

        MacroRangeControl(
            label = "Білки",
            minVal = draft.minProtein,
            maxVal = draft.maxProtein,
            valueRange = 30f..260f,
            color = DietColors.MacroProtein,
            onRangeChange = { minV, maxV ->
                onUpdateDraft { it.copy(minProtein = minV, maxProtein = maxV) }
            }
        )
        Spacer(Modifier.height(12.dp))
        MacroRangeControl(
            label = "Жири",
            minVal = draft.minFat,
            maxVal = draft.maxFat,
            valueRange = 20f..160f,
            color = DietColors.MacroFat,
            onRangeChange = { minV, maxV ->
                onUpdateDraft { it.copy(minFat = minV, maxFat = maxV) }
            }
        )
        Spacer(Modifier.height(12.dp))
        MacroRangeControl(
            label = "Вуглеводи",
            minVal = draft.minCarbs,
            maxVal = draft.maxCarbs,
            valueRange = 50f..450f,
            color = DietColors.MacroCarbs,
            onRangeChange = { minV, maxV ->
                onUpdateDraft { it.copy(minCarbs = minV, maxCarbs = maxV) }
            }
        )
    }

    // Dietary preferences chips
    DietCard {
        Text(text = "Вподобання в харчуванні", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DIETARY_PREFERENCES.forEach { pref ->
                val selected = draft.selectedPreferences.contains(pref)
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (selected) DietColors.SoftGreenBg else DietColors.CardSurface,
                    border = BorderStroke(1.dp, if (selected) DietColors.SoftGreenBorder else DietColors.CardBorder),
                    onClick = {
                        onUpdateDraft { current ->
                            val next = current.selectedPreferences.toMutableSet()
                            if (!next.add(pref)) next.remove(pref)
                            // Apply smart preset adjustments for High-Protein if selected
                            if (pref == "Високобілкове" && next.contains(pref)) {
                                current.copy(selectedPreferences = next, minProtein = 130, maxProtein = 190)
                            } else {
                                current.copy(selectedPreferences = next)
                            }
                        }
                    }
                ) {
                    Text(
                        text = pref,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        color = if (selected) DietColors.PrimaryGreen else DietColors.TextPrimary,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }

    // Excluded products («Не пропонувати»)
    DietCard {
        Text(text = "Не пропонувати (алергени та виключення)", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Жорстке обмеження: страви з цими продуктами не потраплять до плану",
            style = MaterialTheme.typography.labelMedium,
            color = DietColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))

        val productsById = products.associateBy { it.id }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            draft.excludedProductIds.forEach { productId ->
                val name = productsById[productId]?.name ?: "Продукт #$productId"
                Surface(
                    shape = RoundedCornerShape(50),
                    color = DietColors.ErrorBg,
                    border = BorderStroke(1.dp, DietColors.ErrorBorder),
                    onClick = {
                        onUpdateDraft { current ->
                            current.copy(excludedProductIds = current.excludedProductIds - productId)
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = name, color = DietColors.ErrorText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Видалити",
                            tint = DietColors.ErrorText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Dashed border «+ Додати продукт» button
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .drawBehind {
                        val stroke = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                        drawRoundRect(
                            color = DietColors.PrimaryGreen,
                            cornerRadius = CornerRadius(50.dp.toPx(), 50.dp.toPx()),
                            style = stroke
                        )
                    }
                    .clickable(onClick = onOpenProductPicker)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = DietColors.PrimaryGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Додати продукт",
                        color = DietColors.PrimaryGreen,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun MacroRangeControl(
    label: String,
    minVal: Int,
    maxVal: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    color: Color,
    onRangeChange: (Int, Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(color)
                )
                Spacer(Modifier.width(8.dp))
                Text(text = label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = DietColors.TextPrimary)
            }
            Text(
                text = "$minVal – $maxVal г",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = color
            )
        }
        RangeSlider(
            value = minVal.toFloat().coerceIn(valueRange)..maxVal.toFloat().coerceIn(valueRange),
            onValueChange = { range ->
                val newMin = (range.start / 5f).roundToInt() * 5
                val newMax = (range.endInclusive / 5f).roundToInt() * 5
                if (newMin <= newMax) {
                    onRangeChange(newMin, newMax)
                }
            },
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = color,
                activeTrackColor = color,
                inactiveTrackColor = DietColors.MacroTrack
            )
        )
    }
}

@Composable
private fun Step2BudgetAndPrepContent(
    draft: ProfileDraft,
    onUpdateDraft: ((ProfileDraft) -> ProfileDraft) -> Unit
) {
    var budgetText by remember(draft.maxWeeklyBudgetUah) { mutableStateOf(draft.maxWeeklyBudgetUah.toString()) }

    // Budget box
    DietCard {
        Text(text = "Максимальний бюджет", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = budgetText,
            onValueChange = { raw ->
                val digits = raw.filter { it.isDigit() }
                budgetText = digits
                val parsed = digits.toIntOrNull()
                if (parsed != null && parsed >= 1) {
                    onUpdateDraft { it.copy(maxWeeklyBudgetUah = parsed) }
                }
            },
            suffix = { Text("грн / тиждень", color = DietColors.TextSecondary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = DietColors.AppBackground,
                unfocusedContainerColor = DietColors.AppBackground,
                focusedBorderColor = DietColors.PrimaryGreen,
                unfocusedBorderColor = DietColors.CardBorder
            )
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1200, 1800, 2500, 3500).forEach { preset ->
                val selected = draft.maxWeeklyBudgetUah == preset
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (selected) DietColors.SoftGreenBg else DietColors.PillGray,
                    border = BorderStroke(1.dp, if (selected) DietColors.SoftGreenBorder else Color.Transparent),
                    onClick = {
                        budgetText = preset.toString()
                        onUpdateDraft { it.copy(maxWeeklyBudgetUah = preset) }
                    }
                ) {
                    Text(
                        text = "$preset ₴",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = if (selected) DietColors.PrimaryGreen else DietColors.TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }

    // 4 Priority Sliders (1-5)
    DietCard {
        Text(text = "Пріоритети оптимізації", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Вкажіть важливість кожного критерію від 1 до 5",
            style = MaterialTheme.typography.labelMedium,
            color = DietColors.TextSecondary
        )
        Spacer(Modifier.height(14.dp))

        PrioritySliderItem(
            title = "Вартість кошика",
            subtitle = "Економія бюджету та зменшення зайвих покупок",
            value = draft.priorityCost,
            onValueChange = { v -> onUpdateDraft { it.copy(priorityCost = v) } }
        )
        HorizontalDivider(color = DietColors.CardBorder, modifier = Modifier.padding(vertical = 8.dp))
        PrioritySliderItem(
            title = "Калорії та КБЖВ",
            subtitle = "Точність дотримання щоденних норм",
            value = draft.priorityMacros,
            onValueChange = { v -> onUpdateDraft { it.copy(priorityMacros = v) } }
        )
        HorizontalDivider(color = DietColors.CardBorder, modifier = Modifier.padding(vertical = 8.dp))
        PrioritySliderItem(
            title = "Час приготування",
            subtitle = "Пріоритет швидких страв у межах ліміту",
            value = draft.priorityTime,
            onValueChange = { v -> onUpdateDraft { it.copy(priorityTime = v) } }
        )
        HorizontalDivider(color = DietColors.CardBorder, modifier = Modifier.padding(vertical = 8.dp))
        PrioritySliderItem(
            title = "Різноманітність",
            subtitle = "Менше повторів однакових страв за тиждень",
            value = draft.priorityVariety,
            onValueChange = { v -> onUpdateDraft { it.copy(priorityVariety = v) } }
        )
    }

    // Allowed Prep Types
    DietCard {
        Text(text = "Дозволені типи приготування", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrepType.entries.forEach { prepType ->
                val checked = draft.allowedPrepTypes.contains(prepType)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (checked) DietColors.SoftGreenBg else DietColors.CardSurface,
                    border = BorderStroke(1.dp, if (checked) DietColors.PrimaryGreen else DietColors.CardBorder),
                    onClick = {
                        onUpdateDraft { current ->
                            val next = current.allowedPrepTypes.toMutableSet()
                            if (checked && next.size > 1) next.remove(prepType) else next.add(prepType)
                            current.copy(allowedPrepTypes = next)
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (checked) DietColors.PrimaryGreen else Color.Transparent)
                                .border(1.5.dp, if (checked) DietColors.PrimaryGreen else DietColors.CardBorder, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = prepType.ukLabel(),
                            fontWeight = FontWeight.Medium,
                            color = if (checked) DietColors.PrimaryGreen else DietColors.TextPrimary
                        )
                    }
                }
            }
        }
    }

    // Max cook time stepper
    DietCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Макс. час на страву", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Рекомендований ліміт готування",
                    style = MaterialTheme.typography.labelMedium,
                    color = DietColors.TextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularStepperButton(
                    isIncrement = false,
                    enabled = draft.maxCookTimeMin > 5,
                    onClick = { onUpdateDraft { it.copy(maxCookTimeMin = (it.maxCookTimeMin - 5).coerceAtLeast(5)) } }
                )
                Text(
                    text = "${draft.maxCookTimeMin} хв",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = DietColors.TextPrimary
                )
                CircularStepperButton(
                    isIncrement = true,
                    enabled = draft.maxCookTimeMin < 120,
                    onClick = { onUpdateDraft { it.copy(maxCookTimeMin = (it.maxCookTimeMin + 5).coerceAtMost(120)) } }
                )
            }
        }
    }

    // Meals per day segmented pill toggle (3 | 4 | 5)
    DietCard {
        Text(text = "Прийомів їжі на день", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DietColors.PillGray)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(3, 4, 5).forEach { count ->
                val selected = draft.mealsPerDay == count
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) DietColors.PrimaryGreen else Color.Transparent,
                    onClick = { onUpdateDraft { it.copy(mealsPerDay = count) } }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "$count прийоми",
                            color = if (selected) Color.White else DietColors.TextSecondary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductExclusionBottomSheet(
    products: List<ProductResponse>,
    excludedIds: Set<Long>,
    onToggleProduct: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(products, search) {
        if (search.isBlank()) products
        else products.filter { it.name.contains(search.trim(), ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DietColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(text = "Оберіть продукти для виключення", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Пошук продукту...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filtered, key = { it.id }) { product ->
                    val excluded = excludedIds.contains(product.id)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = if (excluded) DietColors.ErrorBg else DietColors.AppBackground,
                        border = BorderStroke(1.dp, if (excluded) DietColors.ErrorBorder else DietColors.CardBorder),
                        onClick = { onToggleProduct(product.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = product.name,
                                color = if (excluded) DietColors.ErrorText else DietColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (excluded) "Виключено" else "Додати",
                                color = if (excluded) DietColors.ErrorText else DietColors.PrimaryGreen,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryGreenButton(
                text = "Готово",
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss
            )
        }
    }
}

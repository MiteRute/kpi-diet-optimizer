package com.dietoptimizer.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dietoptimizer.android.data.local.CalculatorPrefs
import com.dietoptimizer.android.data.local.CalculatorPrefsData
import com.dietoptimizer.android.data.remote.PrepType
import com.dietoptimizer.android.data.remote.ProductResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState
import com.dietoptimizer.android.ui.viewmodel.ProfileDraft
import kotlin.math.max
import kotlin.math.roundToInt

private val DIETARY_PREFERENCES = listOf(
    "Високобілкове",
    "Вегетаріанське",
    "Без лактози",
    "Без глютену",
    "Збалансоване"
)

private data class AllergenGroup(val tag: String, val label: String)

private val ALLERGEN_GROUPS = listOf(
    AllergenGroup("EGGS", "Яйця"),
    AllergenGroup("DAIRY", "Молочні"),
    AllergenGroup("MEAT", "М'ясо та птиця"),
    AllergenGroup("FISH", "Риба"),
    AllergenGroup("NUTS", "Горіхи"),
    AllergenGroup("GLUTEN", "Глютен")
)

private const val ALL_PRODUCTS_EXCLUDED_ERROR =
    "Не можна виключити всі продукти: залиште хоча б частину для формування раціону"

private enum class CalcGender(val label: String) {
    MALE("Чоловік"),
    FEMALE("Жінка")
}

private enum class CalcActivity(val label: String, val multiplier: Double, val hint: String) {
    SEDENTARY("Мінімальна", 1.2, "Офісна робота, без регулярних тренувань"),
    LIGHT("Легка", 1.375, "1-2 легких тренування або активна ходьба"),
    MODERATE("Помірна", 1.55, "3-4 тренування на тиждень"),
    HIGH("Висока", 1.725, "5-6 інтенсивних тренувань або фізична праця")
}

private enum class CalcGoal(
    val label: String,
    val calFactor: Double,
    val minProtPerKg: Double,
    val maxProtPerKg: Double,
    val proteinCalShare: Double
) {
    LOSE("Схуднути", 0.85, 1.6, 2.0, 0.28),
    MAINTAIN("Утримати вагу", 1.0, 1.3, 1.6, 0.21),
    GAIN("Набрати вагу", 1.12, 1.4, 1.8, 0.22),
    MUSCLE("Набрати м'язи", 1.10, 1.7, 2.1, 0.26)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSetupScreen(
    uiState: DietUiState,
    snackbarHostState: SnackbarHostState,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onUpdateDraft: ((ProfileDraft) -> ProfileDraft) -> Unit,
    onSubmitAndGenerate: () -> Unit,
    /** «Лише зберегти»: зберегти профіль без перегенерації меню. */
    onSaveOnly: () -> Unit = {},
    /** Тиждень, для якого складається меню, куплено: доступна лише «Лише зберегти». */
    generationLocked: Boolean = false
) {
    var step by remember { mutableIntStateOf(1) }
    var showProductPicker by remember { mutableStateOf(false) }
    val step1ScrollState = rememberScrollState()
    val step2ScrollState = rememberScrollState()
    val draft = uiState.profileDraft
    val allProductsExcluded = uiState.products.isNotEmpty() &&
        uiState.products.all { draft.excludedProductIds.contains(it.id) }
    val isBudgetValid = draft.maxWeeklyBudgetUah in 100..50_000

    LaunchedEffect(step) {
        if (step == 2) {
            step2ScrollState.scrollTo(0)
        }
    }

    BackHandler(enabled = uiState.isGeneratingPlan) {}
    BackHandler(enabled = step == 2 && !uiState.isGeneratingPlan) {
        step = 1
    }

    Scaffold(
        containerColor = DietColors.AppBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            DietSnackbarHost(hostState = snackbarHostState)
        },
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
                            enabled = !uiState.isGeneratingPlan,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                tint = if (uiState.isGeneratingPlan) {
                                    DietColors.TextSecondary.copy(alpha = 0.4f)
                                } else {
                                    DietColors.TextPrimary
                                }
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                val busy = uiState.isGeneratingPlan || uiState.isSavingProfile
                if (step == 2 && generationLocked) {
                    Text(
                        text = "Меню цього тижня не зміниться",
                        style = MaterialTheme.typography.bodySmall,
                        color = DietColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step == 1) {
                        PrimaryGreenButton(
                            text = "Далі: бюджет і час",
                            enabled = !allProductsExcluded,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { step = 2 }
                        )
                    } else {
                        OutlinedDietButton(
                            text = "Назад",
                            modifier = Modifier.weight(0.38f),
                            enabled = !busy,
                            onClick = { step = 1 }
                        )
                        if (generationLocked) {
                            // Тиждень куплено: перескласти меню не можна, профіль зберегти можна
                            PrimaryGreenButton(
                                text = "Лише зберегти",
                                enabled = isBudgetValid && !allProductsExcluded && !busy,
                                loading = uiState.isSavingProfile,
                                modifier = Modifier.weight(0.62f),
                                onClick = onSaveOnly
                            )
                        } else {
                            PrimaryGreenButton(
                                text = if (uiState.isGeneratingPlan) "Оптимізація..." else "Скласти меню",
                                enabled = isBudgetValid && !allProductsExcluded && !busy,
                                loading = uiState.isGeneratingPlan,
                                modifier = Modifier.weight(0.62f),
                                onClick = onSubmitAndGenerate
                            )
                        }
                    }
                }
                if (step == 2 && !generationLocked) {
                    TextButton(
                        onClick = onSaveOnly,
                        enabled = isBudgetValid && !allProductsExcluded && !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Text(
                            text = if (uiState.isSavingProfile) "Зберігаємо..." else "Лише зберегти",
                            color = DietColors.PrimaryGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(
                        state = if (step == 1) step1ScrollState else step2ScrollState,
                        enabled = !uiState.isGeneratingPlan
                    )
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (step == 1) {
                    Step1NutritionContent(
                        draft = draft,
                        products = uiState.products,
                        allProductsExcluded = allProductsExcluded,
                        onUpdateDraft = onUpdateDraft,
                        onOpenProductPicker = { showProductPicker = true }
                    )
                } else {
                    Step2BudgetAndPrepContent(
                        draft = draft,
                        enabled = !uiState.isGeneratingPlan,
                        onUpdateDraft = onUpdateDraft
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showProductPicker) {
        ProductExclusionDialog(
            products = uiState.products,
            excludedIds = draft.excludedProductIds,
            onSaveExcludedIds = { updatedIds ->
                onUpdateDraft { current -> current.copy(excludedProductIds = updatedIds) }
                showProductPicker = false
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
    allProductsExcluded: Boolean,
    onUpdateDraft: ((ProfileDraft) -> ProfileDraft) -> Unit,
    onOpenProductPicker: () -> Unit
) {
    var showCalculator by remember { mutableStateOf(false) }
    var showManualMacros by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val calcPrefs = remember(context) { CalculatorPrefs(context) }
    val savedCalc = remember { calcPrefs.load() }

    // Mifflin-St Jeor Calculator state (persisted in SharedPreferences)
    var gender by remember {
        mutableStateOf(CalcGender.entries.find { it.name == savedCalc.genderName } ?: CalcGender.MALE)
    }
    var ageText by remember { mutableStateOf(savedCalc.ageText) }
    var heightText by remember { mutableStateOf(savedCalc.heightText) }
    var weightText by remember { mutableStateOf(savedCalc.weightText) }
    var activity by remember {
        mutableStateOf(CalcActivity.entries.find { it.name == savedCalc.activityName } ?: CalcActivity.MODERATE)
    }
    var goal by remember {
        mutableStateOf(CalcGoal.entries.find { it.name == savedCalc.goalName } ?: CalcGoal.MAINTAIN)
    }
    var calcAppliedHint by remember { mutableStateOf(false) }

    LaunchedEffect(gender, ageText, heightText, weightText, activity, goal) {
        calcPrefs.save(
            CalculatorPrefsData(
                genderName = gender.name,
                ageText = ageText,
                heightText = heightText,
                weightText = weightText,
                activityName = activity.name,
                goalName = goal.name
            )
        )
    }

    // BMR / TDEE Calculator Card
    DietCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = if (showCalculator) DietColors.CardSurface else DietColors.SoftGreenBg,
        borderColor = DietColors.SoftGreenBorder
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showCalculator = !showCalculator },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Calculate,
                    contentDescription = null,
                    tint = DietColors.PrimaryGreen,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Розрахувати КБЖВ за параметрами",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = DietColors.PrimaryGreen
                    )
                    Text(
                        text = if (calcAppliedHint) "Норму розраховано за Міффліном-Сан Жеором"
                        else "Автоматичний підбір за віком, зростом, вагою та ціллю",
                        style = MaterialTheme.typography.labelMedium,
                        color = DietColors.TextSecondary
                    )
                }
            }
            Icon(
                imageVector = if (showCalculator) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = DietColors.PrimaryGreen
            )
        }

        AnimatedVisibility(visible = showCalculator) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Gender toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DietColors.PillGray)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CalcGender.entries.forEach { g ->
                        val selected = gender == g
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) DietColors.PrimaryGreen else Color.Transparent,
                            onClick = { gender = g }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = g.label,
                                    color = if (selected) Color.White else DietColors.TextSecondary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                val parsedAge = ageText.toIntOrNull()
                val parsedHeight = heightText.toIntOrNull()
                val parsedWeight = weightText.toIntOrNull()
                val ageValid = parsedAge != null && parsedAge in 14..100
                val heightValid = parsedHeight != null && parsedHeight in 120..230
                val weightValid = parsedWeight != null && parsedWeight in 35..250
                val isCalcValid = ageValid && heightValid && weightValid

                val validationError = when {
                    !ageValid -> "Введіть коректний вік (від 14 до 100 років)"
                    !heightValid -> "Введіть коректний зріст (від 120 до 230 см)"
                    !weightValid -> "Введіть коректну вагу (від 35 до 250 кг)"
                    else -> null
                }

                // Age / Height / Weight inputs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CalcNumberField(
                        label = "Вік",
                        value = ageText,
                        onValueChange = { ageText = it },
                        isError = !ageValid,
                        modifier = Modifier.weight(1f)
                    )
                    CalcNumberField(
                        label = "Зріст, см",
                        value = heightText,
                        onValueChange = { heightText = it },
                        isError = !heightValid,
                        modifier = Modifier.weight(1f)
                    )
                    CalcNumberField(
                        label = "Вага, кг",
                        value = weightText,
                        onValueChange = { weightText = it },
                        isError = !weightValid,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (validationError != null) {
                    Text(
                        text = validationError,
                        color = DietColors.ErrorText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Activity chips
                Column {
                    Text(text = "Активність", style = MaterialTheme.typography.labelLarge, color = DietColors.TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CalcActivity.entries.forEach { act ->
                            SelectableDietChip(
                                text = act.label,
                                selected = activity == act,
                                onClick = { activity = act }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = activity.hint,
                        style = MaterialTheme.typography.labelMedium,
                        color = DietColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Goal chips
                Column {
                    Text(text = "Ціль", style = MaterialTheme.typography.labelLarge, color = DietColors.TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CalcGoal.entries.forEach { g ->
                            SelectableDietChip(
                                text = g.label,
                                selected = goal == g,
                                onClick = { goal = g }
                            )
                        }
                    }
                }

                PrimaryGreenButton(
                    text = "Застосувати розрахунок",
                    enabled = isCalcValid,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val age = parsedAge ?: return@PrimaryGreenButton
                        val height = parsedHeight ?: return@PrimaryGreenButton
                        val weight = parsedWeight ?: return@PrimaryGreenButton

                        // Mifflin-St Jeor Equation
                        val genderOffset = if (gender == CalcGender.MALE) 5.0 else -161.0
                        val bmr = 10.0 * weight + 6.25 * height - 5.0 * age + genderOffset
                        val rawCalories = bmr * activity.multiplier * goal.calFactor
                        val targetCal = (((rawCalories / 50.0).roundToInt()) * 50).coerceIn(1200, 4500)

                        fun round5(v: Double) = ((v / 5.0).roundToInt() * 5)

                        // Protein: weight-based corridor by goal, responsive to targetCalories (gender/age/activity)
                        val protByWeightMid = weight * ((goal.minProtPerKg + goal.maxProtPerKg) / 2.0)
                        val protByCal = (targetCal * goal.proteinCalShare) / 4.0
                        val protMid = (protByWeightMid * 0.70 + protByCal * 0.30)
                            .coerceIn(weight * goal.minProtPerKg, weight * goal.maxProtPerKg)
                            .coerceIn(50.0, 235.0)
                        val minP = round5(protMid * 0.85).coerceIn(30, 230)
                        val maxP = round5(protMid * 1.15).coerceIn(minP + 20, 260)

                        // Fat: 25-30% of targetCalories (/ 9), floor >= 0.7 g/kg
                        val fatFloorG = weight * 0.7
                        val fatLow = max(fatFloorG, (targetCal * 0.25) / 9.0)
                        val fatHigh = max(fatLow + 15.0, (targetCal * 0.30) / 9.0)
                        val fatMid = (fatLow + fatHigh) / 2.0
                        val minF = round5(fatLow).coerceIn(25, 145)
                        val maxF = round5(fatHigh).coerceIn(minF + 15, 170)

                        // Carbs: strictly from remaining calories so [min..max] always encloses targetCalories
                        val remainingKcal = (targetCal - protMid * 4.0 - fatMid * 9.0).coerceAtLeast(320.0)
                        val carbsMid = remainingKcal / 4.0
                        val minC = round5(carbsMid * 0.85).coerceIn(50, 440)
                        val maxC = round5(carbsMid * 1.15).coerceIn(minC + 30, 500)

                        onUpdateDraft {
                            it.copy(
                                targetCalories = targetCal,
                                minProtein = minP,
                                maxProtein = maxP,
                                minFat = minF,
                                maxFat = maxF,
                                minCarbs = minC,
                                maxCarbs = maxC
                            )
                        }
                        calcAppliedHint = true
                        showCalculator = false
                    }
                )
            }
        }
    }

    // Calories Card
    DietCard(modifier = Modifier.fillMaxWidth()) {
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

    // Compact K/P/F/C Summary + Collapsible Manual Sliders (collapsed by default)
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Діапазони КБЖВ (г / день)", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MacroSummaryChip(
                label = "Білки",
                range = "${draft.minProtein}-${draft.maxProtein} г",
                color = DietColors.MacroProtein,
                modifier = Modifier.weight(1f)
            )
            MacroSummaryChip(
                label = "Жири",
                range = "${draft.minFat}-${draft.maxFat} г",
                color = DietColors.MacroFat,
                modifier = Modifier.weight(1f)
            )
            MacroSummaryChip(
                label = "Вуглеводи",
                range = "${draft.minCarbs}-${draft.maxCarbs} г",
                color = DietColors.MacroCarbs,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = DietColors.CardBorder)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showManualMacros = !showManualMacros }
                .padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Налаштувати КБЖВ вручну",
                color = DietColors.PrimaryGreen,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Icon(
                imageVector = if (showManualMacros) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = DietColors.PrimaryGreen
            )
        }

        AnimatedVisibility(visible = showManualMacros) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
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
                Spacer(Modifier.height(10.dp))
                MacroRangeControl(
                    label = "Жири",
                    minVal = draft.minFat,
                    maxVal = draft.maxFat,
                    valueRange = 20f..170f,
                    color = DietColors.MacroFat,
                    onRangeChange = { minV, maxV ->
                        onUpdateDraft { it.copy(minFat = minV, maxFat = maxV) }
                    }
                )
                Spacer(Modifier.height(10.dp))
                MacroRangeControl(
                    label = "Вуглеводи",
                    minVal = draft.minCarbs,
                    maxVal = draft.maxCarbs,
                    valueRange = 50f..500f,
                    color = DietColors.MacroCarbs,
                    onRangeChange = { minV, maxV ->
                        onUpdateDraft { it.copy(minCarbs = minV, maxCarbs = maxV) }
                    }
                )
            }
        }
    }

    // Dietary preferences chips (explicit fillMaxWidth)
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Вподобання в харчуванні", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DIETARY_PREFERENCES.forEach { pref ->
                val selected = draft.selectedPreferences.contains(pref)
                SelectableDietChip(
                    text = pref,
                    selected = selected,
                    unselectedBgColor = DietColors.CardSurface,
                    selectedBorderColor = DietColors.SoftGreenBorder,
                    horizontalPadding = 14.dp,
                    verticalPadding = 8.dp,
                    onClick = {
                        onUpdateDraft { current ->
                            val next = current.selectedPreferences.toMutableSet()
                            if (!next.add(pref)) next.remove(pref)
                            if (pref == "Високобілкове" && next.contains(pref)) {
                                current.copy(selectedPreferences = next, minProtein = 130, maxProtein = 190)
                            } else {
                                current.copy(selectedPreferences = next)
                            }
                        }
                    }
                )
            }
        }
    }

    // Excluded products («Не пропонувати») — «+ Додати продукт» button ON TOP, excluded chips BELOW
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Не пропонувати (алергени та виключення)", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Жорстке обмеження: страви з цими продуктами не потраплять до плану",
            style = MaterialTheme.typography.labelMedium,
            color = DietColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))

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
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                )
            }
        }

        if (draft.excludedProductIds.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val productsById = products.associateBy { it.id }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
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
            }
        }
        if (allProductsExcluded) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = ALL_PRODUCTS_EXCLUDED_ERROR,
                color = DietColors.ErrorText,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun CalcNumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isError) DietColors.ErrorText else DietColors.TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it.filter { ch -> ch.isDigit() }.take(3)) },
            singleLine = true,
            isError = isError,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = DietColors.AppBackground,
                unfocusedContainerColor = DietColors.AppBackground,
                focusedBorderColor = DietColors.PrimaryGreen,
                unfocusedBorderColor = DietColors.CardBorder,
                errorBorderColor = DietColors.ErrorText,
                errorContainerColor = DietColors.ErrorBg.copy(alpha = 0.4f)
            )
        )
    }
}

@Composable
private fun MacroSummaryChip(
    label: String,
    range: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DietColors.AppBackground)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(text = label, fontSize = 11.sp, color = DietColors.TextSecondary)
        Spacer(Modifier.height(3.dp))
        Text(text = range, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = color)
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
                text = "$minVal - $maxVal г",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step2BudgetAndPrepContent(
    draft: ProfileDraft,
    enabled: Boolean,
    onUpdateDraft: ((ProfileDraft) -> ProfileDraft) -> Unit
) {
    var budgetText by remember { mutableStateOf(if (draft.maxWeeklyBudgetUah > 0) draft.maxWeeklyBudgetUah.toString() else "") }

    LaunchedEffect(draft.maxWeeklyBudgetUah) {
        val currentParsed = budgetText.toIntOrNull() ?: 0
        if (currentParsed != draft.maxWeeklyBudgetUah) {
            budgetText = if (draft.maxWeeklyBudgetUah > 0) draft.maxWeeklyBudgetUah.toString() else ""
        }
    }

    val budgetError = when {
        budgetText.isBlank() || draft.maxWeeklyBudgetUah < 100 -> "Мінімальний тижневий бюджет: 100 ₴"
        draft.maxWeeklyBudgetUah > 50_000 -> "Максимальний тижневий бюджет: 50 000 ₴"
        else -> null
    }

    // 1. Weekly budget (₴)
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Тижневий бюджет (₴)", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = budgetText,
            onValueChange = { raw ->
                val digits = raw.filter { it.isDigit() }.take(6)
                budgetText = digits
                onUpdateDraft { it.copy(maxWeeklyBudgetUah = digits.toIntOrNull() ?: 0) }
            },
            enabled = enabled,
            isError = budgetError != null,
            suffix = { Text("грн / тиждень", color = DietColors.TextSecondary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = DietColors.AppBackground,
                unfocusedContainerColor = DietColors.AppBackground,
                focusedBorderColor = DietColors.PrimaryGreen,
                unfocusedBorderColor = DietColors.CardBorder,
                errorBorderColor = DietColors.ErrorText,
                errorContainerColor = DietColors.ErrorBg.copy(alpha = 0.4f)
            )
        )
        if (budgetError != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = budgetError,
                color = DietColors.ErrorText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Замір профілю користувача при 2000 ₴ (experiments/budget_2000_user1.md): 10/10 планів, але щоразу з
            // послабленим лімітом повторів і за 23-28 с, тож найменша мітка 2500 ₴
            BUDGET_PRESETS_UAH.forEach { preset ->
                SelectableDietChip(
                    text = "$preset ₴",
                    selected = draft.maxWeeklyBudgetUah == preset,
                    enabled = enabled,
                    unselectedBgColor = DietColors.PillGray,
                    selectedBorderColor = DietColors.SoftGreenBorder,
                    unselectedBorderColor = Color.Transparent,
                    unselectedTextColor = DietColors.TextSecondary,
                    fontSize = 12.sp,
                    horizontalPadding = 12.dp,
                    verticalPadding = 6.dp,
                    onClick = {
                        budgetText = preset.toString()
                        onUpdateDraft { it.copy(maxWeeklyBudgetUah = preset) }
                    }
                )
            }
        }
    }

    // 2. Optimization priorities (1..5): scale the solver's objective weights on the backend
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Пріоритети оптимізації", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "Чим вище значення, тим важливіший критерій під час складання меню",
            style = MaterialTheme.typography.labelMedium,
            color = DietColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrioritySliderItem(
                title = "Вартість",
                value = draft.priorityCost,
                enabled = enabled,
                onValueChange = { v -> onUpdateDraft { it.copy(priorityCost = v) } }
            )
            PrioritySliderItem(
                title = "Калорії та КБЖВ",
                value = draft.priorityMacros,
                enabled = enabled,
                onValueChange = { v -> onUpdateDraft { it.copy(priorityMacros = v) } }
            )
            PrioritySliderItem(
                title = "Час приготування",
                value = draft.priorityTime,
                enabled = enabled,
                onValueChange = { v -> onUpdateDraft { it.copy(priorityTime = v) } }
            )
            PrioritySliderItem(
                title = "Різноманітність",
                value = draft.priorityVariety,
                enabled = enabled,
                onValueChange = { v -> onUpdateDraft { it.copy(priorityVariety = v) } }
            )
        }
    }

    // 3. Meals per day segmented pill toggle (3 | 4 | 5)
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Кількість прийомів їжі на день", style = MaterialTheme.typography.titleMedium)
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
                val label = if (count == 5) "$count прийомів" else "$count прийоми"
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) DietColors.PrimaryGreen else Color.Transparent,
                    enabled = enabled,
                    onClick = { onUpdateDraft { it.copy(mealsPerDay = count) } }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else DietColors.TextSecondary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }

    // 4. Daily cook time limit
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Час готування",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Ліміт на весь день",
                    style = MaterialTheme.typography.labelMedium,
                    color = DietColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularStepperButton(
                    isIncrement = false,
                    enabled = enabled && draft.maxCookTimeMin > 15,
                    onClick = { onUpdateDraft { it.copy(maxCookTimeMin = (it.maxCookTimeMin - 5).coerceAtLeast(15)) } }
                )
                Text(
                    text = "${draft.maxCookTimeMin} хв",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = DietColors.TextPrimary
                )
                CircularStepperButton(
                    isIncrement = true,
                    enabled = enabled && draft.maxCookTimeMin < 180,
                    onClick = { onUpdateDraft { it.copy(maxCookTimeMin = (it.maxCookTimeMin + 5).coerceAtMost(180)) } }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(30, 45, 60, 90).forEach { presetMin ->
                SelectableDietChip(
                    text = "$presetMin хв",
                    selected = draft.maxCookTimeMin == presetMin,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    unselectedBgColor = DietColors.PillGray,
                    selectedBorderColor = DietColors.SoftGreenBorder,
                    unselectedBorderColor = Color.Transparent,
                    unselectedTextColor = DietColors.TextSecondary,
                    fontSize = 12.sp,
                    horizontalPadding = 8.dp,
                    verticalPadding = 7.dp,
                    onClick = { onUpdateDraft { it.copy(maxCookTimeMin = presetMin) } }
                )
            }
        }
    }

    // 5. Allowed Prep Types
    DietCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Дозволені способи приготування", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PrepType.entries.forEach { prepType ->
                val checked = draft.allowedPrepTypes.contains(prepType)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = if (checked) DietColors.SoftGreenBg else DietColors.CardSurface,
                    border = BorderStroke(1.dp, if (checked) DietColors.PrimaryGreen else DietColors.CardBorder),
                    enabled = enabled,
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
}

/**
 * Full-height rounded modal dialog (no accidental swipe-to-dismiss while scrolling LazyColumn).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductExclusionDialog(
    products: List<ProductResponse>,
    excludedIds: Set<Long>,
    onSaveExcludedIds: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var pendingExcluded by remember(excludedIds) { mutableStateOf(excludedIds) }

    val filtered = remember(products, search) {
        if (search.isBlank()) products
        else products.filter { it.name.contains(search.trim(), ignoreCase = true) }
    }
    val allProductsExcluded = products.isNotEmpty() && products.all { pendingExcluded.contains(it.id) }
    val allFilteredExcluded = filtered.isNotEmpty() && filtered.all { pendingExcluded.contains(it.id) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .fillMaxHeight(0.84f),
                shape = RoundedCornerShape(24.dp),
                color = DietColors.CardSurface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Оберіть продукти для виключення",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (pendingExcluded.isNotEmpty()) {
                            TextButton(
                                onClick = { pendingExcluded = emptySet() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Скинути все",
                                    color = DietColors.ErrorText,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрити", tint = DietColors.TextSecondary)
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Allergen group quick chips
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ALLERGEN_GROUPS.forEach { group ->
                            val groupIds = remember(products, group.tag) {
                                products.filter { it.allergenTags.contains(group.tag) }.map { it.id }.toSet()
                            }
                            val allInGroupExcluded = groupIds.isNotEmpty() && groupIds.all { pendingExcluded.contains(it) }
                            val someInGroupExcluded = groupIds.isNotEmpty() && !allInGroupExcluded &&
                                groupIds.any { pendingExcluded.contains(it) }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = when {
                                    allInGroupExcluded -> DietColors.ErrorBg
                                    someInGroupExcluded -> DietColors.WarningBg
                                    else -> DietColors.AppBackground
                                },
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        allInGroupExcluded -> DietColors.ErrorBorder
                                        someInGroupExcluded -> DietColors.WarningBorder
                                        else -> DietColors.CardBorder
                                    }
                                ),
                                enabled = groupIds.isNotEmpty(),
                                onClick = {
                                    pendingExcluded = if (allInGroupExcluded) {
                                        pendingExcluded - groupIds
                                    } else {
                                        pendingExcluded + groupIds
                                    }
                                }
                            ) {
                                Text(
                                    text = group.label,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    color = when {
                                        allInGroupExcluded -> DietColors.ErrorText
                                        someInGroupExcluded -> DietColors.WarningText
                                        else -> DietColors.TextPrimary
                                    },
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Пошук продукту...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = DietColors.AppBackground,
                            unfocusedContainerColor = DietColors.AppBackground,
                            focusedBorderColor = DietColors.PrimaryGreen,
                            unfocusedBorderColor = DietColors.CardBorder
                        )
                    )

                    // Bulk select button STRICTLY when search is non-empty and matches exist
                    if (search.isNotBlank() && filtered.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val filteredIds = filtered.map { it.id }.toSet()
                                    pendingExcluded = if (allFilteredExcluded) {
                                        pendingExcluded - filteredIds
                                    } else {
                                        pendingExcluded + filteredIds
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (allFilteredExcluded) DietColors.CardBorder else DietColors.PrimaryGreen
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(
                                    text = if (allFilteredExcluded) {
                                        "Зняти вибір (${filtered.size})"
                                    } else {
                                        "Вибрати все знайдене (${filtered.size})"
                                    },
                                    color = if (allFilteredExcluded) DietColors.TextSecondary else DietColors.PrimaryGreen,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { product ->
                            val excluded = pendingExcluded.contains(product.id)
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = if (excluded) DietColors.ErrorBg else DietColors.AppBackground,
                                border = BorderStroke(1.dp, if (excluded) DietColors.ErrorBorder else DietColors.CardBorder),
                                onClick = {
                                    pendingExcluded = if (excluded) {
                                        pendingExcluded - product.id
                                    } else {
                                        pendingExcluded + product.id
                                    }
                                }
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

                    if (allProductsExcluded) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = DietColors.ErrorBg,
                            border = BorderStroke(1.dp, DietColors.ErrorBorder)
                        ) {
                            Text(
                                text = ALL_PRODUCTS_EXCLUDED_ERROR,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                color = DietColors.ErrorText,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 17.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    PrimaryGreenButton(
                        text = "Готово",
                        enabled = !allProductsExcluded,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSaveExcludedIds(pendingExcluded) }
                    )
                }
            }
        }
    }
}

/** Мітки тижневого бюджету в редакторі профілю. */
internal val BUDGET_PRESETS_UAH = listOf(2500, 3000, 3500, 4000)

package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.CartOfferLineResponse
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.data.remote.weekTotalUah
import com.dietoptimizer.android.data.remote.ShelfLifeCategory
import com.dietoptimizer.android.data.remote.ShoppingCartItemResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@Composable
fun CartScreen(
    uiState: DietUiState,
    /** Вибраний тиждень минув: лише перегляд («Оновити ціни» і «Я купив(ла)» недоступні). */
    isPastWeek: Boolean = false,
    /** План куплено, а наступний тиждень ще без плану: банер «Скласти меню на наступний тиждень». */
    canPlanNextWeek: Boolean = false,
    onGenerateWeekPlan: () -> Unit = {},
    onGoToCurrentWeek: () -> Unit = {},
    onPlanNextWeek: () -> Unit = {},
    onRefreshPrices: (Long) -> Unit,
    onGoToProfileSetup: () -> Unit,
    onEditGenerationParams: () -> Unit,
    onGoToSummary: () -> Unit,
    onAcceptReplan: () -> Unit = {},
    onDeclineReplan: () -> Unit = {},
    onReopenReplan: () -> Unit = {},
    /** Червоний банер «Запаси змінилися» → «Перерахувати»: діалог «Перерахувати меню?». */
    onReplanAfterPantryChange: (String) -> Unit = {},
    /** План понад бюджет за вибором: «Збільшити бюджет до N ₴ і скласти» після «Оновити ціни». */
    onRaiseBudget: (Double) -> Unit = {},
    onSetPurchased: (Long, Boolean) -> Unit = { _, _ -> }
) {
    val plan = uiState.activePlan
    val profile = uiState.profile

    if (plan?.status == PlanStatus.INFEASIBLE) {
        InfeasiblePlanStateCard(
            screenTitle = "Кошик покупок",
            title = "Кошик не сформовано",
            subtitle = "Останній розрахунок не зміг задовольнити всі обмеження одночасно. Перегляньте діагностику або оновіть параметри профілю.",
            onViewDiagnostics = onGoToSummary,
            onSetupClick = onGoToProfileSetup
        )
        return
    }

    if (plan == null && profile != null && uiState.isSwitchingPlan) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = DietColors.PrimaryGreen)
        }
        return
    }

    if (plan == null && profile != null) {
        EmptyWeekStateCard(
            screenTitle = "Кошик покупок",
            icon = Icons.Rounded.ShoppingCart,
            title = "Кошик порожній",
            subtitle = if (isPastWeek) {
                "На цей минулий тиждень плану немає."
            } else {
                "На цей тиждень меню ще немає. Складіть його, щоб отримати список покупок з урахуванням упаковок і запасів."
            },
            buttonText = when {
                isPastWeek -> "До поточного тижня"
                uiState.isGeneratingPlan -> "Генерація плану..."
                else -> "Скласти меню на цей тиждень"
            },
            onButtonClick = {
                when {
                    isPastWeek -> onGoToCurrentWeek()
                    !uiState.isGeneratingPlan -> onGenerateWeekPlan()
                }
            },
            paramsText = if (isPastWeek) null else generationParamsLine(profile),
            onEditParams = onEditGenerationParams
        )
        return
    }

    if (plan == null || plan.status != PlanStatus.FEASIBLE || plan.id == null) {
        EmptyWeekStateCard(
            screenTitle = "Кошик покупок",
            icon = Icons.Rounded.ShoppingCart,
            title = "Кошик порожній",
            subtitle = "Складіть план на 7 днів, щоб отримати список покупок з урахуванням упаковок і запасів.",
            buttonText = "Налаштувати профіль",
            onButtonClick = onGoToProfileSetup
        )
        return
    }

    val cartItems = plan.shoppingCart
    val staleCount = cartItems.count { it.isPriceStale }
    val budgetLimit = plan.budgetLimitUah ?: profile?.maxWeeklyBudgetUah ?: uiState.profileDraft.maxWeeklyBudgetUah.toDouble()
    val lastRefresh = uiState.lastRefreshPricesResponse?.takeIf { it.planId == plan.id }
    val refreshWarning = lastRefresh?.warning
    val isPurchased = plan.purchasedAt != null
    // Упаковки рахуємо по куплених пропозиціях: вагова пропозиція, одна позиція
    val totalPackages = cartItems.sumOf { item ->
        when {
            item.packagesToBuy <= 0 -> 0
            item.offers.isNotEmpty() -> item.offers.sumOf { o ->
                if (o.isWeighted || item.isWeighted) (if (o.packagesToBuy > 0) 1 else 0) else o.packagesToBuy
            }
            item.isWeighted -> 1
            else -> item.packagesToBuy
        }
    }
    // Залишки менше 20 г (20 мл) не показуються і рахуються як з'їдене
    val perishableItems = cartItems.filter { it.visibleLeftoverG() > 0 && it.effectiveShelfLife() == ShelfLifeCategory.SHORT }
    val perishableLeftover = perishableItems.sumOf { it.visibleLeftoverG() }
    val carryOverItems = cartItems.filter {
        it.visibleLeftoverG() > 0 && it.effectiveShelfLife() != ShelfLifeCategory.SHORT
    }
    val homeLeftover = carryOverItems.sumOf { it.visibleLeftoverG() }
    val overBudget = plan.weekTotalUah() > budgetLimit
    // Разом до сплати = «Спожите» + «Запас на потім» (MEDIUM/LONG) + «Може зіпсуватися» (SHORT):
    // кожна позиція ділиться за середньою ціною грама купленого на з'їдене за меню і залишок
    val costSplit = CartCostSplit.forCart(plan.weekTotalUah(), cartItems)
    var costDetailsExpanded by rememberSaveable(plan.id) { mutableStateOf(false) }
    val pantryByProductId = uiState.pantry.associate { it.productId to it.quantityG }

    uiState.pendingReplanProposal?.takeIf { it.planId == plan.id }?.let { proposal ->
        AlertDialog(
            onDismissRequest = onDeclineReplan,
            containerColor = DietColors.CardSurface,
            title = { Text("Перерахувати меню?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = proposal.replanProposal
                        ?: "Ціни змінилися: було ${formatPrice(proposal.previousTotalCostUah)}, стало " +
                            "${formatPrice(proposal.newTotalCostUah)}, понад ліміт " +
                            "${formatPrice(proposal.maxWeeklyBudgetUah ?: budgetLimit)}. " +
                            "Перерахувати меню тижня в межах бюджету? Ручні заміни страв буде скинуто.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = onAcceptReplan) {
                    Text("Так", color = DietColors.PrimaryGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDeclineReplan) {
                    Text("Залишити", color = DietColors.TextSecondary)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
        // Pinned Header: hide duplicate top refresh button when amber stale-price banner is shown
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(text = "Кошик покупок", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = "Ціни: ${plan.priceSource ?: "каталог застосунку"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = DietColors.TextSecondary
                )
            }
            if (staleCount == 0 && !isPastWeek) {
                OutlinedButton(
                    onClick = { onRefreshPrices(plan.id) },
                    enabled = !uiState.isRefreshingPrices && !uiState.isReplanning,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DietColors.CardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = DietColors.CardSurface,
                        contentColor = DietColors.PrimaryGreen
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (uiState.isRefreshingPrices || uiState.isReplanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = DietColors.PrimaryGreen
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Оновити ціни", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        WeekStripSlot(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .padding(bottom = 8.dp)
        )

        // Новий тиждень або новий план: список кошика з початку
        val cartListState = rememberLazyListState()
        LaunchedEffect(uiState.selectedWeekStart, plan.id) {
            cartListState.scrollToItem(0)
        }
        LazyColumn(
            state = cartListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (canPlanNextWeek) {
                item {
                    DietCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = DietColors.SoftGreenBg,
                        borderColor = DietColors.SoftGreenBorder
                    ) {
                        Text(
                            text = "Покупки на цей тиждень зроблено",
                            style = MaterialTheme.typography.titleMedium,
                            color = DietColors.PrimaryGreen
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Залишки вже в «Домашніх запасах», тож наступне меню їх врахує.",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        PrimaryGreenButton(
                            text = "Меню на наступний тиждень",
                            loading = uiState.isGeneratingPlan,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onPlanNextWeek
                        )
                    }
                }
            }

            // Top amber stale-price banner
            if (staleCount > 0 && !isPastWeek) {
                item {
                    StatusBannerCard(
                        title = "Ціни на $staleCount ${productWordForm(staleCount)} не оновлювалися понад 7 днів",
                        subtitle = "Рекомендуємо оновити ціни перед покупкою",
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = DietColors.WarningBg,
                        borderColor = DietColors.WarningBorder,
                        contentColor = DietColors.WarningText,
                        action = {
                            OutlinedButton(
                                onClick = { onRefreshPrices(plan.id) },
                                enabled = !uiState.isRefreshingPrices,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DietColors.WarningText),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                if (uiState.isRefreshingPrices) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = DietColors.WarningText
                                    )
                                } else {
                                    Text(
                                        text = "Оновити",
                                        color = DietColors.WarningText,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    )
                }
            }

            // Refresh prices budget warning if triggered
            if (!refreshWarning.isNullOrBlank()) {
                item {
                    // Червоний лише коли підсумок справді понад бюджет; інакше (меню перераховано в бюджет): жовтий
                    // Куплений план: лише довідка про сьогоднішні ціни, без тривоги про бюджет
                    // Найдешевший тиждень, свідомо взятий понад бюджет: не тривога, а довідка і пропозиція бюджету
                    val raiseTo = lastRefresh?.suggestedBudgetUah?.takeIf { lastRefresh.purchased != true }
                    val alarm = overBudget && lastRefresh?.purchased != true && raiseTo == null
                    StatusBannerCard(
                        title = when {
                            lastRefresh?.purchased == true -> "Ціни на сьогодні"
                            alarm -> "Увага після оновлення цін"
                            else -> "Ціни оновлено"
                        },
                        subtitle = refreshWarning,
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = if (alarm) DietColors.ErrorBg else DietColors.WarningBg,
                        borderColor = if (alarm) DietColors.ErrorBorder else DietColors.WarningBorder,
                        contentColor = if (alarm) DietColors.ErrorText else DietColors.WarningText,
                        action = if (alarm && lastRefresh?.replanProposed == true && uiState.pendingReplanProposal == null) {
                            {
                                // Користувач обрав «Залишити»: можна повернутися до пропозиції
                                OutlinedButton(
                                    onClick = onReopenReplan,
                                    enabled = !uiState.isRefreshingPrices && !uiState.isReplanning,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, DietColors.ErrorText),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Перерахувати", color = DietColors.ErrorText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                            }
                        } else null
                    )
                }
                lastRefresh?.suggestedBudgetUah?.takeIf { lastRefresh.purchased != true }?.let { budget ->
                    item {
                        TwoLineDietButton(
                            title = "Збільшити бюджет до ${formatInt(budget.roundToInt())} ₴",
                            subtitle = "і скласти меню",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !uiState.isGeneratingPlan && !isPastWeek,
                            outlined = true,
                            onClick = { onRaiseBudget(budget) }
                        )
                    }
                }
            }

            // Запаси змінилися після складання плану: бекенд перерахував кошик (страви ті самі).
            // Понад бюджет: червоний банер з «Перерахувати»; банер «Оновити ціни» вже містить цю зміну
            val pantryNotice = plan.warnings.lastOrNull { it.code == "PANTRY_RECALCULATED" }?.message
            if (pantryNotice != null && refreshWarning.isNullOrBlank() && !isPurchased) {
                item {
                    val alarm = overBudget && !plan.acceptedOverBudget
                    StatusBannerCard(
                        title = if (alarm) "Запаси змінилися: понад бюджет" else "Запаси змінилися",
                        subtitle = pantryNotice,
                        icon = Icons.Rounded.WarningAmber,
                        backgroundColor = if (alarm) DietColors.ErrorBg else DietColors.WarningBg,
                        borderColor = if (alarm) DietColors.ErrorBorder else DietColors.WarningBorder,
                        contentColor = if (alarm) DietColors.ErrorText else DietColors.WarningText,
                        action = if (alarm && uiState.pendingReplanProposal == null && !isPastWeek) {
                            {
                                OutlinedButton(
                                    onClick = { onReplanAfterPantryChange(pantryNotice) },
                                    enabled = !uiState.isRefreshingPrices && !uiState.isReplanning,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, DietColors.ErrorText),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Перерахувати", color = DietColors.ErrorText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                            }
                        } else null
                    )
                }
            }

            // Dark forest-green total summary card AT THE TOP with 3 equal-width & equal-height tiles
            item {
                DarkHeroCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Разом до сплати",
                                color = DietColors.DarkForestMutedText,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatPrice(plan.weekTotalUah()),
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        SoftPillBadge(
                            text = "Бюджет: ${formatPrice(budgetLimit)}",
                            bgColor = if (overBudget) DietColors.ErrorBg else DietColors.DarkForestTile,
                            borderColor = if (overBudget) DietColors.ErrorBorder else DietColors.PrimaryGreen,
                            textColor = if (overBudget) DietColors.ErrorText else Color.White
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    CartTotalsTiles(
                        positions = cartItems.size,
                        packages = totalPackages,
                        spoilGrams = perishableLeftover,
                        spoilUah = costSplit.spoilUah.roundToInt()
                    )
                }
            }

            // «Деталі витрат» (згорнуто): з чого складається «Разом до сплати»
            item {
                CostDetailsCard(
                    split = costSplit,
                    laterGrams = homeLeftover,
                    spoilGrams = perishableLeftover,
                    expanded = costDetailsExpanded,
                    onToggle = { costDetailsExpanded = !costDetailsExpanded }
                )
            }

            // «Я купив(ла)»: після позначки «Оновити ціни» лише показує сьогоднішні ціни
            item {
                DietCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = isPurchased,
                            onCheckedChange = { checked -> onSetPurchased(plan.id, checked) },
                            enabled = !uiState.isSettingPurchased && !isPastWeek,
                            colors = CheckboxDefaults.colors(checkedColor = DietColors.PrimaryGreen)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Я купив(ла)", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                text = if (isPurchased) {
                                    "Кошик куплено: «Оновити ціни» лише показує сьогоднішні ціни, меню й кошик не змінюються"
                                } else {
                                    "Позначте після покупки, щоб оновлення цін не змінювало меню"
                                },
                                fontSize = 12.sp,
                                color = DietColors.TextSecondary
                            )
                        }
                    }
                }
            }

            // Clean white container with dividers for shopping items
            item {
                DietCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    cartItems.forEachIndexed { idx, item ->
                        CartItemRow(
                            item = item,
                            pantryTotalG = pantryByProductId[item.productId] ?: 0
                        )
                        if (idx < cartItems.lastIndex) {
                            HorizontalDivider(
                                color = DietColors.CardBorder,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }

            if (carryOverItems.isNotEmpty()) {
                item {
                    DietCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = if (isPurchased) DietColors.CardSurface else DietColors.SoftGreenBg,
                        borderColor = if (isPurchased) DietColors.CardBorder else DietColors.SoftGreenBorder
                    ) {
                        Text(
                            text = "Залишиться вдома: ${formatPrice(costSplit.laterUah)} · $homeLeftover г (${carryOverItems.size} поз.)",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isPurchased) DietColors.TextSecondary else DietColors.PrimaryGreen
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isPurchased) {
                                "Залишки середнього та тривалого зберігання вже додано до «Домашніх запасів», " +
                                    "а використані запаси списано. Зніміть позначку «Я купив(ла)», щоб повернути запаси як були."
                            } else {
                                "Після позначки «Я купив(ла)» ці залишки автоматично додадуться до «Домашніх запасів», " +
                                    "а грами «з запасів» буде списано."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CartItemRow(
    item: ShoppingCartItemResponse,
    pantryTotalG: Int
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = item.productName,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = formatPrice(item.totalCostUah),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = DietColors.TextPrimary
            )
        }

        Spacer(Modifier.height(3.dp))
        // «Потрібно X г · з запасів Y г · залишок Z г»; залишок рахується один раз на продукт
        val summaryText = if (item.packagesToBuy == 0 && item.pantryUsedG > 0) {
            val usedPantryText = formatProductAmount(item.pantryUsedG, item.displayUnit, item.unitWeightG)
            val remainingAtHome = (pantryTotalG - item.pantryUsedG).coerceAtLeast(0)
            if (remainingAtHome > 0) {
                val remainingText = formatProductAmount(remainingAtHome, item.displayUnit, item.unitWeightG)
                "Покрито домашніми запасами: $usedPantryText · залишиться вдома $remainingText"
            } else {
                "Покрито домашніми запасами: $usedPantryText"
            }
        } else {
            buildList {
                add("Потрібно ${formatProductAmount(item.totalNeededG, item.displayUnit, item.unitWeightG)}")
                if (item.pantryUsedG > 0) {
                    add("з запасів ${formatProductAmount(item.pantryUsedG, item.displayUnit, item.unitWeightG)}")
                }
                if (item.visibleLeftoverG() > 0) {
                    add("залишок ${formatProductAmount(item.visibleLeftoverG(), item.displayUnit, item.unitWeightG)}")
                }
            }.joinToString(" · ")
        }
        Text(
            text = summaryText,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 13.sp
        )

        // Конкретні товари магазину
        val offers = item.offers.filter { it.packagesToBuy > 0 }
        if (offers.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                offers.forEach { offer -> CartOfferRow(item, offer) }
            }
        }

        if (item.isPriceStale && offers.none { it.isPriceStale }) {
            Spacer(Modifier.height(6.dp))
            StalePriceBadge()
        }
    }
}

/**
 * Плитки підсумку кошика: однакової висоти, підпис і число одне під одним угорі. Третя плитка ширша
 * й має окремий рядок для ₴; її підпис завжди в один рядок (шрифт зменшується за потреби).
 */
@Composable
internal fun CartTotalsTiles(positions: Int, packages: Int, spoilGrams: Int, spoilUah: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DarkHeroStatTile(
            label = "Позицій",
            value = "$positions",
            fitLabelToOneLine = true,
            modifier = Modifier.weight(1f).fillMaxHeight().testTag("cartTile0")
        )
        DarkHeroStatTile(
            label = "Упаковок",
            value = "$packages\u00A0шт",
            fitLabelToOneLine = true,
            modifier = Modifier.weight(1f).fillMaxHeight().testTag("cartTile1")
        )
        // Жовта плитка: швидкопсувні залишки, які можуть зіпсуватися до наступного тижня
        DarkHeroStatTile(
            label = "Може зіпсуватися",
            value = "$spoilGrams\u00A0г",
            secondaryValue = "${formatInt(spoilUah)}\u00A0₴",
            fitLabelToOneLine = true,
            backgroundColor = DietColors.WarningBg,
            labelColor = DietColors.WarningText,
            valueColor = DietColors.WarningText,
            modifier = Modifier.weight(1.3f).fillMaxHeight().testTag("cartTile2")
        )
    }
}

@Composable
private fun CartOfferRow(item: ShoppingCartItemResponse, offer: CartOfferLineResponse) {
    val weighted = offer.isWeighted || item.isWeighted
    val amount = if (weighted) {
        "${offer.packageSizeG * offer.packagesToBuy} г на вагу"
    } else {
        "${formatProductAmount(offer.packageSizeG, item.displayUnit, item.unitWeightG)} × ${offer.packagesToBuy}"
    }
    val uriHandler = LocalUriHandler.current
    // Резерв каталогу: не товар Сільпо, тож без посилання й без зеленого «товарного» вигляду
    val catalog = offer.isCatalogFallback
    val url = offer.productUrl.takeUnless { catalog }
    // Рядок товару відкриває сторінку товару в Сільпо: звірити товар і ціну
    val clickModifier = if (url != null) {
        Modifier.clickable { runCatching { uriHandler.openUri(url) } }
    } else {
        Modifier
    }
    Column(modifier = Modifier.fillMaxWidth().then(clickModifier)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.Top) {
                Text(
                    text = "${offer.title} · $amount",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (catalog) DietColors.TextSecondary else DietColors.PrimaryGreen,
                    fontWeight = if (catalog) FontWeight.Normal else FontWeight.SemiBold,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (url != null) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = "Відкрити товар у Сільпо",
                        tint = DietColors.PrimaryGreen,
                        modifier = Modifier.size(14.dp).padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            // Ціна цієї пропозиції; акція: тут же, праворуч від ціни, стара ціна під нею
            Column(horizontalAlignment = Alignment.End) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatPrice(offer.totalCostUah),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (offer.isPromo) DietColors.PrimaryGreen else DietColors.TextSecondary,
                        fontWeight = if (offer.isPromo) FontWeight.SemiBold else FontWeight.Normal
                    )
                    if (offer.isPromo) {
                        SoftPillBadge(
                            text = "Акція",
                            bgColor = DietColors.SoftGreenBg,
                            borderColor = DietColors.SoftGreenBorder,
                            textColor = DietColors.PrimaryGreen
                        )
                    }
                }
                if (offer.isPromo) {
                    offer.oldPriceUah?.let { old ->
                        Text(
                            text = formatPrice(old * offer.packagesToBuy),
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary,
                            textDecoration = TextDecoration.LineThrough
                        )
                    }
                }
                // Куплений план: сьогоднішня ціна тих самих упаковок, лише підказкою
                offer.currentPriceUah?.takeIf { kotlin.math.abs(it - offer.unitPriceUah) >= 0.005 }?.let { today ->
                    Text(
                        text = "сьогодні ${formatPrice(today * offer.packagesToBuy)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (today > offer.unitPriceUah) DietColors.ErrorText else DietColors.PrimaryGreen
                    )
                }
            }
        }
        if (catalog) {
            Text(
                text = "Орієнтовна ціна (каталог)",
                style = MaterialTheme.typography.labelSmall,
                color = DietColors.TextSecondary
            )
        }
        if (offer.isPriceStale) {
            Spacer(Modifier.height(4.dp))
            StalePriceBadge()
        }
    }
}

@Composable
private fun StalePriceBadge() {
    SoftPillBadge(
        text = "Ціна неактуальна",
        bgColor = DietColors.WarningBg,
        borderColor = DietColors.WarningBorder,
        textColor = DietColors.WarningText
    )
}

private fun productWordForm(count: Int): String = when {
    count % 10 == 1 && count % 100 != 11 -> "товар"
    count % 10 in 2..4 && count % 100 !in 12..14 -> "товари"
    else -> "товарів"
}

/** Вартість залишку позиції (MEDIUM/LONG: «запас на потім», SHORT: «може зіпсуватися»): решта після спожитого. */
private fun ShoppingCartItemResponse.leftoverCostUah(): Double =
    (totalCostUah - consumedCostUah()).coerceAtLeast(0.0)

/**
 * Вартість грамів, які з'їдаються за меню: куплені грами × частка, що піде в страви
 * ((потрібно - із запасів) / куплено), за середньою ціною грама купленого.
 */
private fun ShoppingCartItemResponse.consumedCostUah(): Double {
    val bought = purchasedG ?: offers.sumOf { it.packageSizeG * it.packagesToBuy }
    if (bought <= 0 || totalCostUah <= 0.0) return 0.0
    val eatenFromPurchase = (totalNeededG - pantryUsedG).coerceIn(0, bought)
    return totalCostUah * eatenFromPurchase / bought
}

/**
 * Розклад «Разом до сплати» на три частини в копійках. «Спожите» береться як решта, тож сума трьох показаних
 * частин завжди точно дорівнює підсумку кошика.
 */
internal data class CartCostSplit(val totalUah: Double, val consumedUah: Double, val laterUah: Double, val spoilUah: Double) {
    companion object {
        fun of(totalUah: Double, laterUah: Double, spoilUah: Double): CartCostSplit {
            val totalKop = Math.round(totalUah * 100)
            val laterKop = Math.round(laterUah * 100).coerceIn(0, totalKop)
            val spoilKop = Math.round(spoilUah * 100).coerceIn(0, totalKop - laterKop)
            val consumedKop = totalKop - laterKop - spoilKop
            return CartCostSplit(totalKop / 100.0, consumedKop / 100.0, laterKop / 100.0, spoilKop / 100.0)
        }

        /**
         * Розклад кошика: «Запас на потім» (MEDIUM/LONG) і «Може зіпсуватися» (SHORT) лише з показаних залишків
         * (від 20 г); вартість менших залишків іде у «Спожите».
         */
        fun forCart(totalUah: Double, items: List<ShoppingCartItemResponse>): CartCostSplit {
            val withLeftover = items.filter { it.visibleLeftoverG() > 0 }
            return of(
                totalUah = totalUah,
                laterUah = withLeftover.filter { it.effectiveShelfLife() != ShelfLifeCategory.SHORT }
                    .sumOf { it.leftoverCostUah() },
                spoilUah = withLeftover.filter { it.effectiveShelfLife() == ShelfLifeCategory.SHORT }
                    .sumOf { it.leftoverCostUah() }
            )
        }
    }
}

@Composable
private fun CostDetailsCard(
    split: CartCostSplit,
    laterGrams: Int,
    spoilGrams: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    DietCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Деталі витрат", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Згорнути" else "Розгорнути",
                tint = DietColors.TextSecondary
            )
        }
        if (expanded) {
            CostDetailsRow("Спожите", formatPrice(split.consumedUah), DietColors.TextPrimary)
            CostDetailsRow("Запас на потім", "${formatPrice(split.laterUah)} · $laterGrams\u00A0г", DietColors.TextPrimary)
            CostDetailsRow("Може зіпсуватися", "${formatPrice(split.spoilUah)} · $spoilGrams\u00A0г", DietColors.WarningText)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CostDetailsRow(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = DietColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color)
    }
}

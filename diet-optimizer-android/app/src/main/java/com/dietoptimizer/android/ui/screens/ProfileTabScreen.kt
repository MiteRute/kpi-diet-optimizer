package com.dietoptimizer.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dietoptimizer.android.data.remote.PantryItemRequest
import com.dietoptimizer.android.data.remote.PantryItemResponse
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.data.remote.ProductResponse
import com.dietoptimizer.android.data.remote.ShelfLifeCategory
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@Composable
fun ProfileTabScreen(
    uiState: DietUiState,
    onEditProfile: () -> Unit,
    onSavePantry: (List<PantryItemRequest>) -> Unit,
    onClearPantry: () -> Unit,
    onOpenPlan: (Long) -> Unit,
    onDeletePlan: (Long) -> Unit,
    onExportData: (onJsonReady: (String) -> Unit) -> Unit,
    onExportSaved: () -> Unit,
    onExportError: (String) -> Unit,
    onDeleteAccount: (password: String?, confirmationText: String?, onSuccess: () -> Unit) -> Unit,
    onClearDeleteAccountError: () -> Unit,
    onLogout: () -> Unit
) {
    var showPantryAddDialog by remember { mutableStateOf(false) }
    var showClearPantryConfirm by remember { mutableStateOf(false) }
    var isPantryExpanded by remember { mutableStateOf(false) }
    var editingPantryProductId by remember { mutableStateOf<Long?>(null) }
    var editingGramsText by remember { mutableStateOf("") }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var deletePassword by remember { mutableStateOf("") }
    var deletePasswordVisible by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uiState.isLoggedIn) {
        if (!uiState.isLoggedIn) {
            showDeleteAccountDialog = false
        }
    }

    val context = LocalContext.current
    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
                onExportSaved()
            } catch (e: Exception) {
                onExportError("Не вдалося зберегти файл: ${e.message ?: "невідома помилка"}")
            }
        }
    }

    val profile = uiState.profile
    val productsById = remember(uiState.products) { uiState.products.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
    ) {
        // Pinned Header (stays cleanly below system status bar on scroll)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Профіль", style = MaterialTheme.typography.headlineMedium)
                if (!uiState.userEmail.isNullOrBlank()) {
                    Text(
                        text = uiState.userEmail,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            IconButton(onClick = onLogout) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = "Вийти",
                    tint = DietColors.ErrorText
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Nutrition Profile Summary Card (no truncated labels!)
            item {
                DietCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "Параметри харчування", style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = DietColors.PrimaryGreen)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (profile != null) {
                        ProfileKeyValue("Цільова калорійність", "${formatInt(profile.targetCalories)} ккал/день")
                        ProfileMacroRangesRow(
                            label = "КБЖВ (г / день)",
                            proteinRange = "${profile.minProtein}–${profile.maxProtein}\u00A0г",
                            fatRange = "${profile.minFat}–${profile.maxFat}\u00A0г",
                            carbsRange = "${profile.minCarbs}–${profile.maxCarbs}\u00A0г"
                        )
                        ProfileKeyValue("Тижневий бюджет", formatPrice(profile.maxWeeklyBudgetUah))
                        ProfileKeyValue("Прийомів на день", "${profile.mealsPerDay} · до ${profile.maxCookTimeMin} хв")
                        ProfileKeyValue("Виключено продуктів", "${profile.excludedProductIds.size}")
                    } else {
                        Text("Профіль ще не налаштовано", style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(14.dp))
                    PrimaryGreenButton(
                        text = if (profile != null) "Редагувати профіль" else "Налаштувати профіль",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onEditProfile
                    )
                }
            }

            // Home Pantry Card (compact, grouped by shelf life, formatted units, clear-all)
            item {
                val shortTermItems = remember(uiState.pantry, productsById) {
                    uiState.pantry.filter { item ->
                        val shelf = productsById[item.productId]?.effectiveShelfLife()
                        shelf == ShelfLifeCategory.SHORT || shelf == ShelfLifeCategory.MEDIUM
                    }
                }
                val longTermItems = remember(uiState.pantry, productsById) {
                    uiState.pantry.filter { item ->
                        val shelf = productsById[item.productId]?.effectiveShelfLife()
                        shelf != ShelfLifeCategory.SHORT && shelf != ShelfLifeCategory.MEDIUM
                    }
                }
                val canCollapse = uiState.pantry.size > 4
                val maxVisible = if (canCollapse && !isPantryExpanded) 4 else uiState.pantry.size
                val visibleShortTerm = shortTermItems.take(maxVisible)
                val remainingSlots = (maxVisible - visibleShortTerm.size).coerceAtLeast(0)
                val visibleLongTerm = longTermItems.take(remainingSlots)

                DietCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (uiState.pantry.isNotEmpty()) {
                                "Домашні запаси (${uiState.pantry.size})"
                            } else {
                                "Домашні запаси"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (uiState.pantry.isNotEmpty()) {
                                TextButton(
                                    onClick = { showClearPantryConfirm = true },
                                    enabled = !uiState.isSavingPantry,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Очистити",
                                        color = DietColors.ErrorText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { showPantryAddDialog = true },
                                enabled = !uiState.isSavingPantry,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DietColors.PrimaryGreen),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = DietColors.PrimaryGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Додати", color = DietColors.PrimaryGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Вкажіть наявну вагу — вона відніметься від кошика при розрахунку та перерахується при заміні страв (запис у профілі не видаляється автоматично).",
                        style = MaterialTheme.typography.labelMedium,
                        color = DietColors.TextSecondary,
                        lineHeight = 17.sp
                    )

                    Spacer(Modifier.height(12.dp))

                    if (uiState.pantry.isEmpty()) {
                        Text(
                            text = "Запаси порожні. Додайте продукти, які вже є вдома, щоб зменшити вартість кошика.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        if (visibleShortTerm.isNotEmpty()) {
                            PantryGroupHeader("На найближчий тиждень")
                            visibleShortTerm.forEachIndexed { idx, pantryItem ->
                                PantryItemRow(
                                    pantryItem = pantryItem,
                                    product = productsById[pantryItem.productId],
                                    onEdit = {
                                        editingPantryProductId = pantryItem.productId
                                        editingGramsText = pantryItem.quantityG.toString()
                                    },
                                    onDelete = {
                                        val updated = uiState.pantry
                                            .filterNot { it.productId == pantryItem.productId }
                                            .map { PantryItemRequest(it.productId, it.quantityG) }
                                        onSavePantry(updated)
                                    }
                                )
                                if (idx < visibleShortTerm.lastIndex) {
                                    HorizontalDivider(color = DietColors.CardBorder)
                                }
                            }
                        }

                        if (visibleLongTerm.isNotEmpty()) {
                            if (visibleShortTerm.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                            }
                            PantryGroupHeader("Тривале зберігання")
                            visibleLongTerm.forEachIndexed { idx, pantryItem ->
                                PantryItemRow(
                                    pantryItem = pantryItem,
                                    product = productsById[pantryItem.productId],
                                    onEdit = {
                                        editingPantryProductId = pantryItem.productId
                                        editingGramsText = pantryItem.quantityG.toString()
                                    },
                                    onDelete = {
                                        val updated = uiState.pantry
                                            .filterNot { it.productId == pantryItem.productId }
                                            .map { PantryItemRequest(it.productId, it.quantityG) }
                                        onSavePantry(updated)
                                    }
                                )
                                if (idx < visibleLongTerm.lastIndex) {
                                    HorizontalDivider(color = DietColors.CardBorder)
                                }
                            }
                        }

                        if (canCollapse) {
                            Spacer(Modifier.height(6.dp))
                            HorizontalDivider(color = DietColors.CardBorder)
                            TextButton(
                                onClick = { isPantryExpanded = !isPantryExpanded },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isPantryExpanded) "Згорнути" else "Показати всі (${uiState.pantry.size})",
                                    color = DietColors.PrimaryGreen,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.5.sp
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (isPantryExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = DietColors.PrimaryGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Archive of past weeks (only valid feasible plans)
            val validHistory = uiState.planHistory.filter { it.status == PlanStatus.FEASIBLE }
            item {
                Text(text = "Архів минулих тижнів (${validHistory.size})", style = MaterialTheme.typography.titleMedium)
            }

            if (validHistory.isEmpty()) {
                item {
                    DietCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Збережених планів в архіві ще немає.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                items(validHistory, key = { it.id }) { summary ->
                    val isCurrent = uiState.activePlan?.id == summary.id
                    DietCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = if (isCurrent) DietColors.PrimaryGreen else DietColors.CardBorder,
                        onClick = { onOpenPlan(summary.id) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "План від ${summary.startDate}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontSize = 15.sp
                                    )
                                    if (isCurrent) {
                                        Spacer(Modifier.width(8.dp))
                                        SoftPillBadge(text = "Активний")
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${formatPrice(summary.totalCostUah)} · ${formatKcal(summary.avgCalories)} ккал/день · ${summary.totalCookTimeMin} хв",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontSize = 13.sp
                                )
                            }
                            IconButton(onClick = { onDeletePlan(summary.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Видалити план",
                                    tint = DietColors.ErrorText
                                )
                            }
                        }
                    }
                }
            }

            // Data & Privacy Card
            item {
                DietCard(modifier = Modifier.fillMaxWidth()) {
                    Text(text = "Дані та приватність", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Ви можете завантажити копію всіх своїх даних або ознайомитися з умовами їх зберігання.",
                        style = MaterialTheme.typography.labelMedium,
                        color = DietColors.TextSecondary,
                        lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            onExportData { json ->
                                pendingExportJson = json
                                exportFileLauncher.launch("diet-optimizer-data.json")
                            }
                        },
                        enabled = !uiState.isExportingData,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DietColors.PrimaryGreen),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = DietColors.CardSurface,
                            contentColor = DietColors.PrimaryGreen
                        )
                    ) {
                        if (uiState.isExportingData) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = DietColors.PrimaryGreen
                            )
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = if (uiState.isExportingData) "Підготовка JSON..." else "Експортувати мої дані (JSON)",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = { showPrivacyPolicy = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Політика конфіденційності",
                            color = DietColors.PrimaryGreen,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.5.sp
                        )
                    }
                }
            }

            item {
                OutlinedDietButton(
                    text = "Вийти з акаунта",
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = DietColors.ErrorBorder,
                    textColor = DietColors.ErrorText,
                    onClick = onLogout
                )
            }

            item {
                TextButton(
                    onClick = {
                        deletePassword = ""
                        deletePasswordVisible = false
                        deleteConfirmText = ""
                        onClearDeleteAccountError()
                        showDeleteAccountDialog = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Видалити акаунт і персональні дані",
                        color = DietColors.ErrorText,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.5.sp
                    )
                }
            }
        }
    }

    // Add pantry product modal dialog (no accidental swipe-to-dismiss)
    if (showPantryAddDialog) {
        PantryProductPickerDialog(
            products = uiState.products,
            onSelectProduct = { product ->
                showPantryAddDialog = false
                editingPantryProductId = product.id
                val existingQty = uiState.pantry.find { it.productId == product.id }?.quantityG
                editingGramsText = existingQty?.toString() ?: ""
            },
            onDismiss = { showPantryAddDialog = false }
        )
    }

    // Edit arbitrary grams dialog
    val editProdId = editingPantryProductId
    if (editProdId != null) {
        val productObj = uiState.products.find { it.id == editProdId }
        val productName = productObj?.name
            ?: uiState.pantry.find { it.productId == editProdId }?.productName
            ?: "Продукт"
        val stdPackHint = productObj?.packageSizeG

        AlertDialog(
            onDismissRequest = { editingPantryProductId = null },
            containerColor = DietColors.CardSurface,
            title = { Text(productName, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text(
                        text = "Введіть будь-яку наявну вагу в грамах (наприклад, 600 г від початої пачки; 0 — видалити):",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (stdPackHint != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Стандартна фасовка: $stdPackHint г",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = editingGramsText,
                        onValueChange = { editingGramsText = it.filter { ch -> ch.isDigit() }.take(5) },
                        placeholder = { Text(stdPackHint?.toString() ?: "500") },
                        suffix = { Text("г") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val grams = editingGramsText.toIntOrNull() ?: 0
                    val updatedMap = uiState.pantry.associate { it.productId to it.quantityG }.toMutableMap()
                    if (grams > 0) updatedMap[editProdId] = grams else updatedMap.remove(editProdId)
                    onSavePantry(updatedMap.map { (id, qty) -> PantryItemRequest(id, qty) })
                    editingPantryProductId = null
                }) {
                    Text("Зберегти", color = DietColors.PrimaryGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingPantryProductId = null }) {
                    Text("Скасувати", color = DietColors.TextSecondary)
                }
            }
        )
    }

    if (showClearPantryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearPantryConfirm = false },
            containerColor = DietColors.CardSurface,
            title = { Text("Очистити домашні запаси?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "Усі позиції (${uiState.pantry.size}) будуть видалені з домашніх запасів.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearPantryConfirm = false
                    isPantryExpanded = false
                    onClearPantry()
                }) {
                    Text("Очистити", color = DietColors.ErrorText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearPantryConfirm = false }) {
                    Text("Скасувати", color = DietColors.TextSecondary)
                }
            }
        )
    }

    if (showPrivacyPolicy) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
    }

    if (showDeleteAccountDialog) {
        val requiresPassword = remember { uiState.hasPassword }
        val canConfirmDelete = if (requiresPassword) {
            deletePassword.isNotBlank() && !uiState.isDeletingAccount
        } else {
            deleteConfirmText.trim().equals("ВИДАЛИТИ", ignoreCase = true) && !uiState.isDeletingAccount
        }

        AlertDialog(
            onDismissRequest = {
                if (!uiState.isDeletingAccount) {
                    showDeleteAccountDialog = false
                    onClearDeleteAccountError()
                }
            },
            containerColor = DietColors.CardSurface,
            title = {
                Text(
                    text = "Видалити акаунт назавжди?",
                    style = MaterialTheme.typography.titleLarge,
                    color = DietColors.ErrorText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Буде безповоротно видалено ваш акаунт, профіль харчування, збережені плани, домашні запаси та локальні налаштування калькулятора. Відновити дані буде неможливо.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (requiresPassword) {
                        OutlinedTextField(
                            value = deletePassword,
                            onValueChange = {
                                deletePassword = it
                                if (uiState.deleteAccountError != null) onClearDeleteAccountError()
                            },
                            label = { Text("Поточний пароль") },
                            singleLine = true,
                            enabled = !uiState.isDeletingAccount,
                            isError = uiState.deleteAccountError != null,
                            visualTransformation = if (deletePasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { deletePasswordVisible = !deletePasswordVisible }) {
                                    Icon(
                                        imageVector = if (deletePasswordVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                        contentDescription = if (deletePasswordVisible) "Сховати пароль" else "Показати пароль",
                                        tint = DietColors.TextSecondary
                                    )
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "Введіть слово ВИДАЛИТИ для підтвердження:",
                            style = MaterialTheme.typography.labelLarge,
                            color = DietColors.TextPrimary
                        )
                        OutlinedTextField(
                            value = deleteConfirmText,
                            onValueChange = {
                                deleteConfirmText = it
                                if (uiState.deleteAccountError != null) onClearDeleteAccountError()
                            },
                            placeholder = { Text("ВИДАЛИТИ", color = DietColors.TextSecondary) },
                            singleLine = true,
                            enabled = !uiState.isDeletingAccount,
                            isError = uiState.deleteAccountError != null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!uiState.deleteAccountError.isNullOrBlank()) {
                        Text(
                            text = uiState.deleteAccountError,
                            color = DietColors.ErrorText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canConfirmDelete,
                    onClick = {
                        val closeDialog = { showDeleteAccountDialog = false }
                        if (requiresPassword) {
                            onDeleteAccount(deletePassword, null, closeDialog)
                        } else {
                            onDeleteAccount(null, deleteConfirmText.trim(), closeDialog)
                        }
                    }
                ) {
                    if (uiState.isDeletingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = DietColors.ErrorText
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = "Видалити назавжди",
                        color = if (canConfirmDelete) {
                            DietColors.ErrorText
                        } else {
                            DietColors.TextSecondary
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isDeletingAccount,
                    onClick = {
                        showDeleteAccountDialog = false
                        onClearDeleteAccountError()
                    }
                ) {
                    Text("Скасувати", color = DietColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun PantryGroupHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = DietColors.TextSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun PantryItemRow(
    pantryItem: PantryItemResponse,
    product: ProductResponse?,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val formattedQty = formatProductAmount(
        grams = pantryItem.quantityG,
        displayUnit = product?.displayUnit ?: "г",
        unitWeightG = product?.unitWeightG ?: 1
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pantryItem.productName,
                fontWeight = FontWeight.Medium,
                color = DietColors.TextPrimary,
                fontSize = 14.sp
            )
            Text(
                text = "$formattedQty у наявності",
                style = MaterialTheme.typography.labelMedium,
                color = DietColors.PrimaryGreen
            )
        }
        IconButton(
            onClick = onEdit,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(Icons.Rounded.Edit, contentDescription = "Редагувати", tint = DietColors.TextSecondary, modifier = Modifier.size(18.dp))
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Видалити", tint = DietColors.ErrorText, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ProfileKeyValue(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            color = DietColors.TextPrimary,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun ProfileMacroRangesRow(
    label: String,
    proteinRange: String,
    fatRange: String,
    carbsRange: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfileMacroMiniTile(
                label = "Білки",
                value = proteinRange,
                accent = DietColors.MacroProtein,
                modifier = Modifier.weight(1f)
            )
            ProfileMacroMiniTile(
                label = "Жири",
                value = fatRange,
                accent = DietColors.MacroFat,
                modifier = Modifier.weight(1f)
            )
            ProfileMacroMiniTile(
                label = "Вуглеводи",
                value = carbsRange,
                accent = DietColors.MacroCarbs,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ProfileMacroMiniTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(DietColors.AppBackground)
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = DietColors.TextSecondary,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun PantryProductPickerDialog(
    products: List<ProductResponse>,
    onSelectProduct: (ProductResponse) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(products, query) {
        if (query.isBlank()) products
        else products.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }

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
                    .fillMaxHeight(0.80f),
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
                            text = "Додати продукт у запаси",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Закрити", tint = DietColors.TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Пошук продукту...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { prod ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = DietColors.AppBackground,
                                border = BorderStroke(1.dp, DietColors.CardBorder),
                                onClick = { onSelectProduct(prod) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = prod.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Text(text = "крок ${prod.packageSizeG} г", fontSize = 12.sp, color = DietColors.TextSecondary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedDietButton(
                        text = "Закрити",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

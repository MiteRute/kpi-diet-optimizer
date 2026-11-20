package com.dietoptimizer.android.ui.screens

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.data.remote.PantryItemRequest
import com.dietoptimizer.android.data.remote.ProductResponse
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileTabScreen(
    uiState: DietUiState,
    onEditProfile: () -> Unit,
    onSavePantry: (List<PantryItemRequest>) -> Unit,
    onOpenPlan: (Long) -> Unit,
    onDeletePlan: (Long) -> Unit,
    onLogout: () -> Unit
) {
    var showPantryAddDialog by remember { mutableStateOf(false) }
    var editingPantryProductId by remember { mutableStateOf<Long?>(null) }
    var editingGramsText by remember { mutableStateOf("") }

    val profile = uiState.profile

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Logout
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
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
        }

        // Nutrition Profile Summary Card
        item {
            DietCard {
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
                    ProfileKeyValue("Цільова калорійність", "${formatInt(profile.targetCalories)} ккал / день")
                    ProfileKeyValue("Білки / Жири / Вуглеводи", "${profile.minProtein}-${profile.maxProtein}г / ${profile.minFat}-${profile.maxFat}г / ${profile.minCarbs}-${profile.maxCarbs}г")
                    ProfileKeyValue("Тижневий бюджет", formatPrice(profile.maxWeeklyBudgetUah))
                    ProfileKeyValue("Прийомів на день", "${profile.mealsPerDay} · до ${profile.maxCookTimeMin} хв")
                    ProfileKeyValue("Виключено продуктів", "${profile.excludedProductIds.size}")
                } else {
                    Text("Профіль ще не завантажено", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(14.dp))
                PrimaryGreenButton(
                    text = "Редагувати профіль і скласти меню",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onEditProfile
                )
            }
        }

        // Home Pantry Card
        item {
            DietCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Домашні запаси", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Враховуються при формуванні кошика",
                            style = MaterialTheme.typography.labelMedium,
                            color = DietColors.TextSecondary
                        )
                    }
                    OutlinedButton(
                        onClick = { showPantryAddDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DietColors.PrimaryGreen),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = DietColors.PrimaryGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Додати", color = DietColors.PrimaryGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (uiState.pantry.isEmpty()) {
                    Text(
                        text = "Запаси порожні. Додайте продукти, які вже є вдома, щоб зменшити вартість кошика.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    uiState.pantry.forEachIndexed { idx, pantryItem ->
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
                                    text = "${pantryItem.quantityG} г у наявності",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DietColors.PrimaryGreen
                                )
                            }
                            IconButton(
                                onClick = {
                                    editingPantryProductId = pantryItem.productId
                                    editingGramsText = pantryItem.quantityG.toString()
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Редагувати", tint = DietColors.TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    val updated = uiState.pantry
                                        .filterNot { it.productId == pantryItem.productId }
                                        .map { PantryItemRequest(it.productId, it.quantityG) }
                                    onSavePantry(updated)
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Видалити", tint = DietColors.ErrorText, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (idx < uiState.pantry.lastIndex) {
                            HorizontalDivider(color = DietColors.CardBorder)
                        }
                    }
                }
            }
        }

        // Plan History
        item {
            Text(text = "Історія планів (${uiState.planHistory.size})", style = MaterialTheme.typography.titleMedium)
        }

        if (uiState.planHistory.isEmpty()) {
            item {
                DietCard {
                    Text(
                        text = "Збережених планів ще немає.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            items(uiState.planHistory, key = { it.id }) { summary ->
                val isCurrent = uiState.activePlan?.id == summary.id
                DietCard(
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

        item {
            OutlinedDietButton(
                text = "Вийти з акаунта",
                modifier = Modifier.fillMaxWidth(),
                borderColor = DietColors.ErrorBorder,
                textColor = DietColors.ErrorText,
                onClick = onLogout
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    // Add pantry product modal bottom sheet
    if (showPantryAddDialog) {
        PantryProductPickerSheet(
            products = uiState.products,
            onSelectProduct = { product ->
                showPantryAddDialog = false
                editingPantryProductId = product.id
                val existingQty = uiState.pantry.find { it.productId == product.id }?.quantityG
                editingGramsText = (existingQty ?: product.packageSizeG).toString()
            },
            onDismiss = { showPantryAddDialog = false }
        )
    }

    // Edit grams dialog
    val editProdId = editingPantryProductId
    if (editProdId != null) {
        val productName = uiState.products.find { it.id == editProdId }?.name
            ?: uiState.pantry.find { it.productId == editProdId }?.productName
            ?: "Продукт"

        AlertDialog(
            onDismissRequest = { editingPantryProductId = null },
            containerColor = DietColors.CardSurface,
            title = { Text(productName, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text("Вкажіть кількість у грамах (0 — видалити):", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = editingGramsText,
                        onValueChange = { editingGramsText = it.filter { ch -> ch.isDigit() } },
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
}

@Composable
private fun ProfileKeyValue(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(8.dp))
        Text(text = value, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = DietColors.TextPrimary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PantryProductPickerSheet(
    products: List<ProductResponse>,
    onSelectProduct: (ProductResponse) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(products, query) {
        if (query.isBlank()) products
        else products.filter { it.name.contains(query.trim(), ignoreCase = true) }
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
            Text(text = "Додати продукт у запаси", style = MaterialTheme.typography.titleLarge)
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
                    .heightIn(max = 360.dp),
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
                            Text(text = "уп. ${prod.packageSizeG} г", fontSize = 12.sp, color = DietColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.ui.components.AppLogoBadge
import com.dietoptimizer.android.ui.components.DietCard
import com.dietoptimizer.android.ui.components.PrimaryGreenButton
import com.dietoptimizer.android.ui.components.StatusBannerCard
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@Composable
fun AuthScreen(
    uiState: DietUiState,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onClearError: () -> Unit
) {
    var isRegisterMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val displayError = localError ?: uiState.authError

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DietColors.AppBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogoBadge(size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = "Меню на тиждень",
                    style = MaterialTheme.typography.titleLarge,
                    color = DietColors.TextPrimary
                )
                Text(
                    text = "Харчування за планом і бюджетом",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DietColors.TextSecondary
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        Text(
            text = if (isRegisterMode) "Створіть акаунт" else "Вітаємо знову",
            style = MaterialTheme.typography.headlineLarge
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (isRegisterMode) {
                "Зареєструйтеся, щоб налаштувати КБЖВ, бюджет і отримати оптимізований кошик."
            } else {
                "Увійдіть, щоб переглянути ваш тижневий план харчування та список покупок."
            },
            style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(24.dp))

        // Mode segmented switcher
        DietCard(
            contentPadding = PaddingValues(4.dp),
            cornerRadius = 14.dp
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                val loginSelected = !isRegisterMode
                AuthTabChip(
                    text = "Увійти",
                    selected = loginSelected,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        isRegisterMode = false
                        localError = null
                        onClearError()
                    }
                )
                AuthTabChip(
                    text = "Зареєструватися",
                    selected = isRegisterMode,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        isRegisterMode = true
                        localError = null
                        onClearError()
                    }
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        if (!displayError.isNullOrBlank()) {
            StatusBannerCard(
                title = "Помилка",
                subtitle = displayError,
                icon = Icons.Rounded.ErrorOutline,
                backgroundColor = DietColors.ErrorBg,
                borderColor = DietColors.ErrorBorder,
                contentColor = DietColors.ErrorText
            )
            Spacer(Modifier.height(16.dp))
        }

        Text(
            text = "Електронна пошта",
            style = MaterialTheme.typography.labelLarge,
            color = DietColors.TextPrimary
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = email,
            onValueChange = {
                email = it
                localError = null
            },
            placeholder = { Text("example@kpi.ua", color = DietColors.TextSecondary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = DietColors.CardSurface,
                unfocusedContainerColor = DietColors.CardSurface,
                focusedBorderColor = DietColors.PrimaryGreen,
                unfocusedBorderColor = DietColors.CardBorder
            )
        )

        Spacer(Modifier.height(16.dp))

        Text(
            text = "Пароль",
            style = MaterialTheme.typography.labelLarge,
            color = DietColors.TextPrimary
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                localError = null
            },
            placeholder = {
                Text(
                    if (isRegisterMode) "Мін. 8 символів (літери та цифри)" else "Введіть пароль",
                    color = DietColors.TextSecondary
                )
            },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = DietColors.TextSecondary
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = DietColors.CardSurface,
                unfocusedContainerColor = DietColors.CardSurface,
                focusedBorderColor = DietColors.PrimaryGreen,
                unfocusedBorderColor = DietColors.CardBorder
            )
        )

        Spacer(Modifier.height(24.dp))

        PrimaryGreenButton(
            text = if (isRegisterMode) "Зареєструватися" else "Увійти",
            loading = uiState.isAuthLoading,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val trimmedEmail = email.trim()
                if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
                    localError = "Введіть коректну електронну пошту"
                    return@PrimaryGreenButton
                }
                if (isRegisterMode) {
                    val hasLetter = password.any { it.isLetter() }
                    val hasDigit = password.any { it.isDigit() }
                    if (password.length < 8 || !hasLetter || !hasDigit) {
                        localError = "Пароль має містити мінімум 8 символів, літери та цифри"
                        return@PrimaryGreenButton
                    }
                    onRegister(trimmedEmail, password)
                } else {
                    if (password.isBlank()) {
                        localError = "Введіть пароль"
                        return@PrimaryGreenButton
                    }
                    onLogin(trimmedEmail, password)
                }
            }
        )
    }
}

@Composable
private fun AuthTabChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.height(42.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) DietColors.SoftGreenBg else DietColors.CardSurface,
        onClick = onClick
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                color = if (selected) DietColors.PrimaryGreen else DietColors.TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp
            )
        }
    }
}

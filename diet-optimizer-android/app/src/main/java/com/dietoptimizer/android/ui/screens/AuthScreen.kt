package com.dietoptimizer.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dietoptimizer.android.ui.components.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietUiState

@Composable
fun AuthScreen(
    uiState: DietUiState,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onVerifyEmail: (String) -> Unit,
    onResendCode: () -> Unit,
    onCancelVerification: () -> Unit,
    onClearMessages: () -> Unit
) {
    var isRegisterMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var verificationCode by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }

    val pendingEmail = uiState.pendingVerificationEmail
    LaunchedEffect(pendingEmail) {
        if (pendingEmail != null) {
            verificationCode = ""
            localError = null
        }
    }

    // System Back on email verification step returns to login/register form instead of closing app
    BackHandler(enabled = pendingEmail != null && !uiState.isAuthLoading) {
        verificationCode = ""
        localError = null
        onCancelVerification()
    }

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

        if (pendingEmail != null) {
            // ==================== Step 2: 6-pill Email Verification ====================
            val lockoutSec = uiState.verificationLockoutSeconds
            val isLocked = lockoutSec > 0

            Text(
                text = "Підтвердження пошти",
                style = MaterialTheme.typography.headlineLarge
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Введіть 6-значний код підтвердження, надісланий на адресу:",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = pendingEmail,
                style = MaterialTheme.typography.titleMedium,
                color = DietColors.PrimaryGreen
            )

            Spacer(Modifier.height(20.dp))

            if (isLocked) {
                StatusBannerCard(
                    title = "Підтвердження тимчасово заблоковано",
                    subtitle = "Забагато невірних спроб. Спробуйте через ${formatLockoutMmSs(lockoutSec)}",
                    icon = Icons.Rounded.LockClock,
                    backgroundColor = DietColors.ErrorBg,
                    borderColor = DietColors.ErrorBorder,
                    contentColor = DietColors.ErrorText
                )
                Spacer(Modifier.height(14.dp))
            } else if (!uiState.authInfoMessage.isNullOrBlank()) {
                StatusBannerCard(
                    title = if (uiState.pendingCodeAlreadySent) {
                        "Код вже було надіслано раніше"
                    } else {
                        "Код надіслано"
                    },
                    subtitle = uiState.authInfoMessage,
                    icon = Icons.Rounded.MarkEmailRead,
                    backgroundColor = DietColors.SoftGreenBg,
                    borderColor = DietColors.SoftGreenBorder,
                    contentColor = DietColors.PrimaryGreen
                )
                Spacer(Modifier.height(14.dp))
            }

            if (!isLocked && !displayError.isNullOrBlank()) {
                StatusBannerCard(
                    title = "Помилка",
                    subtitle = displayError,
                    icon = Icons.Rounded.ErrorOutline,
                    backgroundColor = DietColors.ErrorBg,
                    borderColor = DietColors.ErrorBorder,
                    contentColor = DietColors.ErrorText
                )
                Spacer(Modifier.height(14.dp))
            }

            Text(
                text = "Код підтвердження (6 цифр)",
                style = MaterialTheme.typography.labelLarge,
                color = DietColors.TextPrimary
            )
            Spacer(Modifier.height(10.dp))

            OtpSixPillInput(
                code = verificationCode,
                enabled = !uiState.isAuthLoading && !isLocked,
                isError = !isLocked && !displayError.isNullOrBlank(),
                onCodeChange = { next ->
                    verificationCode = next
                    localError = null
                }
            )

            Spacer(Modifier.height(22.dp))

            PrimaryGreenButton(
                text = if (isLocked) {
                    "Зачекайте ${formatLockoutMmSs(lockoutSec)}"
                } else {
                    "Підтвердити"
                },
                enabled = verificationCode.length == 6 && !uiState.isAuthLoading && !isLocked,
                loading = uiState.isAuthLoading,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (verificationCode.length == 6) {
                        onVerifyEmail(verificationCode)
                    } else {
                        localError = "Введіть усі 6 цифр коду"
                    }
                }
            )

            Spacer(Modifier.height(12.dp))

            val cooldown = uiState.resendCooldownSeconds
            val canResend = cooldown == 0 && !isLocked && !uiState.isAuthLoading
            OutlinedDietButton(
                text = when {
                    isLocked -> "Повторна відправка через ${formatLockoutMmSs(lockoutSec)}"
                    cooldown > 0 -> "Надіслати повторно через ${cooldown}\u00A0с"
                    else -> "Надіслати код повторно"
                },
                enabled = canResend,
                borderColor = if (canResend) DietColors.PrimaryGreen else DietColors.CardBorder,
                textColor = if (canResend) DietColors.PrimaryGreen else DietColors.TextSecondary,
                modifier = Modifier.fillMaxWidth(),
                onClick = onResendCode
            )

            Spacer(Modifier.height(10.dp))

            TextButton(
                onClick = {
                    verificationCode = ""
                    localError = null
                    onCancelVerification()
                },
                enabled = !uiState.isAuthLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Змінити email / Назад",
                    color = DietColors.TextSecondary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
            }
        } else {
            // ==================== Step 1: Login / Register ====================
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

            // Mode segmented switcher (clears password & errors when switching tabs, preserves email)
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
                            if (isRegisterMode) {
                                isRegisterMode = false
                                password = ""
                                passwordVisible = false
                                localError = null
                                onClearMessages()
                            }
                        }
                    )
                    AuthTabChip(
                        text = "Зареєструватися",
                        selected = isRegisterMode,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!isRegisterMode) {
                                isRegisterMode = true
                                password = ""
                                passwordVisible = false
                                localError = null
                                onClearMessages()
                            }
                        }
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            if (!uiState.authInfoMessage.isNullOrBlank()) {
                StatusBannerCard(
                    title = "Повідомлення",
                    subtitle = uiState.authInfoMessage,
                    icon = Icons.Rounded.CheckCircle,
                    backgroundColor = DietColors.SoftGreenBg,
                    borderColor = DietColors.SoftGreenBorder,
                    contentColor = DietColors.PrimaryGreen
                )
                Spacer(Modifier.height(16.dp))
            }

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
                            imageVector = if (passwordVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = if (passwordVisible) "Сховати пароль" else "Показати пароль",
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

            if (isRegisterMode) {
                Spacer(Modifier.height(14.dp))
                val policyCaption = remember {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = DietColors.TextSecondary)) {
                            append("Реєструючись, ви погоджуєтесь з ")
                        }
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "privacy_policy",
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = DietColors.PrimaryGreen,
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = TextDecoration.Underline
                                    )
                                ),
                                linkInteractionListener = { showPrivacyPolicy = true }
                            )
                        ) {
                            append("Політикою конфіденційності")
                        }
                    }
                }
                Text(
                    text = policyCaption,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            }
        }
    }

    if (showPrivacyPolicy) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
    }
}

@Composable
private fun OtpSixPillInput(
    code: String,
    enabled: Boolean,
    isError: Boolean,
    onCodeChange: (String) -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    BasicTextField(
        value = code,
        onValueChange = { raw ->
            onCodeChange(raw.filter { it.isDigit() }.take(6))
        },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        cursorBrush = SolidColor(Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused },
        decorationBox = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(6) { index ->
                    val char = code.getOrNull(index)?.toString().orEmpty()
                    val isActive = enabled && isFocused && (
                        index == code.length || (code.length == 6 && index == 5)
                    )
                    val isFilled = char.isNotEmpty()
                    val borderColor = when {
                        !enabled -> DietColors.CardBorder
                        isError -> DietColors.ErrorText
                        isActive -> DietColors.PrimaryGreen
                        isFilled -> DietColors.PrimaryGreen.copy(alpha = 0.65f)
                        else -> DietColors.CardBorder
                    }
                    val borderWidth = if (isActive) 2.dp else 1.dp
                    val containerColor = when {
                        !enabled -> DietColors.PillGray
                        isActive -> DietColors.SoftGreenBg.copy(alpha = 0.35f)
                        else -> DietColors.CardSurface
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = containerColor,
                        border = BorderStroke(borderWidth, borderColor)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = char,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (enabled) DietColors.TextPrimary else DietColors.TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    )
}

private fun formatLockoutMmSs(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return String.format("%02d:%02d", mins, secs)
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
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp
            )
        }
    }
}

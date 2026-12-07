package com.dietoptimizer.android.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RestaurantMenu
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dietoptimizer.android.data.remote.PlanStatus
import com.dietoptimizer.android.ui.components.DietSnackbarHost
import com.dietoptimizer.android.ui.components.PlanGeneratingDialog
import com.dietoptimizer.android.ui.screens.*
import com.dietoptimizer.android.ui.theme.DietColors
import com.dietoptimizer.android.ui.viewmodel.DietViewModel

object Routes {
    const val AUTH = "auth"
    const val PROFILE_SETUP = "profile_setup"
    const val MENU = "menu"
    const val CART = "cart"
    const val SUMMARY = "summary"
    const val PROFILE = "profile"
    const val DISH_DETAIL = "dish_detail/{itemId}"

    fun dishDetail(itemId: Long) = "dish_detail/$itemId"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val MAIN_TABS = listOf(
    BottomTab(Routes.MENU, "Меню", Icons.Rounded.RestaurantMenu),
    BottomTab(Routes.CART, "Кошик", Icons.Rounded.ShoppingCart),
    BottomTab(Routes.SUMMARY, "Підсумок", Icons.Rounded.Assessment),
    BottomTab(Routes.PROFILE, "Профіль", Icons.Rounded.Person)
)

@Composable
fun AppNavHost(viewModel: DietViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val mainSnackbarHostState = remember { SnackbarHostState() }
    val profileSetupSnackbarHostState = remember { SnackbarHostState() }
    val dishDetailSnackbarHostState = remember { SnackbarHostState() }

    if (!uiState.isAuthInitialized) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DietColors.AppBackground),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = DietColors.PrimaryGreen)
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentRouteState by rememberUpdatedState(currentRoute)
    val showBottomBar = currentRoute in MAIN_TABS.map { it.route }
    var didAutoRedirectOnboarding by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.isLoggedIn) {
        if (!uiState.isLoggedIn) {
            didAutoRedirectOnboarding = false
        }
    }

    // If a logged-in user has no saved profile yet (e.g. cold start after registration), guide them to Step 1 of 2
    LaunchedEffect(uiState.isLoggedIn, uiState.hasLoadedInitialData, uiState.profile, currentRoute) {
        if (uiState.isLoggedIn
            && uiState.hasLoadedInitialData
            && uiState.profile == null
            && !didAutoRedirectOnboarding
            && currentRoute == Routes.MENU
        ) {
            didAutoRedirectOnboarding = true
            navController.navigate(Routes.PROFILE_SETUP) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(currentRoute) {
        if (currentRoute != Routes.DISH_DETAIL) {
            dishDetailSnackbarHostState.currentSnackbarData?.dismiss()
        }
        if (currentRoute != Routes.PROFILE_SETUP) {
            profileSetupSnackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(uiState.infoMessage, uiState.errorMessage, uiState.isLoggedIn) {
        val msg = uiState.infoMessage ?: uiState.errorMessage
        if (!msg.isNullOrBlank() && uiState.isLoggedIn) {
            val targetHost = when (currentRouteState) {
                Routes.PROFILE_SETUP -> profileSetupSnackbarHostState
                Routes.DISH_DETAIL -> dishDetailSnackbarHostState
                else -> mainSnackbarHostState
            }
            targetHost.currentSnackbarData?.dismiss()
            targetHost.showSnackbar(
                message = msg,
                duration = SnackbarDuration.Short
            )
            viewModel.clearMessages()
        }
    }

    LaunchedEffect(uiState.isAuthInitialized, uiState.isLoggedIn, currentRoute) {
        if (uiState.isAuthInitialized && !uiState.isLoggedIn) {
            mainSnackbarHostState.currentSnackbarData?.dismiss()
            profileSetupSnackbarHostState.currentSnackbarData?.dismiss()
            dishDetailSnackbarHostState.currentSnackbarData?.dismiss()
            val destRoute = currentRoute ?: navController.currentDestination?.route
            if (destRoute != null && destRoute != Routes.AUTH) {
                navController.navigate(Routes.AUTH) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    val startDestination = if (uiState.isLoggedIn) Routes.MENU else Routes.AUTH

    fun navigateToMainTab(route: String) {
        if (currentRoute == route) return
        navController.navigate(route) {
            popUpTo(navController.graph.id) {
                inclusive = false
            }
            launchSingleTop = true
        }
    }

    Scaffold(
        containerColor = DietColors.AppBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            if (showBottomBar) {
                DietSnackbarHost(hostState = mainSnackbarHostState)
            }
        },
        bottomBar = {
            if (showBottomBar) {
                Surface(
                    color = DietColors.CardSurface,
                    border = BorderStroke(1.dp, DietColors.CardBorder)
                ) {
                    NavigationBar(
                        containerColor = DietColors.CardSurface,
                        tonalElevation = 0.dp
                    ) {
                        MAIN_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToMainTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = DietColors.PrimaryGreen,
                                    selectedTextColor = DietColors.PrimaryGreen,
                                    indicatorColor = DietColors.SoftGreenBg,
                                    unselectedIconColor = DietColors.TextSecondary,
                                    unselectedTextColor = DietColors.TextSecondary
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            composable(Routes.AUTH) {
                AuthScreen(
                    uiState = uiState,
                    onLogin = { email, password ->
                        viewModel.login(email, password) { hasProfile ->
                            val target = if (hasProfile) Routes.MENU else Routes.PROFILE_SETUP
                            navController.navigate(target) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onGoogleLogin = { idToken ->
                        viewModel.loginWithGoogle(idToken) { hasProfile ->
                            val target = if (hasProfile) Routes.MENU else Routes.PROFILE_SETUP
                            navController.navigate(target) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onRegister = { email, password ->
                        viewModel.register(email, password)
                    },
                    onVerifyEmail = { code ->
                        viewModel.verifyEmail(code) { hasProfile ->
                            val target = if (hasProfile) Routes.MENU else Routes.PROFILE_SETUP
                            navController.navigate(target) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onResendCode = viewModel::resendVerificationCode,
                    onCancelVerification = viewModel::cancelVerification,
                    onClearMessages = viewModel::clearAuthMessages
                )
            }

            composable(Routes.PROFILE_SETUP) {
                val canPop = navController.previousBackStackEntry != null
                ProfileSetupScreen(
                    uiState = uiState,
                    snackbarHostState = profileSetupSnackbarHostState,
                    showBackButton = canPop,
                    onBack = { navController.popBackStack() },
                    onUpdateDraft = viewModel::updateProfileDraft,
                    onSubmitAndGenerate = {
                        viewModel.saveProfileAndGeneratePlan { status ->
                            val target = if (status == PlanStatus.FEASIBLE) Routes.MENU else Routes.SUMMARY
                            navController.navigate(target) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }

            composable(Routes.MENU) {
                MenuScreen(
                    uiState = uiState,
                    estimateRecipeCost = viewModel::estimateRecipeCostUah,
                    onSelectDay = viewModel::selectDay,
                    onSelectPlan = { planId, dayOfWeek ->
                        viewModel.openHistoryPlan(planId, dayOfWeek)
                    },
                    onOpenDishDetail = { item ->
                        navController.navigate(Routes.dishDetail(item.id))
                    },
                    onGenerateCurrentWeekPlan = {
                        viewModel.generatePlanForCurrentWeek { status ->
                            if (status == PlanStatus.INFEASIBLE) {
                                navigateToMainTab(Routes.SUMMARY)
                            }
                        }
                    },
                    onGoToProfileSetup = { navController.navigate(Routes.PROFILE_SETUP) },
                    onGoToSummary = { navigateToMainTab(Routes.SUMMARY) }
                )
            }

            composable(Routes.CART) {
                BackHandler { navigateToMainTab(Routes.MENU) }
                CartScreen(
                    uiState = uiState,
                    onRefreshPrices = viewModel::refreshCartPrices,
                    onCarryOverLeftovers = viewModel::carryOverLeftovers,
                    onGoToProfileSetup = { navController.navigate(Routes.PROFILE_SETUP) },
                    onGoToSummary = { navigateToMainTab(Routes.SUMMARY) },
                    onAcceptReplan = viewModel::acceptReplan,
                    onDeclineReplan = viewModel::declineReplan,
                    onReopenReplan = viewModel::reopenReplanProposal,
                    onSetPurchased = viewModel::setPlanPurchased
                )
            }

            composable(Routes.SUMMARY) {
                BackHandler { navigateToMainTab(Routes.MENU) }
                SummaryScreen(
                    uiState = uiState,
                    onEditParameters = { navController.navigate(Routes.PROFILE_SETUP) },
                    onOpenWarningDish = { item ->
                        navController.navigate(Routes.dishDetail(item.id))
                    },
                    onRetryGenerate = { viewModel.generatePlanForCurrentWeek() }
                )
            }

            composable(Routes.PROFILE) {
                BackHandler { navigateToMainTab(Routes.MENU) }
                ProfileTabScreen(
                    uiState = uiState,
                    onEditProfile = { navController.navigate(Routes.PROFILE_SETUP) },
                    onSavePantry = viewModel::savePantry,
                    onClearPantry = viewModel::clearPantry,
                    onDeleteAccount = { password, confirmationText, onSuccess ->
                        viewModel.deleteAccount(password, confirmationText) {
                            onSuccess()
                            navController.navigate(Routes.AUTH) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onClearDeleteAccountError = viewModel::clearDeleteAccountError,
                    onLogout = {
                        viewModel.logout {
                            navController.navigate(Routes.AUTH) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }

            composable(
                route = Routes.DISH_DETAIL,
                arguments = listOf(navArgument("itemId") { type = NavType.LongType })
            ) { entry ->
                val itemId = entry.arguments?.getLong("itemId") ?: -1L
                val activePlan = uiState.activePlan
                val item = activePlan?.items?.find { it.id == itemId }

                if (activePlan?.id != null && item != null) {
                    val recipeDetails = uiState.recipes.find { it.id == item.recipeId }
                    DishDetailScreen(
                        planId = activePlan.id,
                        planStartDate = activePlan.startDate,
                        item = item,
                        recipeDetails = recipeDetails,
                        uiState = uiState,
                        snackbarHostState = dishDetailSnackbarHostState,
                        estimateRecipeCost = viewModel::estimateRecipeCostUah,
                        onBack = { navController.popBackStack() },
                        onPreviewSwap = viewModel::previewMealSwap,
                        onConfirmSwap = { planId, id, newRecipeId ->
                            viewModel.confirmMealSwap(planId, id, newRecipeId) {
                                navController.popBackStack()
                            }
                        },
                        onClearPreview = viewModel::clearSwapPreview
                    )
                } else {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                }
            }
        }
    }

    if (uiState.isGeneratingPlan) {
        PlanGeneratingDialog()
    }

    uiState.purchasedReplaceQuestion?.let { question ->
        AlertDialog(
            onDismissRequest = viewModel::cancelReplacePurchasedPlan,
            containerColor = DietColors.CardSurface,
            title = { Text(question, style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "Новий план замінить меню й кошик, які ви вже купили. Позначку «Я купив(ла)» буде знято.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmReplacePurchasedPlan) {
                    Text("Замінити", color = DietColors.ErrorText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelReplacePurchasedPlan) {
                    Text("Залишити", color = DietColors.TextSecondary)
                }
            }
        )
    }
}

package com.dietoptimizer.android.ui.navigation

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
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.infoMessage, uiState.errorMessage) {
        val msg = uiState.infoMessage ?: uiState.errorMessage
        if (!msg.isNullOrBlank() && uiState.isLoggedIn) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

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
    val showBottomBar = currentRoute in MAIN_TABS.map { it.route }

    val startDestination = if (uiState.isLoggedIn) Routes.MENU else Routes.AUTH

    Scaffold(
        containerColor = DietColors.AppBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                                onClick = {
                                    if (!selected) {
                                        navController.navigate(tab.route) {
                                            popUpTo(Routes.MENU) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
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
                        viewModel.login(email, password) {
                            navController.navigate(Routes.MENU) {
                                popUpTo(Routes.AUTH) { inclusive = true }
                            }
                        }
                    },
                    onRegister = { email, password ->
                        viewModel.register(email, password) {
                            navController.navigate(Routes.PROFILE_SETUP) {
                                popUpTo(Routes.AUTH) { inclusive = true }
                            }
                        }
                    },
                    onClearError = { viewModel.clearMessages() }
                )
            }

            composable(Routes.PROFILE_SETUP) {
                val canPop = navController.previousBackStackEntry != null
                ProfileSetupScreen(
                    uiState = uiState,
                    showBackButton = canPop,
                    onBack = { navController.popBackStack() },
                    onUpdateDraft = viewModel::updateProfileDraft,
                    onSubmitAndGenerate = {
                        viewModel.saveProfileAndGeneratePlan { status ->
                            val target = if (status == PlanStatus.FEASIBLE) Routes.MENU else Routes.SUMMARY
                            navController.navigate(target) {
                                popUpTo(Routes.PROFILE_SETUP) { inclusive = true }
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
                    onOpenDishDetail = { item ->
                        navController.navigate(Routes.dishDetail(item.id))
                    },
                    onGoToProfileSetup = { navController.navigate(Routes.PROFILE_SETUP) },
                    onGoToSummary = {
                        navController.navigate(Routes.SUMMARY) {
                            popUpTo(Routes.MENU) { saveState = true }
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable(Routes.CART) {
                CartScreen(
                    uiState = uiState,
                    onRefreshPrices = viewModel::refreshCartPrices,
                    onGoToProfileSetup = { navController.navigate(Routes.PROFILE_SETUP) }
                )
            }

            composable(Routes.SUMMARY) {
                SummaryScreen(
                    uiState = uiState,
                    onEditParameters = { navController.navigate(Routes.PROFILE_SETUP) },
                    onOpenWarningDish = { item ->
                        navController.navigate(Routes.dishDetail(item.id))
                    }
                )
            }

            composable(Routes.PROFILE) {
                ProfileTabScreen(
                    uiState = uiState,
                    onEditProfile = { navController.navigate(Routes.PROFILE_SETUP) },
                    onSavePantry = viewModel::savePantry,
                    onOpenPlan = { planId ->
                        viewModel.openHistoryPlan(planId) {
                            navController.navigate(Routes.MENU) {
                                popUpTo(Routes.MENU) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onDeletePlan = viewModel::deleteHistoryPlan,
                    onLogout = {
                        viewModel.logout {
                            navController.navigate(Routes.AUTH) {
                                popUpTo(0) { inclusive = true }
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
                        item = item,
                        recipeDetails = recipeDetails,
                        uiState = uiState,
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
}

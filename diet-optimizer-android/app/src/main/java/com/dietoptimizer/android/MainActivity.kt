package com.dietoptimizer.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dietoptimizer.android.ui.navigation.AppNavHost
import com.dietoptimizer.android.ui.theme.DietOptimizerTheme
import com.dietoptimizer.android.ui.viewmodel.DietViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT
            )
        )

        val app = application as DietOptimizerApp
        val factory = DietViewModel.Factory(app.container.repository)

        setContent {
            DietOptimizerTheme {
                val dietViewModel: DietViewModel = viewModel(factory = factory)
                AppNavHost(viewModel = dietViewModel)
            }
        }
    }
}

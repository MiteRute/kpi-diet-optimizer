package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dietoptimizer.android.data.remote.InfeasibilityReportDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Бюджет замалий»: тексти кнопок не обрізаються на 360 dp ні при звичайному, ні при великому шрифті. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class BudgetTooSmallActionsLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val report = InfeasibilityReportDto(
        primaryReason = "Бюджет замалий",
        estimatedMinBudgetUah = 1612.0,
        userMaxBudgetUah = 1500.0,
        budgetTooSmall = true,
        cheapestWeekCostUah = 1612.4,
        suggestedBudgetUah = 1900.0,
        cheapestPlanId = 42L
    )

    @Test
    fun normalFont() = checkNoTruncation(fontScale = 1.0f)

    @Test
    fun largeFont() = checkNoTruncation(fontScale = 1.3f)

    @Test
    fun largestFont() = checkNoTruncation(fontScale = 2.0f)

    private fun checkNoTruncation(fontScale: Float) {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                // Ширина екрана 360 dp мінус поля екрана 18 dp з кожного боку, як у «Підсумку»
                Box(Modifier.width(360.dp).padding(horizontal = 18.dp)) {
                    BudgetTooSmallActions(report = report, isGenerating = false, onAcceptCheapest = {}, onRaiseBudget = {})
                }
            }
        }
        for (text in listOf("Взяти найдешевший тиждень", "612", "Збільшити бюджет до", "і скласти меню")) {
            val node = compose.onNodeWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNode()
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.single()
            val shown = layout.layoutInput.text.text
            // Увесь текст розкладено (без «…»), рядки не виходять за висоту
            assertFalse("«$shown» обрізано «…» при шрифті ×$fontScale", layout.isLineEllipsized(layout.lineCount - 1))
            assertEquals("«$shown» показано не повністю при шрифті ×$fontScale", shown.length, layout.getLineEnd(layout.lineCount - 1))
            assertFalse("«$shown» не вміщується по висоті при шрифті ×$fontScale", layout.didOverflowHeight)
            println("LAYOUT ×$fontScale «$shown»: ${layout.lineCount} рядк.")
        }
    }
}

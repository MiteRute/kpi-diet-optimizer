package com.dietoptimizer.android.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Плитки підсумку кошика на 360 dp: однакова висота, підпис і число одне під одним угорі (без порожнечі між
 * ними), підпис «Може зіпсуватися» в один рядок, числа не обрізані; звичайний і великий шрифт.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class CartTotalsTilesLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun normalFont() = check(fontScale = 1.0f)

    @Test
    fun largeFont() = check(fontScale = 1.3f)

    private fun check(fontScale: Float) {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                // Екран 360 dp: поля списку 18 dp і внутрішні поля темної картки 16 dp з кожного боку
                Box(Modifier.width(360.dp).padding(horizontal = 34.dp)) {
                    CartTotalsTiles(positions = 23, packages = 31, spoilGrams = 1452, spoilUah = 180)
                }
            }
        }
        compose.waitForIdle()
        val tiles = (0..2).map { compose.onNodeWithTag("cartTile$it").getUnclippedBoundsInRoot() }
        val heights = tiles.map { it.bottom - it.top }
        assertTrue("плитки різної висоти при ×$fontScale: $heights", heights.all { (it - heights[0]).value.let { d -> d > -0.5f && d < 0.5f } })

        for ((label, value) in listOf("Позицій" to "23", "Упаковок" to "31\u00A0шт", "Може зіпсуватися" to "1452\u00A0г")) {
            val labelBox = compose.onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val valueBox = compose.onNodeWithText(value, useUnmergedTree = true).getUnclippedBoundsInRoot()
            // Число одразу під підписом (відступ 4 dp), а не внизу плитки
            val gap = (valueBox.top - labelBox.bottom).value
            assertTrue("між «$label» і «$value» $gap dp при ×$fontScale", gap in 0f..6f)
            assertNoTruncation(label, fontScale)
            assertFalse("«$label» не вміщується при ×$fontScale", layoutOf(label).didOverflowWidth)
            assertNoTruncation(value, fontScale)
        }
        assertNoTruncation("180\u00A0₴", fontScale)
        val spoilLabel = layoutOf("Може зіпсуватися")
        assertEquals("«Може зіпсуватися» не в один рядок при ×$fontScale", 1, spoilLabel.lineCount)
        assertFalse("«Може зіпсуватися» не вміщується при ×$fontScale", spoilLabel.didOverflowWidth)
        println("TILES ×$fontScale висоти $heights, підпис ${spoilLabel.layoutInput.style.fontSize}")
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.single()
    }

    private fun assertNoTruncation(text: String, fontScale: Float) {
        val layout = layoutOf(text)
        assertFalse("«$text» обрізано «…» при ×$fontScale", layout.isLineEllipsized(layout.lineCount - 1))
        assertEquals("«$text» показано не повністю при ×$fontScale", text.length, layout.getLineEnd(layout.lineCount - 1))
    }
}

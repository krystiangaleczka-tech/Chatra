package app.chatra.core.designsystem.component

import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.background.forAppearance
import app.chatra.core.designsystem.glass.GlassLens
import app.chatra.core.designsystem.theme.AppearanceTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSurfaceTest {
    @Test fun glassOnlyInItsOwnThemeAndNeverInAccessibilityModes() {
        for (dark in listOf(false, true)) {
            val tokens = AppearanceTokens(dark = dark)
            val style = GlassStyles.Control
            assertEquals(GlassLens.Clear, style.resolve(tokens, matte = false).lens)
            assertNull(style.resolve(tokens, matte = true).lens)
            assertNull(style.resolve(tokens.copy(matte = true), matte = false).lens)
            assertNull(style.resolve(tokens.copy(contrast = true), matte = false).lens)
            for (name in listOf("Mist", "Graphite", "Contrast", "Forest", "Amber")) {
                assertNull(style.resolve(tokens.copy(composition = name), matte = false).lens)
            }
        }
    }

    @Test fun sheetScattersMoreLightThanControlsAndRetainsStrongerTint() {
        val tokens = AppearanceTokens()
        val sheet = GlassStyles.Sheet.resolve(tokens, matte = false)
        val dock = GlassStyles.Dock.resolve(tokens, matte = false)
        assertTrue(requireNotNull(sheet.lens).blur > requireNotNull(dock.lens).blur)
        assertTrue(sheet.to.alpha > dock.to.alpha)
        val decision = GlassStyles.Decision.resolve(tokens, matte = false)
        assertTrue(decision.from.red > decision.from.blue)
    }

    @Test fun darkGlassKeepsDimmedLightsButContrastUsesSolidBackground() {
        val dark = AppearanceTokens(dark = true)
        val background = Backgrounds.Inbox.forAppearance(dark)
        assertEquals(dark.background, background.base)
        assertEquals(Backgrounds.Inbox.layers.size, background.layers.size)
        assertTrue(background.layers.all { it.color.alpha in 0.1f..0.4f })
        assertTrue(Backgrounds.Inbox.forAppearance(dark.copy(contrast = true)).layers.isEmpty())
    }

    @Test fun dragUsesTabCentersAndClampsBothEndsInEitherDirection() {
        assertEquals(0f, tabAt(-30f, 300, 3, rtl = false), 0f)
        assertEquals(1f, tabAt(150f, 300, 3, rtl = false), 0f)
        assertEquals(2f, tabAt(330f, 300, 3, rtl = false), 0f)
        assertEquals(2f, tabAt(50f, 300, 3, rtl = true), 0f)
        assertEquals(.5f, tabAt(100f, 200, 2, rtl = true), 0f)
        assertEquals(0f, tabAt(250f, 300, 3, rtl = true), 0f)
    }
}

package app.chatra.core.designsystem.glass

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiquidLensTest {
    @Test fun scalesPanelAndAsymmetricCornersInsideBlurMargin() {
        val bubble = RoundRect(
            0f, 0f, 420f, 96f, CornerRadius(40f), CornerRadius(40f), CornerRadius(40f), CornerRadius(12f),
        )
        val geometry = requireNotNull(lensGeometry(bubble, depthPx = 14f, margin = 54f, scale = .5f))
        assertEquals(7f, geometry.depth, 0f)
        assertEquals(
            RoundRect(27f, 27f, 237f, 75f, CornerRadius(20f), CornerRadius(20f), CornerRadius(20f), CornerRadius(6f)),
            geometry.bounds,
        )
    }

    @Test fun limitsRefractionToHalfTheShortSideAndSkipsCollapsedPanels() {
        val chip = RoundRect(0f, 0f, 32f, 12f)
        assertEquals(6f, requireNotNull(lensGeometry(chip, 14f, 4f, 1f)).depth, 0f)
        assertNull(lensGeometry(chip, 0f, 4f, 1f))
        assertNull(lensGeometry(RoundRect.Zero, 14f, 4f, 1f))
    }

    @Test fun smallControlsDoNotAllocateFullSizeLayersOnDenseDisplays() {
        assertEquals(1f, lensScale(5f, 1f), 0f)
        assertEquals(.5f, lensScale(12.5f, 2.5f), 0f)
        assertEquals(.25f, lensScale(90f, 5f), 0f)
        assertEquals(downsample(48f), lensScale(48f, 3f), 0f)
    }
}

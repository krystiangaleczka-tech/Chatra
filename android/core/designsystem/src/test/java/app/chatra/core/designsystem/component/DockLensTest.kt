package app.chatra.core.designsystem.component

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockLensTest {
    // Dock 300 × 62 (gęstość 1) z zapasem 12: pole 324 × 86, trzy zakładki 96 × 54, krok 98.
    private val field = DockGeometry(324f, 86f, 12f, 3, 1f)

    @Test
    fun tabsFollowTheDockLayout() {
        assertEquals(96f, field.slotWidth, 1e-4f)
        assertEquals(54f, field.slotHeight, 1e-4f)
        assertEquals(listOf(64f, 162f, 260f), (0..2).map { field.centerX(it.toFloat()) })
        // Pigułka spoczynkowa to dawne tło wybranej zakładki.
        assertEquals(Rect(114f, 16f, 210f, 70f), field.pill(1f))
    }

    @Test
    fun touchMapsToTheTabUnderTheFinger() {
        val dock = DockGeometry(300f, 62f, 0f, 3, 1f)
        assertEquals(0f, dock.slotAt(52f), 1e-4f)
        assertEquals(1f, dock.slotAt(150f), 1e-4f)
        assertEquals(2f, dock.slotAt(248f), 1e-4f)
        assertEquals(.5f, dock.slotAt(101f), 1e-4f)
        // Poza skrajnymi zakładkami soczewka nie wyjeżdża.
        assertEquals(0f, dock.slotAt(0f), 1e-4f)
        assertEquals(2f, dock.slotAt(299f), 1e-4f)
    }

    @Test
    fun liftedLensGrowsBeyondTheDockAndStretchesInMotion() {
        assertTrue(field.lens(1f, 0f, 0f).bounds.isEmpty)
        val still = field.lens(1f, 0f, 1f)
        // 18 szerzej, 14 wyżej: wystaje 3 ponad i pod dock (12…74 w polu).
        assertEquals(Rect(105f, 9f, 219f, 77f), still.bounds)
        assertEquals(0f, still.trail, 0f)
        val moving = field.lens(1f, .5f, 1f)
        assertEquals(49f, moving.trail, 1e-4f)
        assertEquals(68f * (1f - .1f * 49f / 114f), moving.bounds.height, 1e-3f)
        // Ślad najwyżej 0,6 szerokości soczewki.
        assertEquals(114f * .6f, field.lens(1f, 3f, 1f).trail, 1e-3f)
    }
}

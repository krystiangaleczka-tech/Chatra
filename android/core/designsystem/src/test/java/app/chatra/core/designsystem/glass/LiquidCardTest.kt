package app.chatra.core.designsystem.glass

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class LiquidCardTest {
    @Test
    fun defaultSlidersGiveTheUserInfoCardOfTheDemo() {
        val light = LiquidCard.of(LiquidGlass(), dark = false, pointer = null)
        assertEquals(100f, light.displacementScale, 1e-4f)
        assertEquals(.5f, light.blurAmount, 1e-6f)
        assertEquals(140f, light.saturation, 0f)
        assertEquals(2f, light.aberrationIntensity, 1e-5f)
        assertEquals(false, light.overLight)
        // Ciemny motyw: Over Light.
        assertEquals(true, LiquidCard.of(LiquidGlass(), dark = true, pointer = null).overLight)
    }

    @Test
    fun blurAndChannelScalesFollowTheLibrary() {
        // blur((overLight ? 12 : 4) + blurAmount · 32 px)
        assertEquals(20f, LiquidCard().blurDp, 1e-5f)
        assertEquals(28f, LiquidCard(overLight = true).blurDp, 1e-5f)
        // feDisplacementMap: −s, s·(−1 − a·0,05), s·(−1 − a·0,1); Over Light: s · 0,5.
        fun check(expected: List<Float>, actual: Triple<Float, Float, Float>) =
            expected.zip(actual.toList()).forEach { (e, a) -> assertEquals(e, a, 1e-3f) }
        check(listOf(-100f, -110f, -120f), LiquidCard().channelScales())
        check(listOf(-50f, -55f, -60f), LiquidCard(overLight = true).channelScales())
    }

    @Test
    fun polarMapCoversTheBoxCentred() {
        // xMidYMid slice: wysoka karta skaluje mapę do wysokości i przycina ją po bokach.
        val (origin, scale) = sliceMapping(Size(1000f, 2560f), 256, 256)
        assertEquals(10f, scale, 0f)
        assertEquals(Offset(-780f, 0f), origin)
    }

    @Test
    fun rimGradientFollowsTheFingerLikeTheMouseOffset() {
        assertEquals(CardRim(135f, .33f, .66f, 0f), cardRim(Offset.Zero))
        val rim = cardRim(Offset(50f, -50f))
        assertEquals(195f, rim.angle, 1e-4f)
        assertEquals(.18f, rim.first, 1e-6f)
        assertEquals(.46f, rim.second, 1e-6f)
        // Przystanki zostają w 10–90 %.
        assertEquals(.10f, cardRim(Offset(0f, -100f)).first, 1e-6f)
        assertEquals(.90f, cardRim(Offset(0f, 100f)).second, 1e-6f)
    }
}

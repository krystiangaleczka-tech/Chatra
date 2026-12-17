package app.chatra.core.designsystem.glass

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class LiquidCardTest {
    @Test
    fun defaultSlidersGiveTheUserInfoCardOfTheDemo() {
        val card = LiquidCard.of(LiquidGlass(), dark = false, pointer = null)
        assertEquals(100f, card.displacementScale, 1e-4f)
        assertEquals(.5f, card.blurAmount, 1e-6f)
        assertEquals(140f, card.saturation, 0f)
        assertEquals(2f, card.aberrationIntensity, 1e-5f)
        assertEquals(0f, card.shade, 0f)
        // Karta polar dema bez Over Light, także w ciemnym motywie; tam przyciemniona czernią 30 %.
        assertEquals(false, card.overLight)
        val dark = LiquidCard.of(LiquidGlass(), dark = true, pointer = null)
        assertEquals(false, dark.overLight)
        assertEquals(.3f, dark.shade, 0f)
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

    @Test
    fun textShadowIsTheCssTextShadowOfTheCard() {
        // 0 2px 12px rgba(0,0,0,.4) przy gęstości 2,625: σ = 6 dp = 15,75 px, promień Skia = (σ − 0,5) / 0,57735.
        val shadow = cardTextShadow(2.625f)
        assertEquals(.4f, shadow.color.alpha, 1e-2f)
        assertEquals(0f, shadow.color.red, 0f)
        assertEquals(Offset(0f, 5.25f), shadow.offset)
        assertEquals(26.414f, shadow.blurRadius, 1e-2f)
    }
}

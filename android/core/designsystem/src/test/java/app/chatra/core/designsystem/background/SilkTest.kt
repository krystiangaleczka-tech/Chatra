package app.chatra.core.designsystem.background

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class SilkTest {
    @Test
    fun wallpaperCoversTheScreenCentredLikeTheLauncher() {
        // Ekran 1080 × 2400: wyższy względem tapety, więc skala z wysokości i równe przycięcie boków.
        val (offset, size) = silkPlacement(Size(1080f, 2400f), IntSize(Silk.WIDTH, Silk.HEIGHT))
        assertEquals(IntSize(1108, 2400), size)
        assertEquals(IntOffset(-14, 0), offset)
        // Pasek 208 × 760 w podglądzie Liquid Glass: też wyższy, przycięte boki (−71,5 zaokrąglone w górę).
        val (stripOffset, strip) = silkPlacement(Size(208f, 760f), IntSize(Silk.WIDTH, Silk.HEIGHT))
        assertEquals(IntSize(351, 760), strip)
        assertEquals(IntOffset(-71, 0), stripOffset)
        // Ekran szerszy niż tapeta (tablet w poziomie): skala z szerokości, przycięta góra i dół.
        val (wideOffset, wide) = silkPlacement(Size(2560f, 1600f), IntSize(Silk.WIDTH, Silk.HEIGHT))
        assertEquals(IntSize(2560, 5547), wide)
        assertEquals(IntOffset(0, -1973), wideOffset)
    }
}

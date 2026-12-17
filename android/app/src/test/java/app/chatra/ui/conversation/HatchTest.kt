package app.chatra.ui.conversation

import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HatchTest {
    // Pasek 53 dp przy gęstości 2: + 0…106, pole 140…520, Wyślij 866…972.
    private fun hatch() = Hatch(listOf(true, false, false, false), done = false).apply {
        field = Rect(140f, 0f, 520f, 106f)
        buttons[0] = Rect(0f, 0f, 106f, 106f)
        buttons[3] = Rect(866f, 0f, 972f, 106f)
    }

    private fun assertRect(expected: Rect, actual: Rect) {
        listOf(expected.left to actual.left, expected.top to actual.top, expected.right to actual.right, expected.bottom to actual.bottom)
            .forEach { (e, a) -> assertEquals(e, a, 1e-2f) }
    }

    @Test
    fun beforeStartThereIsNoDrop() {
        assertTrue(hatch().drop(3).bounds.isEmpty)
    }

    @Test
    fun dropLeavesTheFieldEdgeWithATrailBehind() = runBlocking {
        val h = hatch()
        h.snap(3, .5f, .2f)
        // Kotwica 520 − 0,6 · 53; w połowie drogi promień 53 · (0,3 + 0,7 · 0,65), ślad przycięty do 2,4 promienia.
        val drop = h.drop(3)
        assertRect(Rect(663.585f, 12.985f, 743.615f, 93.015f), drop.bounds)
        assertEquals(-96.036f, drop.trail, 1e-2f)
    }

    @Test
    fun finishedDropIsTheButtonItself() = runBlocking {
        val h = hatch()
        h.snap(0, 1f, 1f)
        val drop = h.drop(0)
        assertRect(Rect(0f, 0f, 106f, 106f), drop.bounds)
        assertEquals(0f, drop.trail, 0f)
    }
}

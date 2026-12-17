package app.chatra.ui

import android.app.KeyguardManager
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.ChatraApplication
import app.chatra.MainActivity
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.model.LiquidGlassPrefs
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class LiquidGlassUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    /**
     * Przełącznik, suwak, tryb prosty i reset zapisują się w ustawieniach wyglądu, a skrzynka i rozmowa
     * rysują się z włączonym szkłem (kompilacja shaderów AGSL następuje przy pierwszym rysowaniu).
     */
    @Test fun liquidGlassSettingsPersistAndScreensRender() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse("Unlock A15 before appearance UI regression", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val store = (context.applicationContext as ChatraApplication).container(false).appearance
        val original = store.value.value
        fun liquid() = store.value.value.liquid
        try {
            runBlocking { store.update { it.copy(liquid = LiquidGlassPrefs()) } }
            launch("S09") {
                if (!liquidGlassSupported()) {
                    compose.onNodeWithText("Wymaga Androida 13 lub nowszego").performScrollTo().assertExists()
                    return@launch
                }
                compose.onNodeWithContentDescription("Liquid Glass (test)").performScrollTo().assertIsOff().performClick()
                compose.waitUntil(5_000) { liquid().enabled }
                compose.onNodeWithContentDescription("Krycie szkła").performScrollTo().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "36%"))
                val preview = compose.onNodeWithContentDescription("Podgląd szkła").performScrollTo()
                preview.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Tapeta z liniami"))
                preview.performClick()
                preview.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Szachownica"))
                preview.performTouchInput { swipeRight(centerLeft.x, centerRight.x, 400) }
                compose.onNodeWithContentDescription("Załamanie światła").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
                compose.waitUntil(5_000) { liquid().refraction == .5f }
                compose.onNodeWithText("Przywróć ustawienia szkła").performScrollTo().performClick()
                compose.waitUntil(5_000) { liquid().refraction == LiquidGlassPrefs().refraction }
                compose.onNodeWithContentDescription("Proste szkło").performScrollTo().performClick()
                compose.waitUntil(5_000) { liquid().simple }
                // Jak w launcherze: proste szkło chowa załamanie, rozmycie, rozszczepienie i ich reset.
                compose.onNodeWithContentDescription("Załamanie światła").assertDoesNotExist()
                compose.onNodeWithText("Przywróć ustawienia szkła").assertDoesNotExist()
                compose.onNodeWithContentDescription("Krycie szkła").assertExists()
                compose.runOnIdle { assertEquals(LiquidGlassPrefs(enabled = true, simple = true), liquid()) }
            }
            if (!liquidGlassSupported()) return
            runBlocking { store.update { it.copy(liquid = LiquidGlassPrefs(enabled = true)) } }
            launch("S02") {
                // Sam nacisk (bez ruchu i bez puszczenia) unosi szkło pola wyszukiwania: rozciąga je pod palcem,
                // a po anulowaniu wraca. Zegar testu trzeba przesunąć, żeby ruszyły sprężyny.
                val field = compose.onNodeWithText("Szukaj kontaktu", substring = true)
                val label = compose.onNodeWithText("Szukaj kontaktu", substring = true, useUnmergedTree = true)
                val rest = label.fetchSemanticsNode().boundsInRoot.width
                field.performTouchInput { down(center) }
                compose.mainClock.advanceTimeBy(700)
                compose.waitForIdle()
                val pressed = label.fetchSemanticsNode().boundsInRoot.width
                assertTrue("Szkło nie zareagowało na nacisk: $rest → $pressed", pressed > rest * 1.004f)
                field.performTouchInput { cancel() }
                compose.mainClock.advanceTimeBy(700)
                compose.waitForIdle()
                val released = label.fetchSemanticsNode().boundsInRoot.width
                assertTrue("Szkło nie wróciło po anulowaniu: $rest → $released", abs(released - rest) < 1f)
            }
            launch("S03") { compose.onNodeWithContentDescription("Szczegóły rozmowy").assertExists() }
        } finally { runBlocking { store.update { original } } }
    }

    private fun launch(screen: String, block: () -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", screen).putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use { compose.waitForIdle(); block() }
    }
}

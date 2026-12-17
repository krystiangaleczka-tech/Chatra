package app.chatra.ui

import android.app.KeyguardManager
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.ChatraApplication
import app.chatra.MainActivity
import app.chatra.core.model.AppearanceOverride
import app.chatra.core.model.ConversationAccent
import app.chatra.core.testing.Fixture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class ThreadAppearanceUiTest {
    // Reguła v2 kolejkuje rekompozycję, gdy DataStore kończy zapis na wątku I/O.
    // Dzięki temu Compose zamyka okno wyboru na głównym wątku.
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun themeControlsPreviewRecreationAndResetAffectOnlyTheSelectedConversation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse("Unlock A15 before appearance UI regression", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val container = (context.applicationContext as ChatraApplication).container(false)
        val store = requireNotNull(container.conversationAppearance)
        val original = store.value.value
        val other = AppearanceOverride(accent = ConversationAccent.Forest)
        try {
            runBlocking { store.update { it + (Fixture.Ids.Mama.value to other) } }
            val intent = Intent(context, MainActivity::class.java).putExtra("screen", "S03").putExtra("frame", false)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
                compose.onNodeWithText("Wygląd tej rozmowy").performScrollTo().performClick()
                compose.onNodeWithText("Wygląd rozmowy").assertExists()
                compose.onNodeWithContentDescription("Podgląd rozmowy w wybranym wyglądzie").assertExists()
                choose("Akcent · ", "Śliwkowy")
                choose("Tło · ", "Różowe")
                choose("Dymki · ", "Łagodny prostokąt")
                scenario.recreate()
                waitFor("Akcent · Śliwkowy")
                compose.onNodeWithText("Tło · Różowe").performScrollTo().assertHeightIsAtLeast(48.dp)
                compose.onNodeWithText("Dymki · Łagodny prostokąt").performScrollTo().assertHeightIsAtLeast(48.dp)
                compose.onNodeWithText("Przywróć wygląd globalny tej rozmowy").performScrollTo().performClick()
                waitFor("Akcent · z ustawień globalnych")
                compose.runOnIdle {
                    assertFalse(store.value.value.containsKey(Fixture.Ids.Ola.value))
                    assertEquals(other, store.value.value[Fixture.Ids.Mama.value])
                }
            }
        } finally { runBlocking { store.update { original } } }
    }

    private fun choose(prefix: String, option: String) {
        compose.onNodeWithText(prefix, substring = true).performScrollTo().performClick()
        compose.onNodeWithText(option).performClick()
        waitFor(prefix + option)
    }
    private fun waitFor(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().size == 1 }
    }
}

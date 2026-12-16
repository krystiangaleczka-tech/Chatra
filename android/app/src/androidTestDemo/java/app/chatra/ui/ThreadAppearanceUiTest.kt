package app.chatra.ui

import android.app.KeyguardManager
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
                choose("Akcent rozmowy", "Śliwkowy")
                choose("Tło rozmowy", "Różowe")
                choose("Dymki rozmowy", "Łagodny prostokąt")
                scenario.recreate()
                waitSelected("Akcent rozmowy", "Śliwkowy")
                compose.onNode(option("Tło rozmowy", "Różowe")).performScrollTo().assertIsSelected().assertHeightIsAtLeast(48.dp)
                compose.onNode(option("Dymki rozmowy", "Łagodny prostokąt")).performScrollTo().assertIsSelected().assertHeightIsAtLeast(48.dp)
                compose.onNodeWithText("Przywróć wygląd globalny tej rozmowy").performScrollTo().performClick()
                waitSelected("Akcent rozmowy", "Globalny")
                compose.runOnIdle {
                    assertFalse(store.value.value.containsKey(Fixture.Ids.Ola.value))
                    assertEquals(other, store.value.value[Fixture.Ids.Mama.value])
                }
            }
        } finally { runBlocking { store.update { original } } }
    }

    /** Opcja (próbka albo kafelek) w grupie wyboru o podanym opisie. */
    private fun option(group: String, label: String) = hasText(label) and hasAnyAncestor(hasContentDescription(group))
    private fun choose(group: String, label: String) {
        compose.onNode(option(group, label)).performScrollTo().performClick()
        waitSelected(group, label)
    }
    private fun waitSelected(group: String, label: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(option(group, label) and isSelected()).fetchSemanticsNodes().size == 1 }
    }
}

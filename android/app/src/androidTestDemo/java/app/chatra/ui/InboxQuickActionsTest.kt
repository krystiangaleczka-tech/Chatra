package app.chatra.ui

import android.app.KeyguardManager
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** CH069–CH070 na fixture demo: gest, menu i akcja czytnika prowadzą do tego samego stanu. */
@RunWith(AndroidJUnit4::class)
class InboxQuickActionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun draggingGlassFilterAndTappingItsLabelChangeTheSameSelection() = inbox(reference = true) {
        compose.onNodeWithText("Wszystkie").assertIsSelected()
        compose.onNodeWithContentDescription("Filtr rozmów").performTouchInput {
            swipeRight(startX = width * .25f, endX = width * .75f)
        }
        compose.onNodeWithText("Nieprzeczytane · ", substring = true).assertIsSelected()
        compose.onNodeWithText("Wszystkie").performClick().assertIsSelected()
    }

    @Test
    fun swipeMenuAndScreenReaderActionReachTheSameReadState() = inbox {
        val before = unreadFilter()
        row("Paczka24").performScrollTo().performTouchInput { swipeRight(startX = left + 80f, endX = right - 20f) }
        compose.waitUntil(3_000) { unreadFilter() == before - 1 }
        compose.onNodeWithText("Oznaczono jako przeczytane").assertExists()

        // Menu długiego przytrzymania przywraca stan sprzed gestu.
        row("Paczka24").performTouchInput { longClick() }
        compose.onNodeWithText("Oznacz jako nieprzeczytane").performClick()
        compose.waitUntil(3_000) { unreadFilter() == before }

        // Ta sama akcja przez TalkBack (custom action) i cofnięcie z paska.
        invokeCustomAction(row("Paczka24"), "Oznacz jako przeczytane")
        compose.waitUntil(3_000) { unreadFilter() == before - 1 }
        compose.onNodeWithText("Cofnij").performClick()
        compose.waitUntil(3_000) { unreadFilter() == before }
    }

    @Test
    fun swipeLeftPinsAndUndoRestoresWithoutDestructiveActions() = inbox {
        // Na małym ekranie emulatora CI dolne wiersze leżą pod paskiem kart: gest na widocznym wierszu.
        row("Tomek Wiśniewski").performScrollTo().performTouchInput { swipeLeft(startX = right - 80f, endX = left + 20f) }
        compose.onNodeWithText("Przypięto rozmowę").assertExists()
        compose.onNodeWithText("Cofnij").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("Przypięto rozmowę").fetchSemanticsNodes().isEmpty() }
        // Kosz i blokada są tylko w menu i zawsze z potwierdzeniem.
        row("Tomek Wiśniewski").performScrollTo().performTouchInput { longClick() }
        compose.onNodeWithText("Przenieś do kosza…").performClick()
        compose.onNodeWithText("Przenieść dotychczasowe wiadomości do kosza", substring = true).assertExists()
        compose.onAllNodesWithText("Anuluj").fetchSemanticsNodes().let { assertEquals(1, it.size) }
        compose.onNodeWithText("Anuluj").performClick()
        row("Tomek Wiśniewski").assertExists()
    }

    @Test
    fun openingConversationAnchorsOnFirstUnread() = inbox {
        row("Mama").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("2 nieprzeczytane").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Kupiłam bilety na sobotę.").assertExists()
    }

    private fun row(title: String): SemanticsNodeInteraction = compose.onNodeWithText(title, substring = true)

    private fun unreadFilter(): Int = compose.onAllNodesWithText("Nieprzeczytane · ", substring = true).fetchSemanticsNodes()
        .firstNotNullOf { node -> node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString("")?.substringAfter("· ")?.trim()?.toIntOrNull() }

    private fun invokeCustomAction(node: SemanticsNodeInteraction, label: String) {
        val action = node.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
    }

    private fun inbox(reference: Boolean = false, block: () -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse("Unlock the QA device before running the UI regression", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", "S02").putExtra("frame", reference)
        ActivityScenario.launch<MainActivity>(intent).use { compose.waitForIdle(); block() }
    }
}

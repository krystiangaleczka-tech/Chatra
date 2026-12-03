package app.chatra.ui

import android.content.Intent
import android.app.KeyguardManager
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.os.ParcelFileDescriptor
import app.chatra.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.junit.Assume.assumeFalse

@RunWith(AndroidJUnit4::class)
class ConversationDetailsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun largeFontsKeepCounterFiltersAndActionsReadable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = shell("settings get system font_scale").trim()
        require(original == "null" || original.toFloatOrNull() != null)
        try {
            shell("settings put system font_scale 1.3")
            compose.waitUntil(5_000) { context.resources.configuration.fontScale >= 1.29f }
            withScreen("S04") { compose.onNodeWithText("Zaplanuj").assertWidthIsAtLeast(100.dp) }
            shell("settings put system font_scale 2.0")
            compose.waitUntil(5_000) { context.resources.configuration.fontScale >= 1.99f }
            withScreen("S03") {
                val height = compose.onNodeWithContentDescription("Licznik SMS:", substring = true).fetchSemanticsNode().boundsInRoot.height
                assertTrue("The SMS counter must leave room for history", height <= 80 * context.resources.displayMetrics.density)
            }
            withScreen("S02") {
                compose.onNodeWithText("Nieprzeczytane", substring = true).assertHeightIsAtLeast(48.dp)
            }
            withScreen("S06") {
                compose.onNodeWithText("Wyślij teraz").performScrollTo().assertHeightIsAtLeast(48.dp)
            }
        } finally {
            shell(if (original == "null") "settings delete system font_scale" else "settings put system font_scale $original")
        }
    }

    @Test
    fun rapidHardwareTypingKeepsConversationText() {
        withScreen("S03") {
            typeRapidly("Wiadomość SMS do Ola Nowak", "CH065_szkic_QA".repeat(8))
        }
    }

    @Test
    fun rapidHardwareTypingKeepsNewMessageTextAndRecipient() {
        withScreen("S08") {
            typeRapidly("Treść wiadomości", "AB12_cd34_EF56")
            typeRapidly("Dodaj odbiorcę", "600100200")
            compose.onNodeWithText("Dodaj numer").performClick()
            compose.onNodeWithContentDescription("Dodaj odbiorcę")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        }
    }

    private fun typeRapidly(description: String, text: String) {
        val field = compose.onNodeWithContentDescription(description)
        field.performTextReplacement("")
        field.performClick()
        shell("input text $text")
        field.assertTextEquals(text)
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun withScreen(screen: String, action: () -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse("Unlock the QA device before running the UI regression", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", screen).putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use { action() }
    }

    @Test
    fun detailsRetainDraftAndExposeNotificationState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse("Unlock the QA device before running the UI regression", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", "S03").putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.onNodeWithContentDescription("Wiadomość SMS do Ola Nowak").performTextReplacement("CH065 szkic testowy")
            compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
            compose.onNodeWithText("Szczegóły rozmowy").assertExists()
            compose.onNodeWithText("Wycisz").performScrollTo().performClick()
            compose.onNodeWithText("Wycisz na godzinę").performClick()
            compose.onNodeWithText("Powiadomienia wyciszone").assertExists()
            compose.onNodeWithText("Zmień wyciszenie").performScrollTo().performClick()
            compose.onNodeWithText("Włącz powiadomienia").performClick()
            compose.onNodeWithContentDescription("Wróć do wiadomości").performClick()
            compose.onNodeWithContentDescription("Wiadomość SMS do Ola Nowak").assertTextEquals("CH065 szkic testowy")
        }
    }
}

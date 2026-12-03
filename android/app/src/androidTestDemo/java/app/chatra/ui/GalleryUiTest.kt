package app.chatra.ui

import android.app.KeyguardManager
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.ChatraApplication
import app.chatra.MainActivity
import app.chatra.core.model.AttachmentId
import app.chatra.core.model.AttachmentSummary
import app.chatra.ui.conversation.AttachmentCollage
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class GalleryUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun fastSidewaysFlickWithDriftDownStaysInPreview() {
        withActivity {
            compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
            compose.onNodeWithText("Wspólne media").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Zdjęcia · 4").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithContentDescription("Zdjęcie 2").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("2 z 4").fetchSemanticsNodes().size == 1 }
            // Szybki rzut w lewo, który przy okazji schodzi trochę w dół: ma przewinąć zdjęcie, nie zamykać podglądu.
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).performTouchInput {
                swipe(androidx.compose.ui.geometry.Offset(width * 0.75f, center.y), androidx.compose.ui.geometry.Offset(width * 0.2f, center.y + height * 0.08f), durationMillis = 90)
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("3 z 4").fetchSemanticsNodes().size == 1 }
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).assertExists()
        }
    }

    @Test fun swipeDownFromCarouselClosesPreview() {
        withActivity {
            compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
            compose.onNodeWithText("Wspólne media").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Zdjęcia · 4").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithContentDescription("Zdjęcie 1").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("1 z 4").fetchSemanticsNodes().size == 1 }
            // Skos: przesunięcie w bok z jednoczesnym ściągnięciem w dół zamyka podgląd (gest „żywy” w obu osiach).
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).performTouchInput {
                swipe(center, androidx.compose.ui.geometry.Offset(center.x - width * 0.25f, center.y + height * 0.45f), durationMillis = 300)
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("1 z 4").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("Zdjęcia · 4").assertExists()
        }
    }

    @Test fun galleryPreviewRotationAndSourceUseTheNormalConversationEntry() {
        withActivity { scenario ->
            compose.onNodeWithContentDescription("Szczegóły rozmowy").performClick()
            compose.onNodeWithText("Wspólne media").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Zdjęcia · 4").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithContentDescription("Zdjęcie 1").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("1 z 4").fetchSemanticsNodes().size == 1 }
            // Karuzela: przesunięcie w lewo pokazuje następne zdjęcie tej rozmowy.
            compose.onNodeWithContentDescription("Zdjęcie 1 z 4").performTouchInput { swipeLeft() }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("2 z 4").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithContentDescription("Zdjęcie 2 z 4").assertExists()
            scenario.recreate()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("2 z 4").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithContentDescription("Zdjęcie 2 z 4").assertExists()
            // Przesunięcie w górę powiększa, w dół wraca do karuzeli, kolejne w dół zamyka podgląd.
            val carousel = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
            carousel.performTouchInput { swipeUp() }
            compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Powiększone" }
            carousel.performTouchInput { swipeDown() }
            compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Karuzela" }
            // Dotknięcie zdjęcia też powiększa, kolejne dotknięcie zmniejsza.
            carousel.performTouchInput { click(center) }
            compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Powiększone" }
            carousel.performTouchInput { click(center) }
            compose.waitUntil(5_000) { carousel.fetchSemanticsNode().config[SemanticsProperties.StateDescription] == "Karuzela" }
            compose.onNodeWithContentDescription("Pokaż w rozmowie").performClick()
            compose.onNodeWithContentDescription("Wiadomość SMS do Ola Nowak").assertExists()
            compose.onNodeWithText("4 zdjęcia · oryginał").assertExists()
        }
    }

    @Test fun collageOneTwoThreeFourAndSixFilesOpenTheirOwnIds() {
        withActivity { scenario ->
            val attachments = mutableStateOf(emptyList<AttachmentSummary>())
            var selected: AttachmentId? = null
            scenario.onActivity { activity ->
                val container = (activity.application as ChatraApplication).container(false)
                activity.setContent {
                    CompositionLocalProvider(LocalContainer provides container) {
                        Column { AttachmentCollage(attachments.value, { selected = it }) }
                    }
                }
            }
            for (count in listOf(1, 2, 3, 4, 6)) {
                compose.runOnIdle {
                    attachments.value = List(count) { i -> AttachmentSummary(AttachmentId("collage-$count-$i"), "image/jpeg", "Zdjęcie ${i + 1}") }
                }
                for (index in 0 until minOf(count, 4)) {
                    val tile = compose.onNodeWithContentDescription("załącznik ${index + 1} z $count", substring = true)
                    tile.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
                    compose.runOnIdle { assertEquals(attachments.value[index].id, selected) }
                }
                if (count == 6) compose.onNodeWithText("+2").assertExists()
            }
        }
    }

    @Test fun missingSourceKeepsLatestMessagesUnreadUntilExplicitNavigation() {
        withActivity { scenario ->
            val shown = java.util.concurrent.atomic.AtomicInteger()
            scenario.onActivity { activity ->
                val original = (activity.application as ChatraApplication).container(false)
                val repository = object : app.chatra.core.model.ConversationRepository by original.conversations {
                    override suspend fun markShown(id: app.chatra.core.model.ConversationId, refs: Set<app.chatra.core.model.MessageRef>) {
                        shown.incrementAndGet()
                    }
                }
                val container = object : app.chatra.di.AppContainer by original { override val conversations = repository }
                val missing = app.chatra.core.model.MessageRef.Provider(app.chatra.core.model.ProviderRef(app.chatra.core.model.ProviderTransport.SMS, 999999))
                val navigator = app.chatra.navigation.Navigator(initialStack = listOf(app.chatra.navigation.Route.Inbox,
                    app.chatra.navigation.Route.Conversation(app.chatra.core.testing.Fixture.Ids.Mama, missing)))
                activity.setContent { ProvideChrome(false) { ChatraApp(container, navigator, {}) } }
            }
            compose.onNodeWithText("Wiadomość źródłowa jest niedostępna. Mogła zostać usunięta.").assertExists()
            compose.runOnIdle { assertEquals(0, shown.get()) }
            compose.onNodeWithText("Pokaż najnowsze").performClick()
            compose.waitUntil(5_000) { shown.get() > 0 }
        }
    }

    private fun withActivity(action: (ActivityScenario<MainActivity>) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeFalse("Unlock A15 to run the gallery UI regression", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        val intent = Intent(context, MainActivity::class.java).putExtra("screen", "S03").putExtra("frame", false)
        ActivityScenario.launch<MainActivity>(intent).use(action)
    }
}

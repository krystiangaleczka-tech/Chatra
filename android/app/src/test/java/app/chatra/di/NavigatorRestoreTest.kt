package app.chatra.di

import androidx.compose.runtime.saveable.SaverScope
import app.chatra.core.model.ConversationId
import app.chatra.core.model.MessageRef
import app.chatra.core.model.ProviderRef
import app.chatra.core.model.ProviderTransport
import app.chatra.navigation.Navigator
import app.chatra.navigation.Route
import app.chatra.navigation.Tab
import org.junit.Assert.*
import org.junit.Test

class NavigatorRestoreTest {
    @Test
    fun detailsAndScopedSearchRestoreWithoutReplacingConversationAnchor() {
        val id = ConversationId("thread|with\nseparator")
        val anchor = MessageRef.Provider(ProviderRef(ProviderTransport.MMS, 42))
        val conversation = Route.Conversation(id, anchor)
        val nav = Navigator(initialStack = listOf(Route.Inbox, conversation))
        nav.push(Route.ConversationDetails(id))
        nav.push(Route.Gallery(id))
        nav.push(Route.MediaPreview(id, app.chatra.core.model.AttachmentId("part|with\nseparator")))
        nav.push(Route.Search(conversation = id))
        val scope = object : SaverScope { override fun canBeSaved(value: Any) = true }
        val saved = with(Navigator.Saver) { scope.save(nav) }!!
        val restored = Navigator.Saver.restore(saved)!!
        assertEquals(nav.stack, restored.stack)
        assertEquals(Tab.Conversations, restored.tab)
        assertTrue(restored.back())
        assertEquals(Route.MediaPreview(id, app.chatra.core.model.AttachmentId("part|with\nseparator")), restored.screen)
        assertTrue(restored.back())
        assertEquals(Route.Gallery(id), restored.screen)
        assertTrue(restored.back())
        assertEquals(Route.ConversationDetails(id), restored.screen)
        assertTrue(restored.back())
        assertEquals(conversation, restored.screen)
    }
}

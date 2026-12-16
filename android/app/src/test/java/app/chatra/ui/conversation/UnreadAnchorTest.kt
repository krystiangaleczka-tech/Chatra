package app.chatra.ui.conversation

import app.chatra.core.model.ConversationId
import app.chatra.core.model.Direction
import app.chatra.core.model.Message
import app.chatra.core.model.MessageRef
import app.chatra.core.model.ProviderRef
import app.chatra.core.model.ProviderTransport
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class UnreadAnchorTest {
    private val thread = ConversationId("t")
    private fun message(id: Long, read: Boolean, direction: Direction = Direction.Incoming) = Message(
        MessageRef.Provider(ProviderRef(ProviderTransport.entries.first(), id)), thread, direction, null, "m$id",
        Instant.ofEpochSecond(1_000 + id), read,
    )

    @Test fun noUnreadOpensOnNewest() {
        assertEquals(UnreadAnchor.None, unreadAnchor(listOf(message(1, true), message(2, true)), 0, hasOlder = true, pagesLoaded = 0))
        // Flaga bez licznika rozmowy (np. niespójny provider) nie przesuwa widoku.
        assertEquals(UnreadAnchor.None, unreadAnchor(listOf(message(1, false)), 0, hasOlder = true, pagesLoaded = 0))
    }

    @Test fun anchorsOnOldestUnreadIncomingAndIgnoresOutgoing() {
        val messages = listOf(message(1, true), message(2, false), message(3, false, Direction.Outgoing), message(4, false))
        assertEquals(UnreadAnchor.At(messages[1].ref, 2), unreadAnchor(messages, 2, hasOlder = true, pagesLoaded = 0))
    }

    @Test fun loadsOlderPagesUntilCounterIsCoveredOrLimitReached() {
        val loaded = listOf(message(10, false), message(11, false))
        assertEquals(UnreadAnchor.LoadOlder, unreadAnchor(loaded, 5, hasOlder = true, pagesLoaded = 0))
        assertEquals(UnreadAnchor.At(loaded[0].ref, 2), unreadAnchor(loaded, 5, hasOlder = false, pagesLoaded = 3))
        assertEquals(UnreadAnchor.At(loaded[0].ref, 2), unreadAnchor(loaded, 5, hasOlder = true, pagesLoaded = MaxUnreadPages))
    }

    @Test fun manualUnreadAnchorsOnLatestIncomingWithoutLoadingOlderPages() {
        val loaded = listOf(message(1, true), message(2, true), message(3, true, Direction.Outgoing))
        assertEquals(UnreadAnchor.At(loaded[1].ref, 1), unreadAnchor(loaded, 1, hasOlder = true, pagesLoaded = 0, marked = true))
        // Bez przychodzących nie ma nad czym postawić separatora.
        assertEquals(UnreadAnchor.None, unreadAnchor(listOf(message(3, true, Direction.Outgoing)), 1, hasOlder = false, pagesLoaded = 0, marked = true))
    }

    @Test fun manualUnreadKeepsRealUnreadMessagesFirst() {
        val loaded = listOf(message(1, true), message(2, false), message(3, true))
        assertEquals(UnreadAnchor.At(loaded[1].ref, 1), unreadAnchor(loaded, 1, hasOlder = true, pagesLoaded = 0, marked = true))
        // Licznik większy niż 1 oznacza prawdziwe starsze nieprzeczytane, więc dociąganie zostaje.
        assertEquals(UnreadAnchor.LoadOlder, unreadAnchor(listOf(message(5, true)), 3, hasOlder = true, pagesLoaded = 0, marked = true))
    }

    @Test fun polishPluralsForUnreadCount() {
        assertEquals("1 nieprzeczytana", unreadLabel(1))
        assertEquals("3 nieprzeczytane", unreadLabel(3))
        assertEquals("5 nieprzeczytanych", unreadLabel(5))
        assertEquals("12 nieprzeczytanych", unreadLabel(12))
        assertEquals("22 nieprzeczytane", unreadLabel(22))
    }
}

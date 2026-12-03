package app.chatra.ui.inbox

import app.chatra.core.model.Address
import app.chatra.core.model.Clock
import app.chatra.core.model.ConversationId
import app.chatra.core.model.ConversationRepository
import app.chatra.core.model.ConversationSummary
import app.chatra.core.model.Message
import app.chatra.core.model.NotificationPrefs
import app.chatra.core.model.Participant
import app.chatra.di.MemoryOrganizationPreview
import app.chatra.di.PreferenceStore
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxActionsTest {
    private val now = Instant.parse("2026-12-03T10:00:00Z")
    private val id = ConversationId("thread-1")
    private val ola = Participant(Address("+48600100200"), "Ola")

    private fun summary(unread: Int = 2, pinned: Boolean = false) = ConversationSummary(
        id, listOf(ola), "Ola", now, ConversationSummary.Preview.Text("Cześć"), unread, pinned,
    )

    private class Repo(initial: ConversationSummary) : ConversationRepository {
        val rows = MutableStateFlow(mapOf(initial.id to initial))
        val calls = mutableListOf<String>()
        override fun inbox(): Flow<List<ConversationSummary>> = rows.map { it.values.toList() }
        override fun conversation(id: ConversationId): Flow<ConversationSummary?> = rows.map { it[id] }
        override fun messages(id: ConversationId): Flow<List<Message>> = MutableStateFlow(emptyList())
        override suspend fun markRead(id: ConversationId) { calls += "read"; change(id) { it.copy(unreadCount = 0) } }
        override suspend fun markUnread(id: ConversationId) { calls += "unread"; change(id) { it.copy(unreadCount = maxOf(1, it.unreadCount)) } }
        override suspend fun setPinned(id: ConversationId, pinned: Boolean) { calls += "pin=$pinned"; change(id) { it.copy(pinned = pinned) } }
        override suspend fun moveToTrash(id: ConversationId) { calls += "trash"; change(id) { it.copy(trashed = true) } }
        override suspend fun conversationFor(recipients: List<Address>) = error("unused")
        private fun change(id: ConversationId, f: (ConversationSummary) -> ConversationSummary) { rows.value = rows.value + (id to f(rows.value.getValue(id))) }
        fun row(id: ConversationId) = rows.value.getValue(id)
    }

    private class Prefs : PreferenceStore<NotificationPrefs> {
        override val value = MutableStateFlow(NotificationPrefs())
        override suspend fun update(transform: (NotificationPrefs) -> NotificationPrefs) { value.value = transform(value.value) }
    }

    private val clock = object : Clock {
        override fun now() = now
        override fun zone(): ZoneId = ZoneId.of("Europe/Warsaw")
        override fun elapsedRealtimeMillis() = 0L
    }

    @Test fun eachSwipeDirectionHasOneReversibleNonDestructiveAction() {
        assertEquals(InboxAction.ToggleRead, swipeAction(SwipeDirection.StartToEnd))
        assertEquals(InboxAction.TogglePin, swipeAction(SwipeDirection.EndToStart))
        SwipeDirection.entries.map(::swipeAction).forEach { assertFalse("$it nie może wymagać potwierdzenia", it.needsConfirmation()) }
        assertTrue(InboxAction.Trash.needsConfirmation())
        assertTrue(InboxAction.Block.needsConfirmation())
    }

    @Test fun everySwipeActionIsAlsoAvailableInMenu() {
        val menu = menuActions(summary(), muted = false, blocked = false, canBlock = true)
        SwipeDirection.entries.map(::swipeAction).forEach { assertTrue(it in menu) }
        assertEquals(listOf(InboxAction.ToggleRead, InboxAction.TogglePin, InboxAction.Mute, InboxAction.Block, InboxAction.Trash, InboxAction.Details), menu)
        assertFalse(InboxAction.Block in menuActions(summary(), muted = true, blocked = false, canBlock = false))
        assertTrue(InboxAction.Unmute in menuActions(summary(), muted = true, blocked = false, canBlock = false))
    }

    @Test fun toggleReadAndPinUndoRestoreThePreviousState() = runBlocking {
        val repo = Repo(summary(unread = 2, pinned = false))
        val performer = InboxActionPerformer(repo, Prefs(), MemoryOrganizationPreview(true), clock)

        val read = performer.perform(InboxAction.ToggleRead, repo.row(id))!!
        assertFalse(repo.row(id).isUnread)
        read.undo!!.invoke()
        assertTrue(repo.row(id).isUnread)

        val pin = performer.perform(InboxAction.TogglePin, repo.row(id))!!
        assertTrue(repo.row(id).pinned)
        assertEquals("Przypięto rozmowę", pin.message)
        pin.undo!!.invoke()
        assertFalse(repo.row(id).pinned)
        assertEquals(listOf("read", "unread", "pin=true", "pin=false"), repo.calls)
    }

    @Test fun muteForAnHourAndUndoRemovesTheOverride() = runBlocking {
        val prefs = Prefs()
        val performer = InboxActionPerformer(Repo(summary()), prefs, MemoryOrganizationPreview(true), clock)
        val result = performer.perform(InboxAction.Mute, summary(), MuteDuration.Hour)!!
        assertEquals(now.toEpochMilli() + 3_600_000, prefs.value.value.mutedUntil[id.value])
        assertTrue(performer.isMuted(summary()))
        result.undo!!.invoke()
        assertNull(prefs.value.value.mutedUntil[id.value])

        prefs.update { it.copy(mutedUntil = mapOf(id.value to Long.MAX_VALUE)) }
        val unmute = performer.perform(InboxAction.Unmute, summary())!!
        assertFalse(performer.isMuted(summary()))
        unmute.undo!!.invoke()
        assertEquals(Long.MAX_VALUE, prefs.value.value.mutedUntil[id.value])
    }

    @Test fun blockUndoRemovesOnlyNewlyBlockedParticipants() = runBlocking {
        val other = Participant(Address("600 300 400"), "Tomek")
        val group = summary().copy(participants = listOf(ola, other))
        val organization = MemoryOrganizationPreview(true)
        organization.block(other.address)
        val performer = InboxActionPerformer(Repo(group), Prefs(), organization, clock)
        assertFalse(performer.isBlocked(group))

        val result = performer.perform(InboxAction.Block, group)!!
        assertTrue(performer.isBlocked(group))
        result.undo!!.invoke()
        assertEquals(listOf("+48600300400"), organization.blocked.value.map { it.id })
    }

    @Test fun trashHasNoUndoPromiseAndKeepsRowInRepository() = runBlocking {
        val repo = Repo(summary())
        val result = InboxActionPerformer(repo, Prefs(), MemoryOrganizationPreview(true), clock).perform(InboxAction.Trash, summary())!!
        assertNull(result.undo)
        assertTrue(repo.row(id).trashed)
        assertNull(InboxActionPerformer(repo, Prefs(), MemoryOrganizationPreview(true), clock).perform(InboxAction.Details, summary()))
    }

}

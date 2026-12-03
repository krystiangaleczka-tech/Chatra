package app.chatra.local

import app.chatra.core.model.Address
import app.chatra.core.model.AttachmentId
import app.chatra.core.model.AttachmentSummary
import app.chatra.core.model.ConversationId
import app.chatra.core.model.Direction
import app.chatra.core.model.Message
import app.chatra.core.model.MessageRef
import app.chatra.core.model.Participant
import app.chatra.core.model.ProviderRef
import app.chatra.core.model.ProviderTransport
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationExportTest {
    private val now = Instant.parse("2026-12-03T12:00:00Z")
    private val zone = ZoneId.of("Europe/Warsaw")
    private val thread = ConversationId("t")
    private val ola = Participant(Address("+48600100200"), "Ola")
    private val stranger = Participant(Address("+48600999888"))

    private fun message(id: Long, daysAgo: Long, body: String, direction: Direction = Direction.Incoming, sender: Address? = ola.address) = Message(
        MessageRef.Provider(ProviderRef(ProviderTransport.SMS, id)), thread, direction, if (direction == Direction.Incoming) sender else null, body,
        now.minus(Duration.ofDays(daysAgo)), true,
    )

    @Test fun rangesSelectOnlyRequestedMessagesInChronologicalOrder() {
        val messages = (0L until 150L).map { message(it, 149 - it, "m$it") }.shuffled()
        assertEquals(100, selectRange(messages, ExportRange.Recent, now).size)
        assertEquals("m149", selectRange(messages, ExportRange.Recent, now).last().body)
        assertEquals(31, selectRange(messages, ExportRange.Month, now).size)
        assertEquals(150, selectRange(messages, ExportRange.All, now).size)
        assertTrue(rangeCovered(messages, ExportRange.Recent, now))
        assertTrue(rangeCovered(messages, ExportRange.Month, now))
        assertFalse(rangeCovered(messages, ExportRange.All, now))
        assertFalse(rangeCovered(messages.take(10).map { it.copy(timestamp = now) }, ExportRange.Month, now))
    }

    @Test fun numbersAreHiddenUnlessExplicitlyIncluded() {
        val messages = listOf(
            message(1, 1, "Cześć"),
            message(2, 1, "Hej", Direction.Outgoing),
            message(3, 0, "Kto to?", sender = stranger.address),
        ).map { it.copy(attachments = if (it.body == "Hej") listOf(AttachmentSummary(AttachmentId("a"), "image/jpeg", "x")) else emptyList()) }
        val hidden = exportText("+48600999888", listOf(ola, stranger), messages, ExportRange.All, includeNumbers = false, now, zone)
        assertFalse("+48600100200" in hidden)
        assertFalse("+48600999888" in hidden)
        assertTrue("Rozmowa: Rozmowa" in hidden)
        assertTrue("· Ola: Cześć" in hidden)
        assertTrue("· Ja: Hej [zdjęcie]" in hidden)
        assertTrue("· Uczestnik 1: Kto to?" in hidden)
        assertTrue("Numery telefonów: ukryte" in hidden)

        val shown = exportText("Grupa", listOf(ola, stranger), messages, ExportRange.All, includeNumbers = true, now, zone)
        assertTrue("· Ola (+48600100200): Cześć" in shown)
        assertTrue("· +48600999888: Kto to?" in shown)
        assertTrue("Zakres: Cała rozmowa (3 wiadomości)" in shown)
    }

    @Test fun multilineBodiesStayInsideTheirEntry() {
        val text = exportText("Ola", listOf(ola), listOf(message(1, 0, "a\nb")), ExportRange.All, false, now, zone)
        assertTrue("Ola: a\n    b" in text)
    }

    @Test fun shortcutIdDoesNotContainConversationId() {
        val id = ConversationId("8f4b0b8e-5d2e-4c1e-9a43-0c3f7d1b2e6a")
        val shortcut = ConversationShortcuts.shortcutId(id)
        assertFalse(id.value in shortcut)
        assertEquals(shortcut, ConversationShortcuts.shortcutId(id))
        assertEquals("conversation-".length + 32, shortcut.length)
    }
}

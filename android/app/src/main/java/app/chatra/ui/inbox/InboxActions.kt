package app.chatra.ui.inbox

import app.chatra.core.model.Clock
import app.chatra.core.model.ConversationRepository
import app.chatra.core.model.ConversationSummary
import app.chatra.core.model.NotificationPrefs
import app.chatra.core.model.recipientKey
import app.chatra.di.OrganizationPreview
import app.chatra.di.PreferenceStore

/**
 * CH069. Szybkie działania skrzynki. Gest, menu długiego przytrzymania i akcja czytnika ekranu
 * wywołują tę samą funkcję, więc prowadzą do identycznego stanu.
 *
 * Mapowanie gestów (jedna akcja na kierunek, obie odwracalne):
 * - od początku do końca wiersza (w prawo w LTR): przeczytane / nieprzeczytane,
 * - od końca do początku (w lewo w LTR): przypnij / odepnij.
 * Działania destrukcyjne (blokada, kosz) są wyłącznie w menu i zawsze wymagają potwierdzenia.
 */
enum class InboxAction { ToggleRead, TogglePin, Mute, Unmute, Block, Unblock, Trash, Details }

enum class SwipeDirection { StartToEnd, EndToStart }

fun swipeAction(direction: SwipeDirection): InboxAction = when (direction) {
    SwipeDirection.StartToEnd -> InboxAction.ToggleRead
    SwipeDirection.EndToStart -> InboxAction.TogglePin
}

/** Opcje menu w stałej kolejności; [blocked] dotyczy wszystkich uczestników rozmowy. */
fun menuActions(row: ConversationSummary, muted: Boolean, blocked: Boolean, canBlock: Boolean): List<InboxAction> = buildList {
    add(InboxAction.ToggleRead)
    add(InboxAction.TogglePin)
    add(if (muted) InboxAction.Unmute else InboxAction.Mute)
    if (canBlock && row.participants.isNotEmpty()) add(if (blocked) InboxAction.Unblock else InboxAction.Block)
    add(InboxAction.Trash)
    add(InboxAction.Details)
}

fun actionLabel(action: InboxAction, row: ConversationSummary): String = when (action) {
    InboxAction.ToggleRead -> if (row.isUnread) "Oznacz jako przeczytane" else "Oznacz jako nieprzeczytane"
    InboxAction.TogglePin -> if (row.pinned) "Odepnij" else "Przypnij"
    InboxAction.Mute -> "Wycisz…"
    InboxAction.Unmute -> "Włącz powiadomienia"
    InboxAction.Block -> "Zablokuj lokalnie…"
    InboxAction.Unblock -> "Odblokuj"
    InboxAction.Trash -> "Przenieś do kosza…"
    InboxAction.Details -> "Szczegóły rozmowy"
}

/** Działanie wymaga drugiego kroku (wybór czasu albo potwierdzenie) zanim cokolwiek się zmieni. */
fun InboxAction.needsConfirmation(): Boolean = this == InboxAction.Mute || this == InboxAction.Block || this == InboxAction.Trash

enum class MuteDuration(val label: String, val millis: Long?) {
    Hour("Wycisz na godzinę", 3_600_000),
    EightHours("Wycisz na 8 godzin", 28_800_000),
    Forever("Wycisz do odwołania", null),
}

/** Wynik wykonanego działania: komunikat dla paska i opcjonalne cofnięcie. */
class ActionResult(val message: String, val undo: (suspend () -> Unit)?)

class InboxActionPerformer(
    private val conversations: ConversationRepository,
    private val notifications: PreferenceStore<NotificationPrefs>,
    private val organization: OrganizationPreview,
    private val clock: Clock,
    private val onTrashed: (app.chatra.core.model.ConversationId) -> Unit = {},
) {
    fun isMuted(row: ConversationSummary): Boolean = notifications.value.value.muted(row.id.value, clock.now().toEpochMilli())

    fun isBlocked(row: ConversationSummary): Boolean {
        val keys = organization.blocked.value.map { it.id }.toSet()
        val people = row.participants.map { recipientKey(it.address.raw) }
        return row.blocked || people.isNotEmpty() && people.all { it in keys }
    }

    suspend fun perform(action: InboxAction, row: ConversationSummary, mute: MuteDuration = MuteDuration.Forever): ActionResult? = when (action) {
        InboxAction.ToggleRead -> if (row.isUnread) {
            conversations.markRead(row.id)
            ActionResult("Oznaczono jako przeczytane") { conversations.markUnread(row.id) }
        } else {
            conversations.markUnread(row.id)
            ActionResult("Oznaczono jako nieprzeczytane") { conversations.markRead(row.id) }
        }
        InboxAction.TogglePin -> {
            val pinned = row.pinned
            conversations.setPinned(row.id, !pinned)
            ActionResult(if (pinned) "Odpięto rozmowę" else "Przypięto rozmowę") { conversations.setPinned(row.id, pinned) }
        }
        InboxAction.Mute -> {
            val previous = notifications.value.value.mutedUntil[row.id.value]
            val until = mute.millis?.let { clock.now().toEpochMilli() + it } ?: Long.MAX_VALUE
            notifications.update { it.copy(mutedUntil = it.mutedUntil + (row.id.value to until)) }
            ActionResult(if (mute.millis == null) "Wyciszono do odwołania" else "Wyciszono rozmowę") { restoreMute(row, previous) }
        }
        InboxAction.Unmute -> {
            val previous = notifications.value.value.mutedUntil[row.id.value]
            notifications.update { it.copy(mutedUntil = it.mutedUntil - row.id.value) }
            ActionResult("Powiadomienia włączone") { restoreMute(row, previous) }
        }
        InboxAction.Block -> {
            val people = row.participants.map { it.address }.distinctBy { recipientKey(it.raw) }
            val already = organization.blocked.value.map { it.id }.toSet()
            val added = people.filter { recipientKey(it.raw) !in already }
            added.forEach { organization.block(it) }
            ActionResult("Zablokowano lokalnie. Historia pozostaje.") { added.forEach { organization.unblock(recipientKey(it.raw)) } }
        }
        InboxAction.Unblock -> {
            val keys = row.participants.map { recipientKey(it.address.raw) }.distinct()
            val removed = organization.blocked.value.filter { it.id in keys }
            removed.forEach { organization.unblock(it.id) }
            val addresses = row.participants.filter { p -> removed.any { it.id == recipientKey(p.address.raw) } }.map { it.address }
            ActionResult("Odblokowano") { addresses.forEach { organization.block(it) } }
        }
        InboxAction.Trash -> {
            conversations.moveToTrash(row.id)
            onTrashed(row.id)
            // Kosz jest odwracalny przez 30 dni w Ustawieniach; pasek nie obiecuje cofnięcia, którego nie ma w kontrakcie.
            ActionResult("Przeniesiono do kosza na 30 dni. Przywrócisz w Ustawieniach.", null)
        }
        InboxAction.Details -> null
    }

    private suspend fun restoreMute(row: ConversationSummary, previous: Long?) {
        notifications.update { prefs ->
            prefs.copy(mutedUntil = if (previous == null) prefs.mutedUntil - row.id.value else prefs.mutedUntil + (row.id.value to previous))
        }
    }
}

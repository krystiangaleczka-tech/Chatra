package app.chatra.ui.conversation

import app.chatra.core.model.Direction
import app.chatra.core.model.Message
import app.chatra.core.model.MessageRef

/**
 * CH070. Gdzie otworzyć rozmowę: na najstarszej nieprzeczytanej wiadomości przychodzącej.
 * Migawka powstaje raz przy otwarciu, więc oznaczanie pokazanych wiadomości nie przesuwa separatora.
 */
sealed interface UnreadAnchor {
    /** Brak nieprzeczytanych: zwykłe otwarcie na najnowszych. */
    data object None : UnreadAnchor
    /** Wczytana część historii ma mniej nieprzeczytanych niż licznik rozmowy; potrzebna starsza strona. */
    data object LoadOlder : UnreadAnchor
    data class At(val ref: MessageRef, val count: Int) : UnreadAnchor
}

/** Górna granica dociągania stron, żeby uszkodzony licznik providera nie wczytywał całej historii. */
const val MaxUnreadPages = 20

fun unreadAnchor(messages: List<Message>, expectedUnread: Int, hasOlder: Boolean, pagesLoaded: Int): UnreadAnchor {
    // Licznik rozmowy (ten sam co plakietka skrzynki) decyduje; pojedyncze flagi bez licznika nie przesuwają widoku.
    if (expectedUnread <= 0) return UnreadAnchor.None
    val unread = messages.filter { it.direction == Direction.Incoming && !it.read }
    if (unread.size < expectedUnread && hasOlder && pagesLoaded < MaxUnreadPages) return UnreadAnchor.LoadOlder
    val first = unread.minByOrNull { it.timestamp } ?: return UnreadAnchor.None
    return UnreadAnchor.At(first.ref, unread.size)
}

fun unreadLabel(count: Int): String = when {
    count == 1 -> "1 nieprzeczytana"
    count % 10 in 2..4 && count % 100 !in 12..14 -> "$count nieprzeczytane"
    else -> "$count nieprzeczytanych"
}

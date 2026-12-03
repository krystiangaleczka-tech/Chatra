package app.chatra.local

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.chatra.MainActivity
import app.chatra.R
import app.chatra.core.model.ConversationId
import java.security.MessageDigest

/** Wewnętrzne wejście do rozmowy: powiadomienia i skróty niosą tylko losowy identyfikator wątku. */
object ConversationLinks {
    const val ACTION_OPEN_CONVERSATION = "app.chatra.action.OPEN_CONVERSATION"
    const val EXTRA_CONVERSATION_ID = "app.chatra.extra.CONVERSATION_ID"
}

/**
 * CH071. Skrót rozmowy na ekranie głównym. Identyfikator skrótu to skrót SHA-256 identyfikatora
 * rozmowy; etykieta pochodzi wyłącznie z wyboru użytkownika (nazwa rozmowy albo neutralna).
 */
class ConversationShortcuts(private val context: Context) {
    val supported: Boolean get() = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    fun request(id: ConversationId, label: String): Boolean {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ConversationLinks.ACTION_OPEN_CONVERSATION)
            .putExtra(ConversationLinks.EXTRA_CONVERSATION_ID, id.value)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val clean = label.trim().ifEmpty { NeutralLabel }
        val info = ShortcutInfoCompat.Builder(context, shortcutId(id))
            .setShortLabel(clean.take(25))
            .setLongLabel(clean.take(60))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()
        // Skrót wyłączony po koszu wraca do użytku, gdy użytkownik świadomie doda go ponownie.
        runCatching { ShortcutManagerCompat.enableShortcuts(context, listOf(info)) }
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }

    /** Po przeniesieniu do kosza skrót przestaje prowadzić do rozmowy i pokazuje komunikat launchera. */
    fun disable(id: ConversationId) {
        runCatching { ShortcutManagerCompat.disableShortcuts(context, listOf(shortcutId(id)), "Ta rozmowa jest w koszu albo została usunięta.") }
    }

    companion object {
        const val NeutralLabel = "Rozmowa Chatra"
        fun shortcutId(id: ConversationId): String =
            "conversation-" + MessageDigest.getInstance("SHA-256").digest(id.value.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }
}

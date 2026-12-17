package app.chatra.ui.conversation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.chatra.core.model.ConversationSummary
import app.chatra.core.model.Participant
import app.chatra.core.model.isOutgoingNumber
import app.chatra.core.model.recipientKey
import app.chatra.ui.LocalContainer
import app.chatra.ui.common.ChoiceDialog

/**
 * Połączenie głosowe z nagłówka rozmowy: wybieranie numeru (przy kilku numerach najpierw wybór), jak „Zadzwoń”
 * w szczegółach rozmowy. W wersji demo niedostępne. Błąd otwarcia telefonu pokazuje pasek wiadomości ([notice]).
 */
@Stable
class Caller internal constructor(private val context: Context, private val numbers: List<Participant>, demo: Boolean) {
    val enabled = numbers.isNotEmpty() && !demo
    var notice by mutableStateOf<String?>(null)
        private set
    internal var picking by mutableStateOf(false)

    fun call() {
        if (numbers.size == 1) dial(0) else picking = true
    }

    internal fun dial(index: Int) {
        val person = numbers.getOrNull(index) ?: return
        notice = null
        try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", person.address.raw, null))) }
        catch (_: ActivityNotFoundException) { notice = "Na tym urządzeniu nie ma aplikacji do wybierania numeru." }
        catch (_: SecurityException) { notice = "System nie pozwolił otworzyć aplikacji telefonu." }
    }

    /** Wybór numeru, gdy rozmowa ma ich kilka. */
    @Composable
    fun Picker() {
        if (picking) ChoiceDialog("Wybierz numer", numbers.map { "${it.label} · ${it.address.raw}" }, ::dial) { picking = false }
    }
}

@Composable
fun rememberCaller(summary: ConversationSummary?): Caller {
    val context = LocalContext.current
    val demo = LocalContainer.current.isDemo
    val numbers = summary?.participants.orEmpty().distinctBy { recipientKey(it.address.raw) }.filter { isOutgoingNumber(it.address.raw) }
    return remember(context, numbers, demo) { Caller(context, numbers, demo) }
}

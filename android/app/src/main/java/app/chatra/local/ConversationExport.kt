package app.chatra.local

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.chatra.core.model.Address
import app.chatra.core.model.ConversationId
import app.chatra.core.model.ConversationRepository
import app.chatra.core.model.Direction
import app.chatra.core.model.Message
import app.chatra.core.model.Participant
import app.chatra.core.model.recipientKey
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * CH071. Eksport jednej rozmowy do pliku tekstowego. Zakres i numery wybiera użytkownik przed
 * utworzeniem pliku; plik nie zawiera innych wątków ani bajtów załączników.
 */
enum class ExportRange(val label: String) {
    Recent("Ostatnie 100 wiadomości"),
    Month("Ostatnie 30 dni"),
    All("Cała rozmowa"),
}

/** Górna granica stron, żeby eksport „całej rozmowy” nie blokował telefonu przy uszkodzonym providerze. */
const val MaxExportPages = 400

fun selectRange(messages: List<Message>, range: ExportRange, now: Instant): List<Message> {
    val sorted = messages.sortedBy { it.timestamp }
    return when (range) {
        ExportRange.Recent -> sorted.takeLast(100)
        ExportRange.Month -> sorted.filter { !it.timestamp.isBefore(now.minus(Duration.ofDays(30))) }
        ExportRange.All -> sorted
    }
}

/** Czy wczytana część historii pokrywa już zakres; inaczej trzeba dociągnąć starszą stronę. */
fun rangeCovered(messages: List<Message>, range: ExportRange, now: Instant): Boolean = when (range) {
    ExportRange.Recent -> messages.size >= 100
    ExportRange.Month -> messages.minOfOrNull { it.timestamp }?.isBefore(now.minus(Duration.ofDays(30))) == true
    ExportRange.All -> false
}

private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

fun exportText(
    title: String,
    participants: List<Participant>,
    messages: List<Message>,
    range: ExportRange,
    includeNumbers: Boolean,
    now: Instant,
    zone: ZoneId,
): String {
    val numbers = participants.associateBy { recipientKey(it.address.raw) }
    val anonymous = mutableMapOf<String, String>()
    fun sender(message: Message): String {
        if (message.direction == Direction.Outgoing) return "Ja"
        val address = message.sender ?: participants.singleOrNull()?.address
        val key = address?.let { recipientKey(it.raw) }.orEmpty()
        val person = numbers[key]
        val name = person?.displayName
        return when {
            includeNumbers && name != null -> "$name (${address!!.raw})"
            includeNumbers && address != null -> address.raw
            name != null && !looksLikeNumber(name) -> name
            else -> anonymous.getOrPut(key) { "Uczestnik ${anonymous.size + 1}" }
        }
    }
    val safeTitle = if (!includeNumbers && looksLikeNumber(title)) "Rozmowa" else title
    return buildString {
        appendLine("Chatra · eksport rozmowy")
        appendLine("Rozmowa: $safeTitle")
        appendLine("Zakres: ${range.label} (${messages.size} ${messagesWord(messages.size)})")
        appendLine("Utworzono: ${stamp.format(now.atZone(zone))} (${zone.id})")
        appendLine("Numery telefonów: ${if (includeNumbers) "dołączone" else "ukryte"}")
        appendLine("Pliki załączników nie są dołączone.")
        appendLine()
        for (message in messages) {
            append(stamp.format(message.timestamp.atZone(zone))).append(" · ").append(sender(message)).append(": ")
            append(message.body.replace("\r\n", "\n").replace("\n", "\n    "))
            message.attachments.forEach { append(if (message.body.isEmpty()) "" else " ").append("[").append(attachmentWord(it.mimeType)).append("]") }
            message.hd?.let { append(" [Chatra HD: ${it.itemCount} ${filesWord(it.itemCount)}]") }
            appendLine()
        }
    }
}

private fun looksLikeNumber(value: String) = Address(value).kind == Address.Kind.Phone

private fun attachmentWord(mime: String) = when {
    mime.startsWith("image/") -> "zdjęcie"
    mime.startsWith("video/") -> "film"
    mime.startsWith("audio/") -> "nagranie"
    mime == "text/x-vcard" || mime == "text/vcard" -> "wizytówka"
    else -> "załącznik"
}

private fun plural(count: Int, one: String, few: String, many: String) = when {
    count == 1 -> one
    count % 10 in 2..4 && count % 100 !in 12..14 -> few
    else -> many
}

private fun messagesWord(count: Int) = plural(count, "wiadomość", "wiadomości", "wiadomości")
private fun filesWord(count: Int) = plural(count, "plik", "pliki", "plików")

class ConversationExporter(private val context: Context) {
    /** Dociąga starsze strony tylko do pokrycia zakresu. */
    suspend fun collect(conversations: ConversationRepository, id: ConversationId, range: ExportRange, now: Instant): List<Message> {
        var pages = 0
        while (pages < MaxExportPages) {
            val loaded = conversations.messages(id).first()
            if (rangeCovered(loaded, range, now) || !conversations.hasOlder(id).first()) break
            conversations.loadOlder(id)
            pages++
        }
        return selectRange(conversations.messages(id).first(), range, now)
    }

    suspend fun write(text: String): Uri = withContext(Dispatchers.IO) {
        val root = File(context.cacheDir, "conversation-export").apply { mkdirs() }
        // Pliki starsze niż doba nie są już potrzebne odbiorcy; nie zostawiamy kopii historii w cache.
        root.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
        val file = File(File(root, UUID.randomUUID().toString()).apply { mkdirs() }, "Chatra-rozmowa.txt")
        file.writeText(text, Charsets.UTF_8)
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    fun shareIntent(uri: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Eksport rozmowy z Chatry")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newUri(context.contentResolver, "Chatra-rozmowa.txt", uri)
        return Intent.createChooser(send, "Udostępnij eksport rozmowy").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

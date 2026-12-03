package app.chatra.telephony

import android.content.Context
import android.net.Uri
import android.content.ContentUris
import android.provider.Telephony
import app.chatra.local.webLinks
import androidx.room.withTransaction
import app.chatra.core.database.ChatraDatabase
import app.chatra.core.database.MediaRef
import app.chatra.core.database.SearchDocument
import app.chatra.core.model.*
import app.chatra.platform.SystemPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ProviderMediaGallery(
    private val context: Context,
    private val db: ChatraDatabase,
    private val role: SystemPlatform,
    private val readBody: suspend (SearchDocument) -> String? = { row -> currentBody(context, row) },
    private val allowed: () -> Boolean = { context.smsRead(role) },
) : MediaGallery {
    override val changes = db.invalidationTracker.createFlow("MediaRef", "SearchDocument", "TrashRef").map { Unit }

    private fun item(row: MediaRef) = GalleryItem(
        AttachmentId("mms-part:${row.partId}"), MessageRef.Provider(ProviderRef(ProviderTransport.MMS, row.messageId)),
        row.mimeType, row.contentUri.takeIf { it == "content://mms/part/${row.partId}" }.orEmpty(),
        row.label.ifBlank { "Załącznik MMS" }, Transport.MMS,
        if (row.contentUri == "content://mms/part/${row.partId}") GalleryAvailability.Available else GalleryAvailability.Missing,
    )

    override suspend fun page(conversation: ConversationId, kind: MediaKind, before: Long?, limit: Int): GalleryPage = withContext(Dispatchers.IO) {
        check(allowed())
        require(limit in 1..100)
        if (kind == MediaKind.Links) return@withContext links(conversation, before, limit)
        val filter = when (kind) {
            MediaKind.All -> ""
            MediaKind.Images -> "image/%"
            MediaKind.Videos -> "video/%"
            else -> kind.name
        }
        db.withTransaction {
            val documents = documentMimeTypes.toList()
            val rows = db.dao().galleryPage(conversation.value, filter, before, limit + 1, documents)
            GalleryPage(rows.take(limit).map(::item), db.dao().galleryCount(conversation.value, filter, documents),
                rows.getOrNull(limit - 1)?.partId?.takeIf { rows.size > limit })
        }
    }

    // Stream bodies in bounded batches. No message bodies or web content enter navigation or a thumbnail cache.
    private suspend fun links(conversation: ConversationId, before: Long?, limit: Int): GalleryPage = db.withTransaction {
        val offset = (before ?: 0).coerceAtLeast(0)
        val selected = mutableListOf<GalleryItem>()
        var total = 0
        var cursor: Long? = null
        do {
            currentCoroutineContext().ensureActive()
            check(allowed())
            val rows = db.search().linkDocuments(conversation.value, cursor, 200)
            for (row in rows) for (link in links(row)) {
                if (total.toLong() >= offset && selected.size < limit) selected += link
                total++
            }
            cursor = rows.lastOrNull()?.rowid
        } while (rows.size == 200)
        GalleryPage(selected, total, (offset + selected.size).takeIf { selected.isNotEmpty() && it < total })
    }

    private fun links(row: SearchDocument): List<GalleryItem> {
        val transport = ProviderTransport.valueOf(row.kind)
        return webLinks(row.body, "web-link:${row.rowid}", MessageRef.Provider(ProviderRef(transport, row.providerId)),
            if (transport == ProviderTransport.MMS) Transport.MMS else Transport.SMS)
    }

    override suspend fun find(conversation: ConversationId, id: AttachmentId): GalleryItem? = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext null
        if (id.value.startsWith("web-link:")) {
            val rowId = id.value.split(':').getOrNull(1)?.toLongOrNull() ?: return@withContext null
            val row = db.search().linkDocument(rowId)?.takeIf { it.conversationId == conversation.value } ?: return@withContext null
            return@withContext links(row).firstOrNull { it.id == id }
        }
        val part = part(id)?.takeIf { it.conversationId == conversation.value } ?: return@withContext null
        item(part)
    }

    override suspend fun album(conversation: ConversationId, source: MessageRef): List<GalleryItem> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        val ref = (source as? MessageRef.Provider)?.ref ?: return@withContext emptyList()
        if (ref.transport != ProviderTransport.MMS) return@withContext emptyList()
        db.dao().media(conversation.value, ref.providerId).mapNotNull { row -> part(AttachmentId("mms-part:${row.partId}"))?.let(::item) }
    }

    private suspend fun part(id: AttachmentId): MediaRef? {
        if (!id.value.startsWith("mms-part:")) return null
        val part = id.value.removePrefix("mms-part:").toLongOrNull()?.let { db.dao().mediaPart(it) } ?: return null
        if (db.organization().hidden().first().any { it.kind == "MMS" && it.providerId == part.messageId }) return null
        return part.takeIf { it.contentUri == "content://mms/part/${it.partId}" }
    }

    override suspend fun readable(id: AttachmentId): GalleryItem? = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext null
        if (id.value.startsWith("web-link:")) {
            val rowId = id.value.split(':').getOrNull(1)?.toLongOrNull() ?: return@withContext null
            val row = db.search().linkDocument(rowId) ?: return@withContext null
            val body = readBody(row) ?: return@withContext null
            return@withContext links(row.copy(body = body)).firstOrNull { it.id == id }
        }
        val part = part(id) ?: return@withContext null
        try { context.contentResolver.openFileDescriptor(Uri.parse(part.contentUri), "r")?.use { item(part) } }
        catch (_: Exception) { null }
    }
}

/** Validate a selected link against its current canonical message, including timestamp reuse. */
private fun currentBody(context: Context, row: SearchDocument): String? {
    val sms = row.kind == "SMS"
    val uri = ContentUris.withAppendedId(if (sms) Telephony.Sms.CONTENT_URI else Telephony.Mms.CONTENT_URI, row.providerId)
    val columns = if (sms) arrayOf("date", "body") else arrayOf("date")
    context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst() || cursor.getLong(0) * (if (sms) 1 else 1000) != row.timestamp) return null
        if (sms) return cursor.getString(1).orEmpty()
    } ?: return null
    return buildString {
        context.contentResolver.query(Uri.parse("content://mms/${row.providerId}/part"), arrayOf("_id", "ct", "text"), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) if (cursor.str("ct") == "text/plain") {
                val inline = cursor.str("text")
                if (inline.isNotEmpty()) append(inline)
                else context.contentResolver.openInputStream(Uri.parse("content://mms/part/${cursor.long("_id")}"))?.bufferedReader(Charsets.UTF_8)?.use { append(it.readText()) }
            }
        }
    }
}

package app.chatra.di

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import app.chatra.core.model.*
import app.chatra.local.webLinks
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Resolves existing demo attachment IDs without altering the reference history. */
internal class DemoGallery(
    private val context: Context,
    private val history: ConversationRepository,
    private val media: AttachmentStore,
) : MediaGallery {
    override val changes = history.inbox().map { Unit }

    private suspend fun items(conversation: ConversationId, kind: MediaKind): List<GalleryItem> =
        history.messages(conversation).first().flatMap { message ->
            val links = if (kind == MediaKind.Links) webLinks(message.body, "demo-link:${message.ref}", message.ref, if (message.hd == null) Transport.SMS else Transport.HD) else emptyList()
            links + message.attachments.filter { kind.accepts(it.mimeType) }.map { attachment ->
                val stored = runCatching { media.preview(attachment.id) }.getOrNull()
                val uri = stored?.uri ?: attachment.contentUri ?: fixtureUri(attachment.id)
                GalleryItem(attachment.id, message.ref, stored?.mime ?: attachment.mimeType, uri,
                    attachment.label, if (message.hd == null) Transport.MMS else Transport.HD,
                    if (uri.isEmpty()) GalleryAvailability.Missing else GalleryAvailability.Available)
            }
        }.distinctBy { it.id }

    private fun fixtureUri(id: AttachmentId): String {
        val index = id.value.removePrefix("a-wesele-").toIntOrNull()?.takeIf { it in 1..4 } ?: return ""
        val root = File(context.cacheDir, "gallery-demo").apply { mkdirs() }
        val file = File(root, "wesele-$index.jpg")
        if (!file.exists()) {
            val colors = listOf(0xffd09b85.toInt(), 0xff7399c4.toInt(), 0xff9cb47c.toInt(), 0xffb6a0c9.toInt())
            val bitmap = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888)
            try { bitmap.eraseColor(colors[index - 1]); file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
            finally { bitmap.recycle() }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file).toString()
    }

    override suspend fun page(conversation: ConversationId, kind: MediaKind, before: Long?, limit: Int): GalleryPage = withContext(Dispatchers.IO) {
        require(limit in 1..100)
        val all = items(conversation, kind)
        val offset = (before ?: 0).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val page = all.drop(offset).take(limit)
        GalleryPage(page, all.size, (offset + page.size).toLong().takeIf { page.isNotEmpty() && it < all.size })
    }

    override suspend fun readable(id: AttachmentId): GalleryItem? = withContext(Dispatchers.IO) {
        for (conversation in history.inbox().first()) {
            val kind = if (id.value.startsWith("demo-link:")) MediaKind.Links else MediaKind.All
            val item = items(conversation.id, kind).firstOrNull { it.id == id } ?: continue
            if (item.isLink) return@withContext item
            if (item.availability != GalleryAvailability.Available) return@withContext null
            return@withContext runCatching {
                context.contentResolver.openFileDescriptor(android.net.Uri.parse(item.uri), "r")?.use { item }
            }.getOrNull()
        }
        null
    }

    override suspend fun album(conversation: ConversationId, source: MessageRef): List<GalleryItem> = withContext(Dispatchers.IO) {
        items(conversation, MediaKind.All).filter { it.source == source }
    }
}

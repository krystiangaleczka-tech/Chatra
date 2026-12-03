package app.chatra.core.model

enum class MediaKind { All, Images, Videos, Links, Documents, Other }
enum class GalleryAvailability { Available, Pending, Missing, Expired, Failed, Authorization }
data class GalleryItem(
    val id: AttachmentId, val source: MessageRef, val mime: String, val uri: String,
    val label: String, val transport: Transport,
    val availability: GalleryAvailability = GalleryAvailability.Available,
) {
    val isLink: Boolean get() = mime == "text/x-chatra-web-link"
}
data class GalleryPage(val items: List<GalleryItem>, val total: Int, val nextBefore: Long?)

fun MediaKind.accepts(mime: String): Boolean {
    val normalized = mime.lowercase(java.util.Locale.ROOT)
    val category = when {
        normalized == "text/x-chatra-web-link" -> MediaKind.Links
        normalized.startsWith("image/") -> MediaKind.Images
        normalized.startsWith("video/") -> MediaKind.Videos
        normalized.startsWith("text/") || normalized in documentMimeTypes -> MediaKind.Documents
        else -> MediaKind.Other
    }
    return this == category || this == MediaKind.All && category != MediaKind.Links
}

val documentMimeTypes = setOf(
    "application/pdf", "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
    "application/rtf", "application/epub+zip",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet",
    "application/vnd.oasis.opendocument.presentation",
)

/** Only indexed attachments can be opened/shared. Metadata includes files awaiting HD download. */
interface MediaGallery {
    val changes: kotlinx.coroutines.flow.Flow<Unit> get() = kotlinx.coroutines.flow.flowOf(Unit)
    suspend fun page(conversation: ConversationId, kind: MediaKind = MediaKind.All, before: Long? = null, limit: Int = 40): GalleryPage
    suspend fun readable(id: AttachmentId): GalleryItem?
    suspend fun album(conversation: ConversationId, source: MessageRef): List<GalleryItem> {
        val result = mutableListOf<GalleryItem>()
        var cursor: Long? = null
        do {
            val page = page(conversation, MediaKind.All, cursor)
            result += page.items.filter { it.source == source }
            check(page.nextBefore == null || page.nextBefore != cursor) { "Galeria nie zwróciła kolejnej strony." }
            cursor = page.nextBefore
        } while (cursor != null)
        return result.distinctBy { it.id }
    }
    suspend fun find(conversation: ConversationId, id: AttachmentId): GalleryItem? {
        for (kind in listOf(MediaKind.All, MediaKind.Links)) {
            var cursor: Long? = null
            do {
                val page = page(conversation, kind, cursor)
                page.items.firstOrNull { it.id == id }?.let { return it }
                val next = page.nextBefore
                check(next == null || next != cursor) { "Galeria nie zwróciła kolejnej strony." }
                cursor = next
            } while (cursor != null)
        }
        return null
    }
}

data class PendingMms(val id: String, val state: String, val description: String)
interface MmsDownloads {
    val pending: kotlinx.coroutines.flow.StateFlow<List<PendingMms>>
    suspend fun retryDownload(id: String)
}

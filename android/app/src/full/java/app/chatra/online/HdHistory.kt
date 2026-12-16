package app.chatra.online

import app.chatra.core.database.*
import app.chatra.core.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.*
import java.time.Instant
import org.json.JSONArray

/** One inbox and one read model for canonical SMS/MMS and private HD records. */
internal class HdHistory(
    private val base: ConversationRepository, private val db: ChatraDatabase,
    private val media: AttachmentStore,
    /** Gdy podany, wszyscy odbiorcy skrzynki dzielą jedno źródło z ostatnią listą (patrz [inbox]). */
    shareScope: CoroutineScope? = null,
    private val allowed: () -> Boolean,
) : ConversationRepository by base {
    private suspend fun merge(summary: ConversationSummary, rows: List<HdRecord>): ConversationSummary {
        val latest = rows.maxByOrNull { it.createdAt } ?: return summary
        val unread = rows.count { it.incoming && !it.read }
        val manual = db.dao().conversation(summary.id.value)?.manualUnread == true
        val providerUnread = if (manual) db.dao().unreadRefs(summary.id.value).size else summary.unreadCount
        return summary.copy(lastActivity = maxOf(summary.lastActivity, Instant.ofEpochMilli(latest.createdAt)),
            preview = if (latest.createdAt >= summary.lastActivity.toEpochMilli()) ConversationSummary.Preview.Text("Załączniki Chatra HD") else summary.preview,
            unreadCount = maxOf(providerUnread + unread, if (manual) 1 else 0))
    }

    /**
     * Skrzynka czyta ostatnią wiadomość każdego wątku z providera — przy setkach rozmów to sekundy pracy.
     * Lista i wyszukiwarka dzielą więc jedno źródło, a powrót na listę od razu dostaje ostatni wynik,
     * zamiast liczyć wszystko od nowa (świeża lista przychodzi zaraz po nim).
     */
    private val sharedInbox = shareScope?.let { scope -> inboxSource().shareIn(scope, SharingStarted.WhileSubscribed(30_000), replay = 1) }

    override fun inbox(): Flow<List<ConversationSummary>> = sharedInbox ?: inboxSource()

    private fun inboxSource(): Flow<List<ConversationSummary>> = combine(base.inbox(), db.hd().visible()) { sms, rows ->
        if (!allowed()) emptyList() else {
            val grouped = rows.groupBy { it.conversationId }
            val summaries = sms.associateBy { it.id.value }.toMutableMap()
            for ((id, hd) in grouped) {
                val summary = summaries[id] ?: base.conversation(ConversationId(id)).first() ?: continue
                summaries[id] = merge(summary, hd)
            }
            summaries.values.toList().inboxOrder()
        }
    }.flowOn(Dispatchers.IO)

    override fun conversation(id: ConversationId): Flow<ConversationSummary?> =
        combine(base.conversation(id), db.hd().observeConversation(id.value).distinctUntilChanged()) { summary, rows ->
            if (!allowed()) null else summary?.let { merge(it, rows) }
        }.flowOn(Dispatchers.IO)

    override fun messages(id: ConversationId): Flow<List<Message>> =
        combine(base.messages(id), db.hd().observeConversation(id.value).distinctUntilChanged()) { messages, rows ->
        if (!allowed()) emptyList() else {
            val hd = rows.map { row ->
                val files = JSONArray(row.manifest)
                val local = HdMailbox.ids(row.localFiles).mapNotNull { media.preview(it) }
                Message(MessageRef.Hd(row.id), id, if (row.incoming) Direction.Incoming else Direction.Outgoing,
                    Address(row.sender), "", Instant.ofEpochMilli(row.createdAt), row.read,
                    status = if (!row.incoming) DeliveryStatus.Sent else DeliveryStatus.None,
                    attachments = local.map { AttachmentSummary(it.id, it.mime, "Załącznik HD", it.uri) },
                    hd = HdInfo(files.length(), (0 until files.length()).sumOf { files.getJSONObject(it).getLong("size") },
                        downloadedBy = if (!row.incoming && row.downloadedAt != null) row.recipient else null,
                        envelopeId = row.id, stage = row.state, bytes = row.bytes))
            }
            (messages + hd).sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.ref.toString() })
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun markRead(id: ConversationId) { base.markRead(id); db.hd().read(id.value) }
    override suspend fun markShown(id: ConversationId, refs: Set<MessageRef>) {
        base.markShown(id, refs)
        db.hd().shown(id.value, refs.filterIsInstance<MessageRef.Hd>().map { it.id })
    }
    override suspend fun markAllRead() { base.markAllRead(); db.hd().all().map { it.conversationId }.distinct().forEach { db.hd().read(it) } }
}

/** Local IDs retain their source after download. Manifest positions also expose pending files. */
internal class HdGallery(
    private val base: MediaGallery,
    private val db: ChatraDatabase,
    private val media: AttachmentStore,
    private val allowed: () -> Boolean,
) : MediaGallery {
    override val changes = merge(base.changes, db.invalidationTracker.createFlow("HdRecord", "TrashHdRef").map { Unit })

    private suspend fun items(conversation: ConversationId?, kind: MediaKind): List<GalleryItem> {
        if (!allowed() || kind == MediaKind.Links) return emptyList()
        val rows = if (conversation == null) db.hd().visible().first() else db.hd().snapshot(conversation.value)
        return rows.sortedWith(compareByDescending<HdRecord> { it.createdAt }.thenBy { it.id }).flatMap { row ->
            val manifest = JSONArray(row.manifest)
            val local = HdMailbox.ids(row.localFiles)
            List(manifest.length()) { position ->
                val spec = manifest.getJSONObject(position)
                val mime = spec.getString("mime")
                val id = local.getOrNull(position)
                val availability = when {
                    id != null -> GalleryAvailability.Available
                    row.state in setOf("EXPIRED", "LOCAL") -> GalleryAvailability.Expired
                    row.state == "FAILED" -> GalleryAvailability.Failed
                    row.state == "AUTH" -> GalleryAvailability.Authorization
                    else -> GalleryAvailability.Pending
                }
                GalleryItem(id ?: AttachmentId("hd-file:${row.id}:$position"), MessageRef.Hd(row.id), mime, "",
                    "Plik HD ${position + 1}", Transport.HD, availability)
            }.filter { kind.accepts(it.mime) }
        }.distinctBy { it.id }
    }

    private suspend fun resolve(item: GalleryItem): GalleryItem {
        if (item.availability != GalleryAvailability.Available) return item
        val file = media.preview(item.id) ?: return item.copy(availability = GalleryAvailability.Missing)
        return item.copy(uri = file.uri, mime = file.mime)
    }

    private fun lookup(items: List<GalleryItem>, id: AttachmentId): GalleryItem? {
        items.firstOrNull { it.id == id }?.let { return it }
        val parts = id.value.split(':')
        if (parts.size != 3 || parts[0] != "hd-file") return null
        val position = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return items.filter { it.source == MessageRef.Hd(parts[1]) }.getOrNull(position)
    }

    override suspend fun page(conversation: ConversationId, kind: MediaKind, before: Long?, limit: Int): GalleryPage = withContext(Dispatchers.IO) {
        require(limit in 1..100)
        if (!allowed()) return@withContext GalleryPage(emptyList(), 0, null)
        val hd = items(conversation, kind)
        val offset = (before ?: 0).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val hdPage = hd.drop(offset).take(limit).map { resolve(it) }
        val providerOffset = (offset - hd.size).coerceAtLeast(0)
        var cursor: Long? = null
        var skipped = 0
        var page = base.page(conversation, kind, cursor, 100)
        while (skipped + page.items.size <= providerOffset && page.nextBefore != null) {
            currentCoroutineContext().ensureActive()
            skipped += page.items.size
            cursor = page.nextBefore
            page = base.page(conversation, kind, cursor, 100)
        }
        val provider = page.items.drop((providerOffset - skipped).coerceAtLeast(0)).take(limit - hdPage.size)
        val result = hdPage + provider
        val total = hd.size + page.total
        GalleryPage(result, total, (offset + result.size).toLong().takeIf { it < total && result.isNotEmpty() })
    }

    override suspend fun find(conversation: ConversationId, id: AttachmentId): GalleryItem? = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext null
        lookup(items(conversation, MediaKind.All), id)?.let { return@withContext resolve(it) }
        base.find(conversation, id)
    }

    override suspend fun readable(id: AttachmentId): GalleryItem? = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext null
        val item = lookup(items(null, MediaKind.All), id)
        if (item == null) base.readable(id)
        else if (item.availability != GalleryAvailability.Available) null
        else media.get(item.id)?.let { item.copy(uri = it.uri, mime = it.mime) }
    }

    override suspend fun album(conversation: ConversationId, source: MessageRef): List<GalleryItem> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        if (source is MessageRef.Hd) items(conversation, MediaKind.All).filter { it.source == source }.map { resolve(it) }
        else base.album(conversation, source)
    }
}

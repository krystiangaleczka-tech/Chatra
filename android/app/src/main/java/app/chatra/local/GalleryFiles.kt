package app.chatra.local

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import app.chatra.core.model.*
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Stages exactly one verified attachment behind a narrow FileProvider grant. */
class GalleryFiles(private val context: Context, private val gallery: MediaGallery) {
    data class Export(val uri: Uri, val mime: String, val name: String)

    suspend fun export(conversation: ConversationId, id: AttachmentId): Export = withContext(Dispatchers.IO) {
        val indexed = gallery.find(conversation, id) ?: throw IOException("source_unavailable")
        check(!indexed.isLink)
        val readable = gallery.readable(id)?.takeIf { it.source == indexed.source } ?: throw IOException("file_unavailable")
        val root = File(context.cacheDir, "gallery-export").apply { mkdirs() }
        root.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(readable.mime)?.takeIf { it.matches(Regex("[a-zA-Z0-9]{1,12}")) } ?: "bin"
        val file = File(root, "${UUID.randomUUID()}.$extension")
        var total = root.listFiles().orEmpty().sumOf { it.length() }
        var bytes = 0L
        try {
            context.contentResolver.openInputStream(Uri.parse(readable.uri))?.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        bytes += size
                        total += size
                        if (bytes > 250L * 1024 * 1024 || total > 500L * 1024 * 1024) throw IOException("export_size")
                        output.write(buffer, 0, size)
                    }
                }
            } ?: throw IOException("file_unavailable")
            if (bytes == 0L || gallery.find(conversation, id)?.source != indexed.source || gallery.readable(id) == null) throw IOException("source_unavailable")
            Export(FileProvider.getUriForFile(context, "${context.packageName}.files", file), readable.mime, "Chatra.$extension")
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }

    suspend fun save(exportUri: Uri, destination: Uri, verify: suspend () -> Boolean) = withContext(Dispatchers.IO) {
        require(exportUri.authority == "${context.packageName}.files" && exportUri.path?.startsWith("/gallery-export/") == true)
        try {
            check(verify()) { "source_unavailable" }
            context.contentResolver.openInputStream(exportUri)!!.use { input ->
                context.contentResolver.openOutputStream(destination, "wt")!!.use { output ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        output.write(buffer, 0, size)
                    }
                }
            }
            check(verify()) { "source_unavailable" }
        } catch (error: Throwable) {
            // The picker created this document for this operation. Remove a partially written copy.
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, destination) }
            throw error
        }
    }
}

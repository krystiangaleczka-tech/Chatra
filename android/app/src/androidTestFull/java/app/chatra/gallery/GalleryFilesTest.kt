package app.chatra.gallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import app.chatra.core.model.*
import app.chatra.local.GalleryFiles
import app.chatra.local.PrivateMediaStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GalleryFilesTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val thread = ConversationId("gallery-files-test")

    @Test fun exportAndSavePreserveOriginalBytesAndUseOnlyTheStagedFileUri() = runBlocking {
        withPhoto { store, media ->
            val gallery = gallery(store, media)
            val files = GalleryFiles(context, gallery)
            val output = files.export(thread, media.id)
            val saved = Uri.parse(store.cameraUri())
            try {
                assertEquals("${context.packageName}.files", output.uri.authority)
                assertTrue(output.uri.path!!.startsWith("/gallery-export/"))
                assertNotEquals(media.uri, output.uri.toString())
                assertEquals("image/jpeg", output.mime)
                val original = context.contentResolver.openInputStream(Uri.parse(media.uri))!!.use { it.readBytes() }
                assertArrayEquals(original, context.contentResolver.openInputStream(output.uri)!!.use { it.readBytes() })
                files.save(output.uri, saved) { true }
                assertArrayEquals(original, context.contentResolver.openInputStream(saved)!!.use { it.readBytes() })
            } finally {
                context.contentResolver.delete(output.uri, null, null)
                context.contentResolver.delete(saved, null, null)
            }
        }
    }

    @Test fun wrongConversationAndUnavailableOriginalNeverCreateAnExport() = runBlocking {
        withPhoto { store, media ->
            val files = GalleryFiles(context, gallery(store, media))
            val root = File(context.cacheDir, "gallery-export")
            val before = root.listFiles().orEmpty().map { it.name }.toSet()
            try { files.export(ConversationId("other"), media.id); fail("Wrong conversation was accepted") } catch (_: java.io.IOException) { }
            context.contentResolver.openOutputStream(Uri.parse(media.uri), "wt")!!.use { it.write(byteArrayOf(1, 2, 3)) }
            assertNull(store.get(media.id))
            try { files.export(thread, media.id); fail("Missing original was accepted") } catch (_: java.io.IOException) { }
            assertEquals(before, root.listFiles().orEmpty().map { it.name }.toSet())
        }
    }

    @Test fun previewReadsMetadataWhileOpeningDetectsSameLengthTampering() = runBlocking {
        withPhoto { store, media ->
            val uri = Uri.parse(media.uri)
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            bytes[bytes.lastIndex] = (bytes.last() + 1).toByte()
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            assertNotNull(store.preview(media.id))
            assertNull(store.get(media.id))
        }
    }

    private fun gallery(store: PrivateMediaStore, media: StoredMedia) = object : MediaGallery {
        val item = GalleryItem(media.id, MessageRef.Hd("gallery-test-message"), media.mime, media.uri, "Zdjęcie", Transport.HD)
        override suspend fun page(conversation: ConversationId, kind: MediaKind, before: Long?, limit: Int): GalleryPage {
            val items = listOf(item).filter { conversation == thread && kind.accepts(it.mime) }
            return GalleryPage(items, items.size, null)
        }
        override suspend fun readable(id: AttachmentId): GalleryItem? = item.takeIf { it.id == id && store.get(id) != null }
    }

    private suspend fun withPhoto(block: suspend (PrivateMediaStore, StoredMedia) -> Unit) {
        val store = PrivateMediaStore(context)
        val source = Uri.parse(store.cameraUri())
        var imported: StoredMedia? = null
        try {
            val bitmap = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(android.graphics.Color.BLUE)
                context.contentResolver.openOutputStream(source)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            } finally { bitmap.recycle() }
            val media = store.importUri(source.toString())
            imported = media
            block(store, media)
        } finally {
            context.contentResolver.delete(source, null, null)
            imported?.let { media ->
                context.contentResolver.delete(Uri.parse(media.uri), null, null)
                File(context.filesDir, "media-index/${media.id.value}.json").delete()
            }
        }
    }
}

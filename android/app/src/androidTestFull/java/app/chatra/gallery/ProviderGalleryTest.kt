package app.chatra.gallery

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.chatra.core.database.*
import app.chatra.core.model.*
import app.chatra.platform.SystemPlatform
import app.chatra.telephony.ProviderMediaGallery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProviderGalleryTest {
    private val thread = ConversationId("gallery-test-thread")

    @Test fun sixtySevenAndOneThousandIndexedPartsHaveExactFilteredPages() = runBlocking {
        for (count in listOf(67, 1000)) scenario { db, gallery ->
            db.dao().upsertReferences(listOf(ProviderMessageRef("MMS", 1, thread.value, 1, true, false, "test")))
            val mimeTypes = listOf("image/jpeg", "video/mp4", "application/pdf", "audio/ogg", "application/zip", "text/plain")
            val refs = List(count) { index -> MediaRef(index + 1L, messageId = 1, conversationId = thread.value,
                mimeType = mimeTypes[index % mimeTypes.size], label = "Załącznik $index", contentUri = "content://mms/part/${index + 1}") }
            db.dao().upsertMedia(refs)
            for (kind in listOf(MediaKind.All, MediaKind.Images, MediaKind.Videos, MediaKind.Documents, MediaKind.Other)) {
                val expected = refs.filter { kind.accepts(it.mimeType) }.asReversed()
                val actual = mutableListOf<GalleryItem>()
                var cursor: Long? = null
                do {
                    val page = gallery.page(thread, kind, cursor, 40)
                    assertEquals(expected.size, page.total)
                    actual += page.items
                    assertTrue(actual.size <= count)
                    assertTrue(page.nextBefore == null || page.nextBefore != cursor)
                    cursor = page.nextBefore
                } while (cursor != null)
                assertEquals(expected.map { "mms-part:${it.partId}" }, actual.map { it.id.value })
                assertEquals(actual.size, actual.map { it.id }.distinct().size)
                assertTrue(actual.all { it.source == MessageRef.Provider(ProviderRef(ProviderTransport.MMS, 1)) })
            }
        }
    }

    @Test fun linkPagesKeepSourcesAndRespectTrashDeletionAndConversationScope() = runBlocking {
        scenario { db, gallery ->
            val refs = List(67) { index -> ProviderMessageRef("SMS", index + 1L, thread.value, index + 1L, true, false, "test") }
            db.dao().upsertReferences(refs)
            db.search().documents(refs.map { ref ->
                SearchDocument(ref.providerId * 2, "SMS", ref.providerId, thread.value,
                    "Link https://example.org/${ref.providerId} i https://example.org/${ref.providerId}. Dokument https://example.net/${ref.providerId}",
                    "Test", "", ref.timestamp, null, "[]", false, null, null, "hash", "test", true)
            })
            val all = mutableListOf<GalleryItem>()
            var cursor: Long? = null
            do {
                val page = gallery.page(thread, MediaKind.Links, cursor, 40)
                assertEquals(134, page.total)
                all += page.items
                cursor = page.nextBefore
            } while (cursor != null)
            assertEquals(134, all.map { it.id }.distinct().size)
            val item = all.first()
            assertTrue(item.isLink)
            assertEquals(item, gallery.find(thread, item.id))
            assertEquals(item, gallery.readable(item.id))
            assertNull(gallery.find(ConversationId("different"), item.id))
            val ref = (item.source as MessageRef.Provider).ref
            db.organization().insert(TrashEntry("hidden", thread.value, "Test", 1, Long.MAX_VALUE))
            db.organization().hide(listOf(TrashRef("SMS", ref.providerId, "hidden", ref.providerId)))
            assertNull(gallery.find(thread, item.id))
            assertEquals(132, gallery.page(thread, MediaKind.Links).total)
            db.organization().remove("hidden")
            assertEquals(134, gallery.page(thread, MediaKind.Links).total)
            db.dao().sweep("different-generation")
            assertEquals(0, gallery.page(thread, MediaKind.Links).total)
        }
    }

    @Test fun foreignUrisAndLostAccessCannotBeOpened() = runBlocking {
        scenario { db, gallery ->
            db.dao().upsertReferences(listOf(ProviderMessageRef("MMS", 1, thread.value, 1, true, false, "test")))
            db.dao().upsertMedia(listOf(MediaRef(1, messageId = 1, conversationId = thread.value,
                mimeType = "image/jpeg", label = "Test", contentUri = "content://other-provider/private")))
            val item = gallery.page(thread).items.single()
            assertEquals(GalleryAvailability.Missing, item.availability)
            assertEquals("", item.uri)
            assertNull(gallery.readable(item.id))
            val denied = ProviderMediaGallery(context(), db, SystemPlatform(context())) { false }
            assertNull(denied.find(thread, item.id))
            assertNull(denied.readable(item.id))
            try { denied.page(thread); fail("Expected denied access") } catch (_: IllegalStateException) { }
        }
    }

    private fun context() = ApplicationProvider.getApplicationContext<Context>()
    private suspend fun scenario(block: suspend (ChatraDatabase, MediaGallery) -> Unit) {
        val context = context()
        val db = Room.inMemoryDatabaseBuilder(context, ChatraDatabase::class.java).build()
        try {
            db.dao().insertConversation(ConversationMeta(thread.value, 1, "test", "[]"))
            block(db, ProviderMediaGallery(context, db, SystemPlatform(context), readBody = { it.body }) { true })
        } finally { db.close() }
    }
}

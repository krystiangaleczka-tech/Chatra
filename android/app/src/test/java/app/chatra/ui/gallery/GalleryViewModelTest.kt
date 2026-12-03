package app.chatra.ui.gallery

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.chatra.core.model.*
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class GalleryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val thread = ConversationId("gallery-thread")
    private val models = mutableListOf<GalleryViewModel>()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { models.forEach { it.viewModelScope.cancel() }; Dispatchers.resetMain() }

    @Test fun sixtySevenAndOneThousandFilesHaveExactCountsAndNoLostPages() = runTest(dispatcher) {
        for (count in listOf(67, 1000)) {
            val gallery = Files(count)
            val model = model(gallery)
            advanceUntilIdle()
            while (model.state.value.next != null) {
                model.loadMore()
                model.loadMore()
                advanceUntilIdle()
            }
            assertEquals(count, model.state.value.total)
            assertEquals(count, model.state.value.items.size)
            assertEquals(gallery.files.map { it.id }, model.state.value.items.map { it.id })
            assertEquals(count, model.state.value.items.map { it.id }.distinct().size)
            assertTrue(gallery.limits.all { it == 40 })
        }
    }

    @Test fun changingFilterCancelsOldPageAndLosingAccessClearsAllMetadata() = runTest(dispatcher) {
        val gallery = Files(67).apply { slowImages = true }
        val access = MutableStateFlow(true)
        val model = model(gallery, access = access)
        runCurrent()
        model.select(MediaKind.Videos)
        advanceUntilIdle()
        assertEquals(MediaKind.Videos, model.state.value.kind)
        assertTrue(model.state.value.items.all { it.mime == "video/mp4" })
        access.value = false
        advanceUntilIdle()
        assertFalse(model.state.value.allowed)
        assertTrue(model.state.value.items.isEmpty())
        assertEquals(0, model.state.value.total)
        assertNull(model.state.value.next)
    }

    @Test fun recreationRestoresFilterAndPreviouslyLoadedPages() = runTest(dispatcher) {
        val saved = SavedStateHandle(mapOf("kind" to MediaKind.Documents.name, "loaded" to 120))
        val model = model(Files(1000), saved)
        advanceUntilIdle()
        assertEquals(MediaKind.Documents, model.state.value.kind)
        assertEquals(120, model.state.value.items.size)
        assertFalse(model.state.value.loading)
        assertEquals(120, saved.get<Int>("loaded"))
    }

    @Test fun failedLaterPageKeepsExistingItemsAndCanBeRetried() = runTest(dispatcher) {
        val files = Files(67)
        val model = model(files)
        advanceUntilIdle()
        files.failNext = true
        model.loadMore()
        advanceUntilIdle()
        assertEquals(40, model.state.value.items.size)
        assertNotNull(model.state.value.error)
        model.loadMore()
        advanceUntilIdle()
        assertEquals(67, model.state.value.items.size)
        assertNull(model.state.value.error)
        assertNull(model.state.value.next)
    }

    private fun model(gallery: MediaGallery, saved: SavedStateHandle = SavedStateHandle(), access: MutableStateFlow<Boolean> = MutableStateFlow(true)) =
        GalleryViewModel(saved, thread, gallery, access).also { models += it }

    private class Files(count: Int) : MediaGallery {
        val files = List(count) { index -> GalleryItem(AttachmentId("file-$index"), MessageRef.Hd("source-${index / 4}"), "image/jpeg", "content://test/$index", "Plik $index", Transport.HD) }
        val limits = mutableListOf<Int>()
        var slowImages = false
        var failNext = false
        override suspend fun page(conversation: ConversationId, kind: MediaKind, before: Long?, limit: Int): GalleryPage {
            limits += limit
            if (slowImages && kind == MediaKind.Images) delay(1000)
            if (failNext) { failNext = false; throw IOException("test_failure") }
            val offset = before?.toInt() ?: 0
            val mime = when (kind) { MediaKind.Videos -> "video/mp4"; MediaKind.Documents -> "application/pdf"; else -> "image/jpeg" }
            val items = files.drop(offset).take(limit).map { it.copy(mime = mime) }
            return GalleryPage(items, files.size, (offset + items.size).toLong().takeIf { it < files.size })
        }
        override suspend fun readable(id: AttachmentId) = files.firstOrNull { it.id == id }
    }
}

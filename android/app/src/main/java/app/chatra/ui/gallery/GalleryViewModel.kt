package app.chatra.ui.gallery

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.chatra.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class GalleryState(
    val kind: MediaKind = MediaKind.Images,
    val items: List<GalleryItem> = emptyList(),
    val total: Int = 0,
    val next: Long? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val allowed: Boolean = true,
)

class GalleryViewModel(
    private val saved: SavedStateHandle,
    private val conversation: ConversationId,
    private val gallery: MediaGallery,
    access: Flow<Boolean> = flowOf(true),
) : ViewModel() {
    private val kind = saved.getStateFlow("kind", MediaKind.Images.name)
    private val retry = MutableStateFlow(0)
    private val mutable = MutableStateFlow(GalleryState())
    val state = mutable.asStateFlow()
    private var pageJob: Job? = null
    private var generation = 0

    init {
        viewModelScope.launch {
            combine(kind, gallery.changes, access, retry) { filter, _, allowed, _ -> MediaKind.valueOf(filter) to allowed }
                .collectLatest { (filter, allowed) ->
                    pageJob?.cancel()
                    generation++
                    mutable.value = GalleryState(kind = filter, allowed = allowed, loading = allowed)
                    if (allowed) {
                        try {
                            val desired = saved.get<Int>("loaded") ?: 40
                            do {
                                append(restoring = true)
                            } while (state.value.next != null && state.value.items.size < desired)
                            mutable.value = mutable.value.copy(loading = false)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { fail() }
                    }
                }
        }
    }

    fun select(kind: MediaKind) {
        if (kind.name == this.kind.value) return
        saved["loaded"] = 40
        saved["kind"] = kind.name
    }

    fun refresh() { retry.value++ }

    fun loadMore() {
        val snapshot = state.value
        if (snapshot.loading || snapshot.next == null || !snapshot.allowed || pageJob?.isActive == true) return
        val version = generation
        mutable.value = snapshot.copy(loading = true, error = null)
        pageJob = viewModelScope.launch {
            try { append(version) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (version == generation) fail() }
        }
    }

    private suspend fun append(version: Int = generation, restoring: Boolean = false) {
        val previous = state.value
        val page = gallery.page(conversation, previous.kind, previous.next, 40)
        if (version != generation) return
        check(page.nextBefore == null || page.nextBefore != previous.next) { "Brak postępu galerii." }
        val items = (previous.items + page.items).distinctBy { it.id }
        mutable.value = previous.copy(items = items, total = page.total, next = page.nextBefore, loading = restoring, error = null)
        saved["loaded"] = items.size
    }

    private fun fail() { mutable.value = state.value.copy(loading = false, error = "Nie udało się odczytać galerii. Sprawdź dostęp do wiadomości i spróbuj ponownie.") }
}

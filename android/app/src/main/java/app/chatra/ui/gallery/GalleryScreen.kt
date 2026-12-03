package app.chatra.ui.gallery

import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.*
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.common.TextAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

internal val galleryFilters = listOf(MediaKind.Images, MediaKind.Videos, MediaKind.Links, MediaKind.Documents, MediaKind.Other)
internal fun MediaKind.label() = when (this) {
    MediaKind.All -> "Wszystkie"
    MediaKind.Images -> "Zdjęcia"
    MediaKind.Videos -> "Filmy"
    MediaKind.Links -> "Linki"
    MediaKind.Documents -> "Dokumenty"
    MediaKind.Other -> "Pozostałe"
}

internal fun GalleryAvailability.label() = when (this) {
    GalleryAvailability.Available -> "Dostępny"
    GalleryAvailability.Pending -> "HD · oczekuje na pobranie"
    GalleryAvailability.Missing -> "Plik jest niedostępny"
    GalleryAvailability.Expired -> "Link HD wygasł lub został odwołany"
    GalleryAvailability.Failed -> "Nie udało się pobrać pliku HD"
    GalleryAvailability.Authorization -> "Pobieranie wymaga aktywacji HD"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GalleryScreen(model: GalleryViewModel, onBack: () -> Unit, onOpen: (AttachmentId) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val chrome = LocalChrome.current
    ChatraScreen(Backgrounds.Conversation) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = chrome.top(24.dp), bottom = chrome.bottom(16.dp))
            .semantics { paneTitle = "Wspólne media" }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć do szczegółów rozmowy", onBack, size = 48.dp)
                BasicText("Wspólne media", Modifier.weight(1f).semantics { heading() }, style = chatraText(22f, 700))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                galleryFilters.forEach { filter ->
                    TextAction(filter.label(), { model.select(filter) }, Modifier.heightIn(min = 48.dp).semantics {
                        role = Role.Tab
                        selected = filter == state.kind
                    }, enabled = state.allowed)
                }
            }
            if (!state.allowed) {
                BasicText("Dostęp do wiadomości jest wyłączony. Wróć i przywróć dostęp do SMS.", style = chatraText(16f))
            } else {
                BasicText(if (state.loading && state.items.isEmpty()) "Wczytywanie…" else "${state.kind.label()} · ${state.total}",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(16f, 600))
                state.error?.let {
                    BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, color = ChatraColors.ErrorText))
                    TextAction("Spróbuj ponownie", model::refresh, Modifier.heightIn(min = 48.dp))
                }
                key(state.kind) {
                    val list = rememberLazyGridState()
                    LaunchedEffect(list, state.items.size, state.loading, state.error) {
                        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.distinctUntilChanged().collect { last ->
                            if (last >= state.items.size - 6 && state.items.isNotEmpty() && state.error == null) model.loadMore()
                        }
                    }
                    LazyVerticalGrid(GridCells.Adaptive(144.dp), Modifier.weight(1f), state = list,
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.items, key = { it.id.value }, contentType = { it.mime.substringBefore('/') }) { item ->
                            GlassSurface(GlassStyles.Card, RoundedCornerShape(18.dp), Modifier.fillMaxWidth()
                                .clickable(role = Role.Button, onClickLabel = "Otwórz podgląd") { onOpen(item.id) }) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (item.mime.startsWith("image/") && item.availability == GalleryAvailability.Available) {
                                        MediaImage(item, 384, Modifier.fillMaxWidth().height(112.dp), crop = true)
                                    }
                                    BasicText(item.label, style = chatraText(15f, 600), maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    BasicText(if (item.availability == GalleryAvailability.Available) "${item.transport.name} · ${item.mime}" else item.availability.label(), style = chatraText(12f, color = ChatraColors.TextSecondary))
                                }
                            }
                        }
                        if (!state.loading && state.items.isEmpty() && state.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
                            BasicText("Brak elementów w odczytanej historii tej rozmowy.", style = chatraText(16f))
                        }
                        if (state.next != null) item(span = { GridItemSpan(maxLineSpan) }) {
                            TextAction(if (state.loading) "Wczytywanie…" else "Wczytaj kolejne", model::loadMore,
                                Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.loading)
                        }
                    }
                }
            }
        }
    }
}

/** A lazy thumbnail and a bounded full-screen decode have separate target sizes. */
@Composable
internal fun MediaImage(item: GalleryItem, maxSide: Int, modifier: Modifier, crop: Boolean = false) {
    val context = LocalContext.current
    var complete by remember(item.id, item.uri) { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null, item.id, item.uri, maxSide) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(item.uri))) { decoder, info, _ ->
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.asImageBitmap()
            }.getOrNull()
        }
        complete = true
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!, item.label, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
        else BasicText(if (complete) "Miniatura niedostępna" else "Wczytywanie obrazu…", style = chatraText(14f))
    }
}

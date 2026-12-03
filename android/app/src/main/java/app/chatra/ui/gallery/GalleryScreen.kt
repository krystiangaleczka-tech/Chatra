package app.chatra.ui.gallery

import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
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

internal fun MediaKind.icon() = when (this) {
    MediaKind.Images, MediaKind.All -> ChatraIcons.Photo
    MediaKind.Videos -> ChatraIcons.Video
    MediaKind.Links -> ChatraIcons.Link
    MediaKind.Documents -> ChatraIcons.Document
    MediaKind.Other -> ChatraIcons.More
}

/**
 * „Wspólne media” (przeprojektowanie 3.12.2026): tytuł na środku, zakładki jako równe szklane przyciski
 * z ikoną i podpisem, zdjęcia i filmy w siatce kwadratów jak w galerii iOS, linki i dokumenty jako wiersze.
 */
@Composable
fun GalleryScreen(model: GalleryViewModel, onBack: () -> Unit, onOpen: (AttachmentId) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val chrome = LocalChrome.current
    ChatraScreen(Backgrounds.Conversation) {
        Column(Modifier.fillMaxSize().padding(top = chrome.top(10.dp)).semantics { paneTitle = "Wspólne media" }) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(48.dp)) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć do szczegółów rozmowy", onBack, size = 48.dp, modifier = Modifier.align(Alignment.CenterStart))
                BasicText("Wspólne media", Modifier.align(Alignment.Center).semantics { heading() }, style = chatraText(18f, 700))
            }
            GlassSurface(GlassStyles.Dock, RoundedCornerShape(26.dp), Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 14.dp),
                shadows = listOf(app.chatra.core.designsystem.component.Shadows.Card)) {
                Row(Modifier.fillMaxWidth().padding(5.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    galleryFilters.forEach { filter ->
                        KindTab(filter, filter == state.kind, state.allowed, Modifier.weight(1f)) { model.select(filter) }
                    }
                }
            }
            if (!state.allowed) {
                BasicText("Dostęp do wiadomości jest wyłączony. Wróć i przywróć dostęp do SMS.", Modifier.padding(24.dp), style = chatraText(16f))
                return@Column
            }
            BasicText(if (state.loading && state.items.isEmpty()) "Wczytywanie…" else "${state.kind.label()} · ${state.total}",
                Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = chatraText(14f, 600, color = ChatraColors.TextSecondary))
            state.error?.let {
                Column(Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, color = ChatraColors.ErrorText))
                    TextAction("Spróbuj ponownie", model::refresh, Modifier.heightIn(min = 48.dp))
                }
            }
            key(state.kind) {
                val list = rememberLazyGridState()
                LaunchedEffect(list, state.items.size, state.loading, state.error) {
                    snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.distinctUntilChanged().collect { last ->
                        if (last >= state.items.size - 6 && state.items.isNotEmpty() && state.error == null) model.loadMore()
                    }
                }
                val tiles = state.kind == MediaKind.Images || state.kind == MediaKind.Videos
                LazyVerticalGrid(
                    if (tiles) GridCells.Adaptive(104.dp) else GridCells.Fixed(1), Modifier.weight(1f), state = list,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = chrome.bottom(16.dp)),
                    horizontalArrangement = Arrangement.spacedBy(if (tiles) 4.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(if (tiles) 4.dp else 8.dp),
                    flingBehavior = app.chatra.ui.common.rememberChatraFling(),
                ) {
                    items(state.items, key = { it.id.value }, contentType = { it.mime.substringBefore('/') }) { item ->
                        if (tiles) MediaTile(item) { onOpen(item.id) } else MediaRow(item, state.kind) { onOpen(item.id) }
                    }
                    if (!state.loading && state.items.isEmpty() && state.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            app.chatra.core.designsystem.icon.Icon(state.kind.icon(), 34.dp, ChatraColors.TextSecondary, 1.6f)
                            BasicText("Brak elementów w odczytanej historii tej rozmowy.", style = chatraText(15f, color = ChatraColors.TextSecondary))
                        }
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

/** Przycisk zakładki: ikona nad podpisem; wybrana na tle akcentu, jak segment w iOS. */
@Composable
private fun KindTab(kind: MediaKind, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = if (selected) androidx.compose.ui.graphics.Color.White else ChatraColors.TextPrimary
    Column(
        modifier.clip(RoundedCornerShape(21.dp))
            .background(if (selected) ChatraColors.Accent else androidx.compose.ui.graphics.Color.Transparent)
            .selectable(selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .heightIn(min = 52.dp).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        app.chatra.core.designsystem.icon.Icon(kind.icon(), 19.dp, ink, 2f)
        BasicText(kind.label(), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = chatraText(11.5f, 600, color = ink))
    }
}

/** Kwadrat siatki: zdjęcie przycięte do kwadratu, film z ikoną odtwarzania, stan HD na szkle. */
@Composable
private fun MediaTile(item: GalleryItem, onOpen: () -> Unit) {
    val available = item.availability == GalleryAvailability.Available
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(ChatraColors.ink(.06f))
            .clickable(role = Role.Button, onClickLabel = "Otwórz podgląd", onClick = onOpen)
            .semantics { contentDescription = if (available) item.label else "${item.label}, ${item.availability.label()}" },
        contentAlignment = Alignment.Center,
    ) {
        if (item.mime.startsWith("image/") && available) MediaImage(item, 384, Modifier.fillMaxSize(), crop = true)
        else app.chatra.core.designsystem.icon.Icon(if (item.mime.startsWith("video/")) ChatraIcons.Video else ChatraIcons.Photo, 28.dp, ChatraColors.TextSecondary, 1.8f)
        if (item.mime.startsWith("video/") && available) Box(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(8.dp))
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .45f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
            BasicText("▶ Film", style = chatraText(11f, 700, color = androidx.compose.ui.graphics.Color.White))
        }
        if (!available) BasicText(item.availability.label(), Modifier.align(Alignment.BottomCenter).padding(6.dp), maxLines = 2,
            style = chatraText(10.5f, 600, color = ChatraColors.TextSecondary))
    }
}

/** Wiersz linku, dokumentu lub innego pliku: ikona w kółku akcentu, nazwa i krótki opis. */
@Composable
private fun MediaRow(item: GalleryItem, kind: MediaKind, onOpen: () -> Unit) {
    GlassSurface(GlassStyles.Card, RoundedCornerShape(18.dp), Modifier.fillMaxWidth()
        .clickable(role = Role.Button, onClickLabel = if (item.isLink) "Otwórz link" else "Otwórz podgląd", onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(ChatraColors.Accent.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                app.chatra.core.designsystem.icon.Icon(kind.icon(), 20.dp, ChatraColors.Accent, 2f)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(item.label, style = chatraText(15f, 600), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                BasicText(if (item.availability == GalleryAvailability.Available) "${item.transport.name} · ${item.mime}" else item.availability.label(),
                    style = chatraText(12f, color = ChatraColors.TextSecondary), maxLines = 1)
            }
            app.chatra.core.designsystem.icon.Icon(ChatraIcons.ChevronRight, 16.dp, ChatraColors.TextSecondary, 2f)
        }
    }
}

/** A lazy thumbnail and a bounded full-screen decode have separate target sizes. */
@Composable
internal fun MediaImage(item: GalleryItem, maxSide: Int, modifier: Modifier, crop: Boolean = false) {
    val context = LocalContext.current
    var complete by remember(item.id, item.uri) { mutableStateOf(false) }
    val bitmap by produceState(app.chatra.ui.common.ImageCache.get(item.uri, maxSide), item.id, item.uri, maxSide) {
        if (value != null) { complete = true; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(item.uri))) { decoder, info, _ ->
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.asImageBitmap()
            }.getOrNull()?.also { app.chatra.ui.common.ImageCache.put(item.uri, maxSide, it) }
        }
        complete = true
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!, item.label, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
        else BasicText(if (complete) "Miniatura niedostępna" else "Wczytywanie obrazu…", style = chatraText(14f))
    }
}

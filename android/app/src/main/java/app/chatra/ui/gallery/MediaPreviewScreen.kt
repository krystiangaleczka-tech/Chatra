package app.chatra.ui.gallery

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.*
import app.chatra.local.GalleryFiles
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.common.LocalPopover
import app.chatra.ui.common.PopoverItem
import app.chatra.ui.common.TextAction
import app.chatra.ui.common.popoverAnchor
import kotlin.math.absoluteValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Trzy warianty podglądu do wyboru przez właściciela (3.12.2026). Wszystkie przewijają zdjęcia i filmy
 * całej rozmowy w kolejności chronologicznej: starsze w lewo, nowsze w prawo.
 */
enum class PreviewStyle(val label: String, val description: String) {
    Cards("Karty", "Wybrane zdjęcie na środku, sąsiednie mniejsze i oszronione po bokach"),
    Cover("Pokaz", "Sąsiednie zdjęcia odwrócone w głąb, jak Cover Flow"),
    Strip("Taśma", "Zdjęcie na całą szerokość i oszroniony pasek miniatur"),
}

private const val PreferenceFile = "chatra-preview"
private const val MaxMediaPages = 25

private fun storedStyle(context: Context): PreviewStyle =
    runCatching { PreviewStyle.valueOf(context.getSharedPreferences(PreferenceFile, Context.MODE_PRIVATE).getString("style", null)!!) }.getOrDefault(PreviewStyle.Cards)

@Composable
fun MediaPreviewScreen(
    conversation: ConversationId,
    id: AttachmentId,
    gallery: MediaGallery,
    access: Flow<Boolean>,
    onBack: () -> Unit,
    onSource: (MessageRef) -> Unit,
) {
    val context = LocalContext.current
    val chrome = LocalChrome.current
    val scope = rememberCoroutineScope()
    val popover = LocalPopover.current
    val files = remember(gallery, context) { GalleryFiles(context, gallery) }
    var style by remember { mutableStateOf(storedStyle(context)) }
    var selectedId by rememberSaveable(id.value) { mutableStateOf(id.value) }
    var items by remember(id) { mutableStateOf<List<GalleryItem>?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var saveUri by rememberSaveable(id.value) { mutableStateOf<String?>(null) }
    var saveSource by rememberSaveable(id.value) { mutableStateOf<String?>(null) }
    var styleAnchor by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(gallery, conversation, id, access) {
        combine(gallery.changes, access) { _, allowed -> allowed }.collectLatest { allowed ->
            if (!allowed) { items = emptyList(); return@collectLatest }
            try {
                val start = gallery.find(conversation, AttachmentId(selectedId)) ?: gallery.find(conversation, id)
                val media = mutableListOf<GalleryItem>()
                var cursor: Long? = null
                var pages = 0
                do {
                    val page = gallery.page(conversation, MediaKind.All, cursor, 40)
                    media += page.items.filter { it.mime.startsWith("image/") || it.mime.startsWith("video/") }
                    check(page.nextBefore == null || page.nextBefore != cursor) { "Brak postępu galerii." }
                    cursor = page.nextBefore
                    pages++
                } while (cursor != null && pages < MaxMediaPages)
                // Galeria zwraca od najnowszych wiadomości; karuzela idzie chronologicznie, a pliki jednej
                // wiadomości zachowują swoją kolejność (zdjęcie 1, 2, 3…).
                val groups = LinkedHashMap<MessageRef, MutableList<GalleryItem>>()
                media.distinctBy { it.id }.forEach { groups.getOrPut(it.source) { mutableListOf() } += it }
                val chronological = groups.values.reversed().flatten()
                items = when {
                    start == null -> chronological
                    chronological.any { it.id == start.id } -> chronological
                    else -> listOf(start)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { items = emptyList(); error = "Nie udało się odczytać załącznika." }
        }
    }

    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Plik lub aplikacja do jego obsługi są niedostępne. Spróbuj ponownie." }
            finally { busy = false }
        }
    }
    val activeId = AttachmentId(selectedId)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val destination = result.data?.data?.takeIf { result.resultCode == android.app.Activity.RESULT_OK }
        val source = saveUri
        val sourceRef = saveSource
        saveUri = null
        saveSource = null
        if (destination != null && source != null) runAction {
            files.save(Uri.parse(source), destination) {
                gallery.find(conversation, activeId)?.source?.toString() == sourceRef && gallery.readable(activeId) != null
            }
            error = "Zapisano plik w wybranym miejscu."
        }
    }
    fun open(share: Boolean) = runAction {
        val verified = gallery.find(conversation, activeId) ?: error("source_unavailable")
        val readable = gallery.readable(activeId)?.takeIf { it.source == verified.source } ?: error("file_unavailable")
        if (readable.isLink) {
            val uri = Uri.parse(readable.uri)
            check(uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank())
            val intent = if (share) Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, readable.uri)
                else Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
            context.startActivity(if (share) Intent.createChooser(intent, "Udostępnij link") else intent)
            return@runAction
        }
        val export = files.export(conversation, activeId)
        val intent = Intent(if (share) Intent.ACTION_SEND else Intent.ACTION_VIEW).apply {
            if (share) { type = export.mime; putExtra(Intent.EXTRA_STREAM, export.uri) }
            else setDataAndType(export.uri, export.mime)
            clipData = ClipData.newUri(context.contentResolver, export.name, export.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(if (share) Intent.createChooser(intent, "Udostępnij plik") else intent)
    }
    fun saveFile(current: GalleryItem) = runAction {
        val export = files.export(conversation, activeId)
        saveUri = export.uri.toString()
        saveSource = current.source.toString()
        save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(export.mime).putExtra(Intent.EXTRA_TITLE, export.name))
    }

    // Ciemne tło podglądu: jasne ikony paska stanu na czas wyświetlania, potem przywrócenie poprzednich.
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val window = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose { if (previous != null) controller.isAppearanceLightStatusBars = previous }
    }
    val list = items
    ChatraScreen(app.chatra.core.designsystem.background.Backgrounds.Conversation) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0D14)).semantics { paneTitle = "Podgląd załącznika" }) {
            if (list == null || list.isEmpty()) {
                BasicText(if (list == null) "Wczytywanie…" else "Element jest niedostępny. Sprawdź dostęp do wiadomości lub wróć do galerii.",
                    Modifier.align(Alignment.Center).padding(24.dp), style = chatraText(16f, color = Color.White))
            } else {
                val start = list.indexOfFirst { it.id.value == selectedId }.coerceAtLeast(0)
                val pager = rememberPagerState(initialPage = start) { list.size }
                LaunchedEffect(pager, list) {
                    snapshotFlow { pager.settledPage }.collect { page -> list.getOrNull(page)?.let { selectedId = it.id.value } }
                }
                val current = list.getOrElse(pager.currentPage) { list.first() }
                Backdrop(style, current)
                Carousel(style, pager, list, chrome.top(64.dp), chrome.bottom(if (style == PreviewStyle.Strip) 168.dp else 104.dp)) { error = it }

                // Górny pasek: powrót, licznik i przełącznik wariantu (dymek z przycisku).
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = chrome.top(10.dp)), verticalAlignment = Alignment.CenterVertically) {
                    GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć", onBack, size = 48.dp)
                    Spacer(Modifier.weight(1f))
                    GlassSurface(GlassStyles.DayChip, RoundedCornerShape(18.dp)) {
                        BasicText("${pager.currentPage + 1} z ${list.size}", Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = chatraText(15f, 600))
                    }
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.popoverAnchor { styleAnchor = it }) {
                        GlassSurface(GlassStyles.Control, RoundedCornerShape(24.dp),
                            Modifier.heightIn(min = 48.dp).semantics { role = Role.Button; contentDescription = "Wariant podglądu: ${style.label}, zmień" }
                                .pressable({
                                    popover.show(styleAnchor, PreviewStyle.entries.map { option ->
                                        PopoverItem((if (option == style) "✓ " else "") + option.label + " — " + option.description) {
                                            style = option
                                            context.getSharedPreferences(PreferenceFile, Context.MODE_PRIVATE).edit().putString("style", option.name).apply()
                                        }
                                    }, title = "Wariant podglądu")
                                })) {
                            BasicText("${style.label} ▾", Modifier.padding(horizontal = 16.dp, vertical = 13.dp), style = chatraText(15f, 600))
                        }
                    }
                }

                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = chrome.bottom(16.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    error?.let {
                        GlassSurface(GlassStyles.Card, RoundedCornerShape(16.dp), Modifier.align(Alignment.CenterHorizontally)) {
                            BasicText(it, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(14f))
                        }
                    }
                    if (style == PreviewStyle.Strip && list.size > 1) Filmstrip(pager, list)
                    val available = current.availability == GalleryAvailability.Available
                    GlassSurface(GlassStyles.Dock, RoundedCornerShape(28.dp), Modifier.fillMaxWidth(), shadows = listOf(Shadows.Card)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextAction("Udostępnij", { open(true) }, Modifier.heightIn(min = 48.dp), enabled = !busy && available)
                            if (!current.isLink) TextAction("Zapisz", { saveFile(current) }, Modifier.heightIn(min = 48.dp), enabled = !busy && available)
                            TextAction("Otwórz", { open(false) }, Modifier.heightIn(min = 48.dp), enabled = !busy && available)
                            TextAction("W rozmowie", {
                                runAction { onSource((gallery.find(conversation, activeId) ?: error("source_unavailable")).source) }
                            }, Modifier.heightIn(min = 48.dp), enabled = !busy)
                        }
                    }
                }
            }
        }
    }
}

/** Tło: w „Kartach” rozmyte, przyciemnione bieżące zdjęcie; w „Pokazie” granatowy gradient; w „Taśmie” czerń. */
@Composable
private fun Backdrop(style: PreviewStyle, current: GalleryItem) {
    when (style) {
        PreviewStyle.Cards -> Box(Modifier.fillMaxSize()) {
            if (current.mime.startsWith("image/") && current.availability == GalleryAvailability.Available) {
                val bitmap = rememberMediaBitmap(current, 160)
                bitmap?.let {
                    Image(it, null, Modifier.fillMaxSize().graphicsLayer { renderEffect = BlurEffect(90f, 90f, TileMode.Clamp); scaleX = 1.3f; scaleY = 1.3f }, contentScale = ContentScale.Crop)
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
        }
        PreviewStyle.Cover -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A2033), Color(0xFF070910)))))
        PreviewStyle.Strip -> Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

@Composable
private fun Carousel(style: PreviewStyle, pager: PagerState, list: List<GalleryItem>, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp, onError: (String) -> Unit) {
    val padding = when (style) { PreviewStyle.Cards -> 62.dp; PreviewStyle.Cover -> 72.dp; PreviewStyle.Strip -> 14.dp }
    val spacing = when (style) { PreviewStyle.Cards -> 14.dp; PreviewStyle.Cover -> 0.dp; PreviewStyle.Strip -> 8.dp }
    HorizontalPager(
        pager, Modifier.fillMaxSize().padding(top = top, bottom = bottom),
        contentPadding = PaddingValues(horizontal = padding), pageSpacing = spacing, beyondViewportPageCount = 1, key = { list[it].id.value },
    ) { page ->
        val item = list[page]
        val distance = { (pager.currentPage - page + pager.currentPageOffsetFraction) }
        Box(
            Modifier.fillMaxSize()
                .zIndex(-(pager.currentPage - page).absoluteValue.toFloat())
                .graphicsLayer {
                    val signed = distance()
                    val offset = signed.absoluteValue.coerceIn(0f, 1f)
                    when (style) {
                        PreviewStyle.Cards -> {
                            val scale = lerp(1f, 0.88f, offset)
                            scaleX = scale; scaleY = scale
                            alpha = lerp(1f, 0.62f, offset)
                            renderEffect = if (offset > 0.02f) BlurEffect(10f * density * offset, 10f * density * offset, TileMode.Decal) else null
                        }
                        PreviewStyle.Cover -> {
                            val scale = lerp(1f, 0.8f, offset)
                            scaleX = scale; scaleY = scale
                            rotationY = 42f * signed.coerceIn(-1f, 1f)
                            cameraDistance = 14f * density
                            translationX = size.width * 0.22f * signed.coerceIn(-1f, 1f)
                            alpha = lerp(1f, 0.72f, offset)
                            renderEffect = if (offset > 0.02f) BlurEffect(8f * density * offset, 8f * density * offset, TileMode.Decal) else null
                        }
                        PreviewStyle.Strip -> {
                            alpha = lerp(1f, 0.45f, offset)
                            renderEffect = if (offset > 0.02f) BlurEffect(12f * density * offset, 12f * density * offset, TileMode.Decal) else null
                        }
                    }
                }
                .semantics { contentDescription = "${if (item.mime.startsWith("video/")) "Film" else "Zdjęcie"} ${page + 1} z ${list.size}" },
            contentAlignment = Alignment.Center,
        ) {
            Page(style, item, isCurrent = page == pager.currentPage, onError = onError)
        }
    }
}

@Composable
private fun Page(style: PreviewStyle, item: GalleryItem, isCurrent: Boolean, onError: (String) -> Unit) {
    val radius = when (style) { PreviewStyle.Cards -> 28.dp; PreviewStyle.Cover -> 18.dp; PreviewStyle.Strip -> 6.dp }
    val shape = RoundedCornerShape(radius)
    when {
        item.availability != GalleryAvailability.Available -> GlassSurface(GlassStyles.Card, shape, Modifier.fillMaxWidth().aspectRatio(0.8f)) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { BasicText(item.availability.label(), style = chatraText(16f, 600)) }
        }
        // Link lub dokument (wejście z galerii): karta z nazwą; otwarcie i udostępnienie są na dolnym pasku.
        !item.mime.startsWith("image/") && !item.mime.startsWith("video/") -> GlassSurface(GlassStyles.Card, shape, Modifier.fillMaxWidth().aspectRatio(1.2f)) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(if (item.isLink) "Link" else "Plik", style = chatraText(13f, 600, color = app.chatra.core.designsystem.theme.ChatraColors.TextSecondary))
                BasicText(item.label, style = chatraText(18f, 700), maxLines = 3)
            }
        }
        item.mime.startsWith("video/") && isCurrent -> key(item.id) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(Color.Black)) {
                VideoPreview(item) { onError("Nie można odtworzyć filmu. Możesz otworzyć go w innej aplikacji.") }
            }
        }
        item.mime.startsWith("video/") -> GlassSurface(GlassStyles.Card, shape, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BasicText("▶ Film", style = chatraText(18f, 700)) }
        }
        else -> {
            val bitmap = rememberMediaBitmap(item, if (isCurrent) 2048 else 1024)
            if (bitmap == null) Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(shape).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                BasicText("Wczytywanie…", style = chatraText(14f, color = Color.White.copy(alpha = 0.8f)))
            } else {
                val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
                Image(bitmap, item.label,
                    Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 0.75f)
                        .then(if (style == PreviewStyle.Strip) Modifier else Modifier.shadow(if (style == PreviewStyle.Cards) 24.dp else 12.dp, shape, clip = false))
                        .clip(shape),
                    contentScale = ContentScale.Fit)
            }
        }
    }
}

/** Pasek miniatur wariantu „Taśma”: zaznaczona ma obrys akcentu, dotknięcie przewija karuzelę. */
@Composable
private fun Filmstrip(pager: PagerState, list: List<GalleryItem>) {
    val scope = rememberCoroutineScope()
    val strip = rememberLazyListState()
    LaunchedEffect(pager.currentPage) { strip.animateScrollToItem((pager.currentPage - 3).coerceAtLeast(0)) }
    GlassSurface(GlassStyles.Dock, RoundedCornerShape(22.dp), Modifier.fillMaxWidth()) {
        LazyRow(state = strip, contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(list, key = { _, item -> item.id.value }) { index, item ->
                val selected = index == pager.currentPage
                Box(Modifier.size(if (selected) 52.dp else 46.dp).clip(RoundedCornerShape(10.dp))
                    .then(if (selected) Modifier.border(2.dp, app.chatra.core.designsystem.theme.ChatraColors.Accent, RoundedCornerShape(10.dp)) else Modifier)
                    .semantics { role = Role.Button; contentDescription = "Pokaż ${index + 1} z ${list.size}" }
                    .pressable({ scope.launch { pager.animateScrollToPage(index) } })) {
                    if (item.mime.startsWith("image/") && item.availability == GalleryAvailability.Available) {
                        rememberMediaBitmap(item, 160)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    } else Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        BasicText(if (item.mime.startsWith("video/")) "▶" else "?", style = chatraText(14f, 700, color = Color.White))
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberMediaBitmap(item: GalleryItem, maxSide: Int): ImageBitmap? {
    val context = LocalContext.current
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
    }
    return bitmap
}

@Composable
private fun VideoPreview(item: GalleryItem, onError: () -> Unit) {
    AndroidView(
        factory = { context -> VideoView(context).apply {
            setMediaController(android.widget.MediaController(context))
            setVideoURI(Uri.parse(item.uri))
            setOnErrorListener { _, _, _ -> onError(); true }
            setOnPreparedListener { seekTo(1) }
            contentDescription = "Film ${item.label}"
        } },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.stopPlayback() },
    )
}

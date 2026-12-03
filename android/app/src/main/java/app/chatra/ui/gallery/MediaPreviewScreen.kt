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
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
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
import kotlin.math.absoluteValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Podgląd zdjęć i filmów rozmowy (wybór właściciela 3.12.2026): karuzela „Pokaz” z dwoma sąsiednimi
 * zdjęciami odwróconymi w głąb, pod nią wyśrodkowany pasek miniatur. Przesunięcie w górę powiększa
 * bieżące zdjęcie do 90% szerokości ekranu, w dół wraca do karuzeli, kolejne w dół zamyka podgląd.
 * Kolejność chronologiczna: starsze w lewo, nowsze w prawo.
 */
private const val MaxMediaPages = 25
private val CarouselPadding = 72.dp
private val StripHeight = 64.dp
private val BarHeight = 56.dp
/** Skala karuzeli na progu zamknięcia: środkowe zdjęcie robi miejsce dla dwóch sąsiednich w całości. */
private const val DismissScale = 0.72f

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
    val files = remember(gallery, context) { GalleryFiles(context, gallery) }
    var selectedId by rememberSaveable(id.value) { mutableStateOf(id.value) }
    var items by remember(id) { mutableStateOf<List<GalleryItem>?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var saveUri by rememberSaveable(id.value) { mutableStateOf<String?>(null) }
    var saveSource by rememberSaveable(id.value) { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable(id.value) { mutableStateOf(false) }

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
        BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1A2033), Color(0xFF070910)))).semantics { paneTitle = "Podgląd załącznika" }) {
            if (list == null || list.isEmpty()) {
                BasicText(if (list == null) "Wczytywanie…" else "Element jest niedostępny. Sprawdź dostęp do wiadomości lub wróć do galerii.",
                    Modifier.align(Alignment.Center).padding(24.dp), style = chatraText(16f, color = Color.White))
                return@BoxWithConstraints
            }
            val start = list.indexOfFirst { it.id.value == selectedId }.coerceAtLeast(0)
            val pager = rememberPagerState(initialPage = start) { list.size }
            LaunchedEffect(pager, list) {
                snapshotFlow { pager.settledPage }.collect { page -> list.getOrNull(page)?.let { selectedId = it.id.value } }
            }
            val current = list.getOrElse(pager.currentPage) { list.first() }
            val density = androidx.compose.ui.platform.LocalDensity.current

            // Układ pionowy: nagłówek, karuzela, pasek miniatur ok. 30% poniżej środka ekranu, przyciski na dole.
            val barTop = maxHeight - chrome.bottom(16.dp) - BarHeight
            val stripTop = minOf(maxHeight * 0.78f, barTop - StripHeight - 14.dp)
            val carouselTop = chrome.top(72.dp)
            val carouselBottom = if (list.size > 1) stripTop - 12.dp else barTop - 12.dp
            val carouselHeight = (carouselBottom - carouselTop).coerceAtLeast(120.dp)
            val pageWidth = maxWidth - CarouselPadding * 2
            // Powiększenie: zdjęcie prawie na całą szerokość ekranu (98%), liczone od jego rzeczywistego kształtu;
            // pionowe zdjęcie rośnie tylko tyle, ile zmieści się między nagłówkiem a przyciskami.
            val ratios = remember(list) { mutableStateMapOf<String, Float>() }
            val ratio = ratios[current.id.value]
            val imageWidth = if (ratio == null) pageWidth else minOf(pageWidth, carouselHeight * ratio)
            val imageHeight = if (ratio == null) pageWidth * 0.75f else imageWidth / ratio
            val expandScale = minOf(maxWidth * 0.98f / imageWidth, (barTop - chrome.top(64.dp) - 8.dp) / imageHeight).coerceAtLeast(1f)
            val centerShift = with(density) { ((chrome.top(72.dp) + barTop) / 2 - (carouselTop + carouselHeight / 2)).toPx() }
            val expand by androidx.compose.animation.core.animateFloatAsState(if (expanded) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 380f), label = "expand")

            // Gest „żywy” w obu osiach: pionowe przeciąganie jest śledzone równolegle z przewijaniem w bok, więc
            // zdjęcie można ściągnąć w dół także w trakcie przesuwania w lewo lub w prawo. W górę powiększa,
            // w dół wraca z powiększenia, a z karuzeli zamyka podgląd. Dotknięcie zdjęcia powiększa lub zmniejsza,
            // dotknięcie sąsiedniego przewija do niego.
            var dragY by remember { mutableFloatStateOf(0f) }
            var exiting by remember { mutableStateOf(false) }
            // Progi w dp (nie w pikselach): na A15 1400 px/s to tylko ok. 530 dp/s, więc szybkie przesunięcie
            // w bok z lekkim zejściem w dół zamykało podgląd. Teraz zamknięcie wymaga wyraźnego ruchu w dół.
            // Próg z zrzutu właściciela (3.12.2026, 18:27): karuzela zmniejszona do ok. 3/4 i przygaszone przyciski.
            val threshold = with(density) { 90.dp.toPx() }
            val expandDistance = with(density) { 80.dp.toPx() }
            val minFlingDistance = with(density) { 48.dp.toPx() }
            // Z powiększenia wychodzi się lekkim ruchem w dół (bez oporu, krótka droga).
            val expandedExit = with(density) { 28.dp.toPx() }
            val expandedFling = with(density) { 16.dp.toPx() }
            val flingVelocity = with(density) { 1600.dp.toPx() }
            val activation = with(density) { 22.dp.toPx() }
            val exclusionBand = with(density) { 200.dp.toPx() }
            val sideVelocity = with(density) { 700.dp.toPx() }
            val screenHeight = with(density) { maxHeight.toPx() }
            val gestureScope = rememberCoroutineScope()
            val touchSlop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
            fun animateDrag(to: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>, then: () -> Unit = {}) {
                gestureScope.launch { androidx.compose.animation.core.animate(dragY, to, animationSpec = spec) { value, _ -> dragY = value }; then() }
            }
            /**
             * Decyzja po puszczeniu: liczy się przebyta droga albo szybki, wyraźnie pionowy ruch (prędkość pionowa
             * większa niż pozioma i co najmniej 48 dp drogi). Gest głównie w bok nigdy nie zamyka podglądu.
             */
            fun settle(vx: Float, vy: Float, dx: Float) {
                val verticalFling = kotlin.math.abs(vy) > flingVelocity && kotlin.math.abs(vy) > kotlin.math.abs(vx) * 1.3f
                val sideways = kotlin.math.abs(dx) > kotlin.math.abs(dragY) * 1.6f
                val up = !sideways && (dragY < -expandDistance || (verticalFling && vy < 0 && dragY < -minFlingDistance))
                val down = !sideways && if (expanded) dragY > expandedExit || (vy > flingVelocity * 0.5f && dragY > expandedFling)
                    else dragY > threshold || (verticalFling && vy > 0 && dragY > minFlingDistance)
                val back = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.85f, stiffness = 380f)
                when {
                    up && !expanded -> { expanded = true; animateDrag(0f, back) }
                    down && expanded -> { expanded = false; animateDrag(0f, back) }
                    down -> {
                        // Zdjęcie odjeżdża w dół i gaśnie, dopiero potem zamykamy ekran (bez szarpnięcia przejścia).
                        exiting = true
                        animateDrag(screenHeight * 0.6f, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) { onBack() }
                    }
                    else -> animateDrag(0f, back)
                }
            }
            fun tap(x: Float, width: Float) {
                val padding = with(density) { CarouselPadding.toPx() }
                when {
                    expanded -> expanded = false
                    x < padding && pager.currentPage > 0 -> gestureScope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                    x > width - padding && pager.currentPage < list.lastIndex -> gestureScope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    else -> expanded = true
                }
            }
            // Postęp ściągania osiąga 1 dokładnie na progu zamknięcia: wtedy widać całe sąsiednie zdjęcia i telefon wibruje.
            val dismissProgress = { (dragY / threshold).coerceIn(0f, 1f) * (1f - expand) }
            val chromeAlpha = { if (exiting) 0f else 1f - dismissProgress() * 0.55f }
            val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
            var armed by remember { mutableStateOf(false) }

            Carousel(
                pager, list, carouselTop, maxHeight - carouselBottom, dismissProgress,
                pageTransform = { page ->
                    if (page == pager.currentPage) {
                        val scale = lerp(1f, expandScale, expand)
                        scaleX *= scale; scaleY *= scale
                        translationY += centerShift * expand
                    } else alpha *= 1f - expand
                },
                modifier = Modifier
                    .systemGestureExclusion { coordinates ->
                        // Nawigacja gestami: przesunięcie zaczęte przy krawędzi nad zdjęciami ma przewijać karuzelę,
                        // a nie robić systemowe „Wstecz”. Android pozwala wyłączyć do 200 dp wysokości na krawędź.
                        val band = exclusionBand.coerceAtMost(coordinates.size.height.toFloat())
                        val top = (coordinates.size.height - band) / 2f
                        androidx.compose.ui.geometry.Rect(0f, top, coordinates.size.width.toFloat(), top + band)
                    }
                    .graphicsLayer {
                        // Cała karuzela idzie za palcem: także sąsiednie zdjęcia w trakcie przewijania w bok.
                        val shrink = lerp(1f, DismissScale, dismissProgress())
                        translationY = dragY * (if (expanded) 0.8f else 0.45f)
                        scaleX = shrink; scaleY = shrink
                        alpha = if (exiting) (1f - dragY / (screenHeight * 0.6f)).coerceIn(0f, 1f) else 1f
                    }
                    .pointerInput(list, expanded) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var vertical = false
                            var horizontal = false
                            var moved = false
                            var startY = 0f
                            var startX = 0f
                            var applied = 0f
                            var last = down
                            // Przewijanie w bok prowadzimy sami: jeden gest zmienia zdjęcie najwyżej o jedno, nawet gdy
                            // palec przejedzie cały ekran (strona karuzeli jest węższa niż ekran, więc pager przeskakiwał o dwa).
                            // Nowe dotknięcie łapie zdjęcie w trakcie animacji; animacji zamykania nie przerywamy.
                            if (!exiting) gestureScope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
                            val startPage = pager.currentPage
                            val pageSize = (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing).toFloat().coerceAtLeast(1f)
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.size > 1) { moved = true; break }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                last = change
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (!moved && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) moved = true
                                // Pion włącza się dopiero przy wyraźnym ruchu w górę lub w dół (22 dp i kąt ponad ok. 35°);
                                // potem zdjęcie dalej idzie za palcem także przy jednoczesnym przesuwaniu w bok.
                                if (!vertical && kotlin.math.abs(dy) > (if (expanded) touchSlop else activation) && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 0.7f) { vertical = true; startY = (if (dy > 0) touchSlop else -touchSlop) - dragY }
                                if (!horizontal && !expanded && kotlin.math.abs(dx) > touchSlop && kotlin.math.abs(dx) >= kotlin.math.abs(dy) * 0.6f) { horizontal = true; startX = dx }
                                if (vertical && !exiting) {
                                    dragY = (dy - startY).let { if (expanded && it < 0f) it * 0.25f else it }
                                    // Wibracja w chwili, gdy puszczenie palca zamknie podgląd (i gdy próg zostanie cofnięty).
                                    val nowArmed = !expanded && dragY > threshold
                                    if (nowArmed != armed) {
                                        armed = nowArmed
                                        if (nowArmed) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate)
                                    }
                                }
                                if (horizontal && !exiting) {
                                    // Brzegi listy stawiają lekki opór; poza tym zdjęcie idzie dokładnie za palcem.
                                    val limitBack = if (startPage > 0) pageSize else pageSize * 0.15f
                                    val limitNext = if (startPage < list.lastIndex) pageSize else pageSize * 0.15f
                                    val target = (dx - startX).coerceIn(-limitNext, limitBack)
                                    pager.dispatchRawDelta(-(target - applied))
                                    applied = target
                                    change.consume()
                                }
                                if (!change.pressed) break
                            }
                            if (exiting) return@awaitEachGesture
                            val velocity = tracker.calculateVelocity()
                            if (horizontal) {
                                // Następne zdjęcie: przesunięcie o ponad 22% strony albo szybki rzut w bok.
                                val fast = kotlin.math.abs(velocity.x) > sideVelocity && kotlin.math.abs(velocity.x) > kotlin.math.abs(velocity.y)
                                val targetPage = when {
                                    (applied < -pageSize * 0.22f || (fast && velocity.x < 0 && applied < 0)) && startPage < list.lastIndex -> startPage + 1
                                    (applied > pageSize * 0.22f || (fast && velocity.x > 0 && applied > 0)) && startPage > 0 -> startPage - 1
                                    else -> startPage
                                }
                                gestureScope.launch { pager.animateScrollToPage(targetPage, animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 320f)) }
                            }
                            when {
                                vertical -> settle(velocity.x, velocity.y, last.position.x - down.position.x)
                                !moved && last.uptimeMillis - down.uptimeMillis < 400 -> tap(down.position.x, size.width.toFloat())
                                dragY != 0f -> animateDrag(0f, androidx.compose.animation.core.spring(stiffness = 500f))
                            }
                        }
                    }
                    .semantics {
                        stateDescription = if (expanded) "Powiększone" else "Karuzela"
                        customActions = listOf(
                            if (expanded) CustomAccessibilityAction("Zmniejsz zdjęcie") { expanded = false; true }
                            else CustomAccessibilityAction("Powiększ zdjęcie") { expanded = true; true },
                            CustomAccessibilityAction("Następne zdjęcie") { if (pager.currentPage < list.lastIndex) gestureScope.launch { pager.animateScrollToPage(pager.currentPage + 1) }; true },
                            CustomAccessibilityAction("Poprzednie zdjęcie") { if (pager.currentPage > 0) gestureScope.launch { pager.animateScrollToPage(pager.currentPage - 1) }; true },
                            CustomAccessibilityAction("Zamknij podgląd") { onBack(); true },
                        )
                    },
                onRatio = { id, value -> ratios[id] = value },
            ) { error = it }

            // Nagłówek: powrót po lewej, licznik dokładnie na środku ekranu.
            Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = chrome.top(10.dp)).height(48.dp).graphicsLayer { alpha = chromeAlpha().coerceIn(0f, 1f) }) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć", onBack, size = 48.dp, modifier = Modifier.align(Alignment.CenterStart))
                GlassSurface(GlassStyles.DayChip, RoundedCornerShape(18.dp), Modifier.align(Alignment.Center)) {
                    BasicText("${pager.currentPage + 1} z ${list.size}", Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = chatraText(15f, 600))
                }
            }

            if (list.size > 1) Box(
                Modifier.fillMaxWidth().padding(top = stripTop).height(StripHeight).padding(horizontal = 12.dp)
                    .graphicsLayer { alpha = ((1f - expand) * chromeAlpha()).coerceIn(0f, 1f); translationY = 40f * density.density * expand },
                contentAlignment = Alignment.TopCenter,
            ) { if (expand < 0.99f) Filmstrip(pager, list) }

            error?.let {
                GlassSurface(GlassStyles.Card, RoundedCornerShape(16.dp), Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight - barTop + 10.dp)) {
                    BasicText(it, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(14f))
                }
            }
            ActionBar(
                current, busy,
                onShare = { open(true) }, onSave = { saveFile(current) }, onOpen = { open(false) },
                onSource = { runAction { onSource((gallery.find(conversation, activeId) ?: error("source_unavailable")).source) } },
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = chrome.bottom(16.dp))
                    .graphicsLayer { alpha = chromeAlpha().coerceIn(0f, 1f) },
            )
        }
    }
}

/**
 * Przyciski osobno jak w iOS: udostępnianie w kółku po lewej, „Zapisz” i „Otwórz” w jednej kapsule
 * pośrodku, przejście do rozmowy w kółku po prawej. Każdy element ma własne szkło.
 */
@Composable
private fun ActionBar(current: GalleryItem, busy: Boolean, onShare: () -> Unit, onSave: () -> Unit, onOpen: () -> Unit, onSource: () -> Unit, modifier: Modifier) {
    val available = current.availability == GalleryAvailability.Available && !busy
    Row(modifier.fillMaxWidth().height(BarHeight), verticalAlignment = Alignment.CenterVertically) {
        GlassCircleButton(ChatraIcons.Share, if (current.isLink) "Udostępnij link" else "Udostępnij", { if (available) onShare() }, size = BarHeight)
        Spacer(Modifier.weight(1f))
        GlassSurface(GlassStyles.Control, RoundedCornerShape(BarHeight / 2), Modifier.height(BarHeight), shadows = listOf(Shadows.Control)) {
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                if (!current.isLink) {
                    CapsuleAction(ChatraIcons.Download, "Zapisz", available, onSave)
                    Box(Modifier.width(0.5.dp).height(26.dp).background(app.chatra.core.designsystem.theme.ChatraColors.Ink07))
                }
                CapsuleAction(ChatraIcons.External, if (current.isLink) "Otwórz link" else "Otwórz", available, onOpen)
            }
        }
        Spacer(Modifier.weight(1f))
        GlassCircleButton(ChatraIcons.Chat, "Pokaż w rozmowie", { if (!busy) onSource() }, size = BarHeight)
    }
}

@Composable
private fun CapsuleAction(icon: app.chatra.core.designsystem.icon.ChatraIcon, label: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) app.chatra.core.designsystem.theme.ChatraColors.TextPrimary else app.chatra.core.designsystem.theme.ChatraColors.TextSecondary.copy(alpha = 0.5f)
    Row(Modifier.fillMaxHeight().semantics(mergeDescendants = true) { role = Role.Button; if (!enabled) disabled() }.pressable(onClick, enabled).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        app.chatra.core.designsystem.icon.Icon(icon, 20.dp, tint, 2f)
        BasicText(label, style = chatraText(15f, 600, color = tint))
    }
}

/** Cover Flow: bieżące zdjęcie płasko na środku, po jednym sąsiednim z każdej strony odwróconym w głąb. */
@Composable
private fun Carousel(
    pager: PagerState, list: List<GalleryItem>, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp, dismiss: () -> Float,
    pageTransform: androidx.compose.ui.graphics.GraphicsLayerScope.(Int) -> Unit, modifier: Modifier,
    onRatio: (String, Float) -> Unit = { _, _ -> }, onError: (String) -> Unit,
) {
    // Pager jest szerszy niż ekran (po pół ekranu z każdej strony), bo przycina strony do własnych granic.
    // Przy ściąganiu w dół cała karuzela maleje i bez tego zapasu boczne zdjęcia byłyby ucięte.
    BoxWithConstraints(modifier.fillMaxSize().padding(top = top, bottom = bottom), contentAlignment = Alignment.Center) {
        val extra = maxWidth / 2
        val screenWidth = constraints.maxWidth.toFloat()
        // Odstępy w pikselach liczone tutaj: w graphicsLayer gęstość bywa 1, więc dp wychodziły za małe.
        val unfoldGap = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toPx() }
        val unfoldMargin = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
        HorizontalPager(
            pager, Modifier.requiredWidth(maxWidth + extra * 2).fillMaxHeight(),
            contentPadding = PaddingValues(horizontal = CarouselPadding + extra), beyondViewportPageCount = 1, userScrollEnabled = false,
            key = { list[it].id.value },
        ) { page ->
            val item = list[page]
            val far = (pager.currentPage - page).absoluteValue > 1
            Box(
                Modifier.fillMaxSize()
                    .zIndex(-(pager.currentPage - page).absoluteValue.toFloat())
                    .graphicsLayer {
                        val signed = pager.currentPage - page + pager.currentPageOffsetFraction
                        val offset = signed.absoluteValue.coerceIn(0f, 1f)
                        // Ściąganie w dół (p → 1) rozkłada sąsiednie zdjęcia płasko i ostro, w całości na ekranie.
                        val p = dismiss()
                        // Układ na progu liczony od ekranu: środkowe zdjęcie w skali DismissScale, obok z odstępem
                        // po jednym sąsiednim tak dużym, żeby zmieściło się w całości z marginesem od krawędzi.
                        val pageWidth = size.width
                        val gap = unfoldGap
                        val margin = unfoldMargin
                        // Rozmiar sąsiednich zdjęć liczony z bieżącej skali karuzeli, więc w żadnej chwili nie wychodzą
                        // poza ekran; rozkładają się szybko (pełne już w połowie drogi do progu).
                        val now = lerp(1f, DismissScale, p)
                        val fit = ((screenWidth / 2f - margin - gap - now * pageWidth / 2f) / (now * pageWidth)).coerceIn(0.2f, 0.8f)
                        val unfolded = pageWidth - (pageWidth / 2f + gap / now + fit * pageWidth / 2f)
                        val e = androidx.compose.animation.core.FastOutSlowInEasing.transform((p / 0.5f).coerceIn(0f, 1f))
                        val scale = lerp(1f, lerp(0.8f, fit, e), offset)
                        scaleX = scale; scaleY = scale
                        rotationY = 42f * signed.coerceIn(-1f, 1f) * (1f - e)
                        cameraDistance = 14f * density
                        translationX = lerp(pageWidth * 0.22f, unfolded, e) * signed.coerceIn(-1f, 1f)
                        alpha = if (signed.absoluteValue > 1.5f) 0f else lerp(1f, lerp(0.72f, 0.95f, e), offset)
                        val blur = 8f * density * offset * (1f - e)
                        renderEffect = if (blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
                        pageTransform(page)
                    }
                    .then(if (far) Modifier.clearAndSetSemantics {} else Modifier.semantics {
                        contentDescription = "${if (item.mime.startsWith("video/")) "Film" else "Zdjęcie"} ${page + 1} z ${list.size}"
                    }),
                contentAlignment = Alignment.Center,
            ) {
                Page(item, isCurrent = page == pager.currentPage, onError = onError) { ratio -> onRatio(item.id.value, ratio) }
            }
        }
    }
}

@Composable
private fun Page(item: GalleryItem, isCurrent: Boolean, onError: (String) -> Unit, onRatio: (Float) -> Unit = {}) {
    val shape = RoundedCornerShape(18.dp)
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
                LaunchedEffect(ratio) { onRatio(ratio) }
                Image(bitmap, item.label,
                    Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 0.75f).shadow(12.dp, shape, clip = false).clip(shape),
                    contentScale = ContentScale.Fit)
            }
        }
    }
}

/** Wyśrodkowany pasek miniatur: szerokość według liczby zdjęć, bieżąca miniatura na środku paska. */
@Composable
private fun Filmstrip(pager: PagerState, list: List<GalleryItem>) {
    val scope = rememberCoroutineScope()
    val strip = rememberLazyListState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(pager.currentPage) {
        val viewport = strip.layoutInfo.viewportSize.width
        val item = with(density) { 52.dp.roundToPx() }
        strip.animateScrollToItem(pager.currentPage, -(viewport / 2 - item / 2).coerceAtLeast(0))
    }
    GlassSurface(GlassStyles.Dock, RoundedCornerShape(22.dp), Modifier.height(StripHeight)) {
        LazyRow(Modifier.fillMaxHeight(), state = strip, contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            itemsIndexed(list, key = { _, item -> item.id.value }) { index, item ->
                val selected = index == pager.currentPage
                Box(Modifier.size(if (selected) 50.dp else 42.dp).clip(RoundedCornerShape(10.dp))
                    .then(if (selected) Modifier.border(2.dp, app.chatra.core.designsystem.theme.ChatraColors.Accent, RoundedCornerShape(10.dp)) else Modifier)
                    .graphicsLayer { alpha = if (selected) 1f else 0.7f }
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
    val bitmap by produceState(app.chatra.ui.common.ImageCache.get(item.uri, maxSide), item.id, item.uri, maxSide) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(item.uri))) { decoder, info, _ ->
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.asImageBitmap()
            }.getOrNull()?.also { app.chatra.ui.common.ImageCache.put(item.uri, maxSide, it) }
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

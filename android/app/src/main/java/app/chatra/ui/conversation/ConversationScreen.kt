package app.chatra.ui.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.heading
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.Avatar
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.component.cssShadow
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.component.topHighlight
import app.chatra.core.designsystem.glass.cssLinearGradient
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.ChatraType
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.designsystem.theme.cssBorder
import app.chatra.core.model.DeliveryStatus
import app.chatra.core.model.Direction
import app.chatra.core.model.Message
import app.chatra.core.model.SimChoice
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.LocalContainer
import app.chatra.ui.common.LocalClock
import app.chatra.ui.common.PolishDates
import app.chatra.ui.common.avatarFor
import app.chatra.ui.common.formatDaySeparator
import java.time.LocalDate
import kotlin.math.ceil

private const val ContentTop = 108
private const val ContentBottom = 150

/** S03 Rozmowa. */
@Composable
fun ConversationScreen(
    model: ConversationViewModel,
    onBack: () -> Unit,
    onDetails: () -> Unit,
    onExtras: () -> Unit,
    onPickSim: () -> Unit,
    target: app.chatra.core.model.MessageRef? = null,
    onMedia: (app.chatra.core.model.AttachmentId) -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    val chrome = LocalChrome.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current.density
    val nativeDrafts = !LocalContainer.current.isDemo
    val reference = LocalContainer.current.referenceFrame
    val savedDrafts by model.savedDrafts.collectAsStateWithLifecycle()
    val caller = rememberCaller(state.summary)
    var draftPicker by remember { mutableStateOf(false) }
    var composerHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(48) }
    val top = maxOf(chrome.top(50.dp) + (ContentTop - 50).dp, chrome.top(50.dp) + headerHeight.dp + 10.dp)
    val bottom = maxOf(chrome.bottom(26.dp) + (ContentBottom - 26).dp, chrome.bottom(26.dp) + composerHeight.dp + 12.dp)
    ChatraScreen(
        Backgrounds.Conversation,
        floating = {
            if (!reference) ScrollEdges(top, bottom)
            Header(state, caller, { model.leave(onBack) }, onDetails, Modifier.align(Alignment.TopStart).padding(top = chrome.top(50.dp), start = 12.dp, end = 12.dp).onSizeChanged { headerHeight = (it.height / density).toInt() })
            Composer(state, model, caller, onExtras, onPickSim, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = chrome.bottom(26.dp)).onSizeChanged { composerHeight = (it.height / density).toInt() })
        },
    ) {
        val list = rememberLazyListState()
        // CH070: migawka pierwszej nieprzeczytanej przy otwarciu (bez celu z wyszukiwania lub galerii).
        var unreadKey by rememberSaveable(target) { mutableStateOf<String?>(null) }
        var unreadCount by rememberSaveable(target) { mutableIntStateOf(0) }
        var unreadResolved by rememberSaveable(target) { mutableStateOf(target != null) }
        var unreadPositioned by rememberSaveable(target) { mutableStateOf(target != null) }
        var unreadPages by rememberSaveable(target) { mutableIntStateOf(0) }
        LaunchedEffect(state.summary, state.messages, state.hasOlder, state.history) {
            val summary = state.summary
            if (unreadResolved || summary == null || state.history != app.chatra.core.model.HistoryStatus.Ready) return@LaunchedEffect
            when (val anchor = unreadAnchor(state.messages, summary.unreadCount, state.hasOlder, unreadPages, summary.markedUnread)) {
                UnreadAnchor.LoadOlder -> { unreadPages++; model.loadOlder() }
                UnreadAnchor.None -> { unreadResolved = true; unreadPositioned = true }
                is UnreadAnchor.At -> { unreadKey = "m-${anchor.ref}"; unreadCount = anchor.count; unreadResolved = true }
            }
        }
        val rows = remember(state.messages, unreadKey, unreadCount) { buildRows(state.messages, unreadKey, unreadCount) }
        val reversedRows = remember(rows) { rows.asReversed() }
        val messagesByKey = remember(rows) { rows.filterIsInstance<Row.Bubble>().associate { it.key to it.message } }
        // Po wysłaniu lista zjeżdża do najnowszej wiadomości; przy przychodzącej tylko wtedy, gdy użytkownik już jest na dole.
        val newest = remember(reversedRows) { reversedRows.firstOrNull { it is Row.Bubble } as Row.Bubble? }
        var lastNewest by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(newest?.key) {
            val current = newest ?: return@LaunchedEffect
            val previous = lastNewest
            lastNewest = current.key
            if (previous == null || previous == current.key) return@LaunchedEffect
            if (current.message.direction == Direction.Outgoing || list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0)
        }
        var targetDismissed by rememberSaveable(target) { mutableStateOf(false) }
        val activeTarget = target.takeUnless { targetDismissed }
        var anchored by rememberSaveable(target) { mutableStateOf(false) }
        val missingTarget = activeTarget != null && state.summary != null && !state.busy && !state.hasOlder &&
            state.history == app.chatra.core.model.HistoryStatus.Ready && reversedRows.none { it is Row.Bubble && it.message.ref == activeTarget }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val dividerIndex = remember(reversedRows) { reversedRows.indexOfFirst { it is Row.UnreadDivider } }
        LaunchedEffect(unreadResolved, unreadPositioned, dividerIndex) {
            if (!unreadResolved || unreadPositioned || dividerIndex < 0) return@LaunchedEffect
            snapshotFlow { list.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
            if (!dividerFullyVisible(list, dividerIndex)) scrollDividerToTop(list, dividerIndex)
            unreadPositioned = true
        }
        val readyToMark = if (activeTarget == null) unreadPositioned else anchored && !missingTarget
        LaunchedEffect(list, reversedRows, lifecycle, activeTarget, anchored, missingTarget, readyToMark) {
            if (readyToMark) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                snapshotFlow {
                    val layout = list.layoutInfo
                    // Pod szkłem nagłówka i paska treść jest rozmyta: liczy się tylko obszar między nimi.
                    val end = layout.viewportEndOffset - layout.afterContentPadding
                    val viewport = end
                    layout.visibleItemsInfo.filter { viewport > 0 && minOf(it.offset + it.size, end) - maxOf(it.offset, 0) >= minOf(it.size, viewport / 2) }
                        .mapNotNull { messagesByKey[it.key] }
                        .filter { it.direction == Direction.Incoming }.map { it.ref }.toSet()
                }.distinctUntilChanged().collect { if (it.isNotEmpty()) model.onShown(it) }
            }
        }
        LaunchedEffect(activeTarget, reversedRows, state.hasOlder) {
            if (activeTarget != null && !anchored) {
                val index = reversedRows.indexOfFirst { it is Row.Bubble && it.message.ref == activeTarget }
                if (index >= 0) { list.scrollToItem(index); anchored = true }
                else if (state.hasOlder) model.loadOlder()
            }
        }
        // Plansza referencyjna (CH006/CH055) przycina historię do obszaru 108…(844−150). W aplikacji historia
        // przewija się pod szklanym nagłówkiem i paskiem wpisywania (uwaga właściciela 3.12.2026).
        LazyColumn(
            if (reference) Modifier.fillMaxSize().padding(top = top, bottom = bottom).clipToBounds() else Modifier.fillMaxSize(),
            state = list,
            flingBehavior = app.chatra.ui.common.rememberChatraFling(),
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(if (app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.compact) 3.dp else 6.dp, Alignment.Bottom),
            contentPadding = if (reference) androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)
                else androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = top, bottom = bottom),
        ) {
            if (missingTarget) item("missing-source") {
                Column {
                    BasicText("Wiadomość źródłowa jest niedostępna. Mogła zostać usunięta.", style = ChatraType.Preview)
                    app.chatra.ui.common.TextAction("Pokaż najnowsze", {
                        scope.launch { list.scrollToItem(0); targetDismissed = true }
                    }, Modifier.heightIn(min = 48.dp))
                }
            }
            // CH071: skrót lub powiadomienie mogą wskazywać rozmowę, której już nie ma.
            if (state.history == app.chatra.core.model.HistoryStatus.Ready && state.summary == null && !state.busy) item("unavailable") {
                Column {
                    BasicText("Ta rozmowa jest niedostępna. Mogła zostać przeniesiona do kosza albo usunięta.", style = ChatraType.Preview)
                    app.chatra.ui.common.TextAction("Wróć do skrzynki", { model.leave(onBack) }, Modifier.heightIn(min = 48.dp))
                }
            }
            items(reversedRows, key = { it.key }) { row -> RowContent(row, state, model, onMedia) }
            if (state.summary?.blocked == true) item("blocked") { BasicText("Nadawca zablokowany lokalnie. Historia zachowana, powiadomienia wyłączone. Odblokuj w szczegółach rozmowy lub ustawieniach.", style = ChatraType.Preview) }
            if (nativeDrafts) item("drafts") { app.chatra.ui.common.TextAction("Szkice", { draftPicker = true }) }
            if (state.hasOlder) item("older") { app.chatra.ui.common.TextAction("Wczytaj wcześniejsze wiadomości", model::loadOlder) }
        }
        val dividerAbove by remember(list, dividerIndex) {
            androidx.compose.runtime.derivedStateOf {
                val info = list.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull { it.offset < info.viewportEndOffset - info.afterContentPadding }?.index ?: -1
                dividerIndex >= 0 && last in 0 until dividerIndex
            }
        }
        if (unreadPositioned && dividerAbove) {
            GlassSurface(GlassStyles.DayChip, RoundedCornerShape(18.dp), Modifier.align(Alignment.TopCenter).padding(top = top + 6.dp)) {
                app.chatra.ui.common.TextAction("Pierwsza nieprzeczytana ↑", { scope.launch { scrollDividerToTop(list, dividerIndex) } }, Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp))
            }
        }
    }
    caller.Picker()
    if (draftPicker) {
        val choices = savedDrafts.filter { it.conversationId == state.summary?.id && (it.text.isNotEmpty() || it.attachmentIds.isNotEmpty()) }
        app.chatra.ui.common.ChoiceDialog("Szkice rozmowy", choices.map { it.text.take(80) }.ifEmpty { listOf("Brak zapisanych szkiców") },
            { index -> choices.getOrNull(index)?.let(model::restore) }, { draftPicker = false })
    }
}

private sealed interface Row {
    val key: String
    data class Day(val date: LocalDate, val first: Boolean) : Row { override val key = "day-$date" }
    data class UnreadDivider(val count: Int) : Row { override val key = "unread-divider" }
    data class Bubble(val message: Message, val showStatus: Boolean) : Row { override val key = "m-${message.ref}" }
}

private fun buildRows(messages: List<Message>, unreadKey: String? = null, unreadCount: Int = 0): List<Row> {
    val out = mutableListOf<Row>()
    var day: LocalDate? = null
    messages.forEachIndexed { i, m ->
        val d = m.timestamp.atZone(java.time.ZoneId.of("Europe/Warsaw")).toLocalDate()
        if (d != day) {
            out += Row.Day(d, day == null)
            day = d
        }
        if (unreadKey != null && "m-${m.ref}" == unreadKey) out += Row.UnreadDivider(unreadCount)
        val next = messages.getOrNull(i + 1)
        // Status pod ostatnią wysłaną w ciągu o tym samym stanie (jak na planszy).
        val show = m.direction == Direction.Outgoing && (next == null || next.direction == Direction.Incoming || next.status != m.status)
        out += Row.Bubble(m, show)
    }
    return out
}

@Composable
private fun RowContent(row: Row, state: ConversationState, model: ConversationViewModel, onMedia: (app.chatra.core.model.AttachmentId) -> Unit) {
    when (row) {
        is Row.UnreadDivider -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(1.dp).background(ChatraColors.Accent.copy(alpha = .5f)))
            BasicText(unreadLabel(row.count).replaceFirstChar { it.uppercase() }, style = chatraText(12f, 700, color = ChatraColors.Accent))
            Box(Modifier.weight(1f).height(1.dp).background(ChatraColors.Accent.copy(alpha = .5f)))
        }
        is Row.Day -> Box(Modifier.fillMaxWidth().padding(top = if (row.first) 0.dp else 6.dp), contentAlignment = Alignment.Center) {
            GlassSurface(GlassStyles.DayChip, RoundedCornerShape(12.dp)) {
                BasicText(formatDaySeparator(row.date, LocalClock.current), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = chatraText(12f, 600, color = ChatraColors.TextTertiary))
            }
        }
        is Row.Bubble -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val m = row.message
            // Sama głosówka nie dostaje pustego dymka tekstu: odtwarzacz jest dymkiem.
            val voiceOnly = m.hd == null && m.body.isEmpty() && m.attachments.isNotEmpty() && m.attachments.all { it.mimeType.startsWith("audio/") }
            if (!voiceOnly) MessageBubble(m, onMedia)
            if (m.hd == null) Box(Modifier.fillMaxWidth(), contentAlignment = if (m.direction == Direction.Incoming) Alignment.CenterStart else Alignment.CenterEnd) {
                AttachmentCollage(m.attachments, onMedia, outgoing = m.direction != Direction.Incoming)
            }
            if (row.showStatus || row.message.status in setOf(DeliveryStatus.Failed, DeliveryStatus.PendingUndo, DeliveryStatus.Uncertain, DeliveryStatus.PartiallySent)) {
                Status(row.message, state, model)
            }
        }
    }
}

/**
 * CH071: długie przytrzymanie dymka z tekstem — kopiowanie (oznaczone jako poufne dla schowka)
 * i udostępnienie przez Sharesheet tylko tej jednej wiadomości.
 */
@Composable
private fun Modifier.messageActions(m: Message): Modifier {
    if (m.body.isEmpty()) return this
    val context = androidx.compose.ui.platform.LocalContext.current
    val popover = app.chatra.ui.common.LocalPopover.current
    var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val share = {
        runCatching {
            context.startActivity(android.content.Intent.createChooser(
                android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, m.body),
                "Udostępnij wiadomość",
            ))
        }
        Unit
    }
    val open = {
        // Menu wyrasta z dymka: przy wiadomości przychodzącej od lewej, przy wysłanej od prawej krawędzi.
        popover.show(bounds, listOf(
            app.chatra.ui.common.PopoverItem("Kopiuj tekst") { copyMessage(context, m.body) },
            app.chatra.ui.common.PopoverItem("Udostępnij…") { share() },
        ), placement = if (m.direction == Direction.Incoming) app.chatra.ui.common.PopoverPlacement.BelowStart else app.chatra.ui.common.PopoverPlacement.BelowEnd)
    }
    return this
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .pointerInput(m.ref) { detectTapGestures(onLongPress = { open() }) }
        .semantics {
            onLongClick("Działania wiadomości") { open(); true }
            customActions = listOf(
                CustomAccessibilityAction("Kopiuj tekst") { copyMessage(context, m.body); true },
                CustomAccessibilityAction("Udostępnij wiadomość") { share(); true },
            )
        }
}

private fun copyMessage(context: android.content.Context, text: String) {
    val clip = android.content.ClipData.newPlainText("Wiadomość", text)
    // Kody i treści SMS nie pojawiają się w podglądzie schowka (Android 13+).
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
}

@Composable
private fun MessageBubble(m: Message, onMedia: (app.chatra.core.model.AttachmentId) -> Unit) {
    val square = app.chatra.ui.appearance.LocalConversationStyle.current?.bubbles == app.chatra.core.model.BubbleStyle.SoftSquare
    val radius = if (square) 12.dp else 20.dp
    val tail = if (square) 4.dp else 6.dp
    val incoming = m.direction == Direction.Incoming
    val border = cssBorder()
    val errorBorder = cssBorder(1.5f)
    Box(Modifier.fillMaxWidth(), contentAlignment = if (incoming) Alignment.CenterStart else Alignment.CenterEnd) {
        when {
            m.hd != null -> HdCard(m, onMedia)
            incoming -> GlassSurface(GlassStyles.Bubble, RoundedCornerShape(radius, radius, radius, tail), Modifier.widthIn(max = 298.dp + border * 2).messageActions(m), shadows = listOf(Shadows.Bubble)) {
                BasicText(m.body, Modifier.padding(horizontal = 14.dp + border, vertical = 9.dp + border), style = chatraText(16f, lineHeight = 21f))
            }
            m.status == DeliveryStatus.Failed -> {
                val shape = RoundedCornerShape(radius, radius, tail, radius)
                BasicText(
                    m.body,
                    Modifier.widthIn(max = 296.dp + errorBorder * 2).messageActions(m).clip(shape).background(ChatraColors.white(0.7f)).border(errorBorder, ChatraColors.Error, shape)
                        .padding(horizontal = 13.dp + errorBorder, vertical = 8.dp + errorBorder),
                    style = chatraText(16f, lineHeight = 21f),
                )
            }
            else -> {
                val shape = RoundedCornerShape(radius, radius, tail, radius)
                BasicText(
                    m.body,
                    Modifier.widthIn(max = 298.dp)
                        .messageActions(m)
                        .alpha(if (m.status == DeliveryStatus.PendingUndo) 0.62f else 1f)
                        .then(if (m.status == DeliveryStatus.PendingUndo) Modifier else Modifier.cssShadow(shape, Shadows.BubbleOut))
                        .clip(shape).background(ChatraColors.Accent)
                        .then(if (m.status == DeliveryStatus.PendingUndo) Modifier else Modifier.topHighlight(shape, ChatraColors.white(0.35f)))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    style = chatraText(16f, lineHeight = 21f, color = Color.White),
                )
            }
        }
    }
}

/** Karta HD szerokości 248: trzy miniatury (+N), plakietka „HD” w wadze 700 (G01). */
@Composable
private fun HdCard(m: Message, onMedia: (app.chatra.core.model.AttachmentId) -> Unit) {
    val hd = m.hd ?: return
    if (hd.envelopeId != null) { LiveHdCard(m, onMedia); return }
    val tiles = listOf(
        Triple(Color(0xFFF3C6A8), Color(0xFFC98E7A), RoundedCornerShape(16.dp, 6.dp, 6.dp, 6.dp)),
        Triple(Color(0xFFA9C7E8), Color(0xFF6C8FB8), RoundedCornerShape(6.dp)),
        Triple(Color(0xFFC9D8B0), Color(0xFF8DA674), RoundedCornerShape(6.dp, 16.dp, 6.dp, 6.dp)),
    )
    GlassSurface(GlassStyles.HdCard, RoundedCornerShape(22.dp), Modifier.width(248.dp), shadows = listOf(Shadows.HdCard)) {
        Column(Modifier.padding(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tiles.forEachIndexed { i, (a, b, shape) ->
                    val more = hd.itemCount - 3
                    val label = if (i == 2 && more > 0) "Zdjęcie 3 i jeszcze $more" else "Zdjęcie ${i + 1}"
                    Box(
                        Modifier.weight(1f).height(76.dp).clip(shape)
                            .drawGradient(150f, a, b)
                            .pressable({ m.attachments.getOrNull(i)?.id?.let(onMedia) })
                            .semantics { role = Role.Image; contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (i == 2 && more > 0) {
                            // CSS text-shadow: 0 1px 4px rgba(0,0,0,0.45)
                            val px = LocalDensity.current.density
                            BasicText("+$more", style = chatraText(17f, 700, color = Color.White).copy(shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, px), 4f * px)))
                        }
                    }
                }
            }
            Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HdBadge()
                Column(Modifier.weight(1f)) {
                    BasicText("${hd.itemCount} ${photosWord(hd.itemCount)} · oryginał", style = chatraText(14f, 600))
                    BasicText("${formatMegabytes(hd.totalBytes)} · przesłano przez internet", style = chatraText(12f, color = ChatraColors.TextSecondary))
                }
            }
        }
    }
}

@Composable
private fun LiveHdCard(m: Message, onMedia: (app.chatra.core.model.AttachmentId) -> Unit) {
    val hd = m.hd ?: return
    val container = app.chatra.ui.LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var metered by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun download() {
        busy = true
        scope.launch {
            try { container.hd?.download(requireNotNull(hd.envelopeId), metered); error = null }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = "Nie udało się rozpocząć pobierania. Spróbuj ponownie." }
            finally { busy = false }
        }
    }
    GlassSurface(GlassStyles.HdCard, RoundedCornerShape(22.dp), Modifier.width(248.dp), shadows = listOf(Shadows.HdCard)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HdBadge()
            BasicText("Pliki: ${hd.itemCount} · ${formatMegabytes(hd.totalBytes)}", style = ChatraType.Body)
            BasicText(when (hd.stage) {
                "QUEUED" -> "Czeka na sieć"
                "DOWNLOADING" -> "Pobieranie · ${hd.bytes / 1024} KiB"
                "RECEIPT" -> "Zapisano pliki · potwierdzanie pobrania"
                "READY" -> "Pobrano i sprawdzono wszystkie pliki"
                "LOCAL" -> "Link wygasł lub został odwołany · dostępne kopie lokalne"
                "EXPIRED" -> "Pliki wygasły lub zostały odwołane"
                "FAILED" -> "Nie udało się sprawdzić pliku. Możesz ponowić pobieranie."
                "AUTH" -> "Pobieranie wymaga ponownej aktywacji HD w ustawieniach."
                "SENT" -> if (hd.downloadedBy != null) "Odbiorca pobrał pliki" else "Wysłano · oczekiwanie na pobranie"
                else -> "Gotowe do pobrania"
            }, style = ChatraType.Preview)
            if (m.direction == Direction.Incoming && hd.stage in setOf("AVAILABLE", "QUEUED", "DOWNLOADING", "RECEIPT", "FAILED", "AUTH")) {
                if (hd.stage in setOf("AVAILABLE", "FAILED", "AUTH")) {
                    app.chatra.core.designsystem.component.ChatraSwitch(metered, { metered = it }, "Zezwalaj na sieć taryfową")
                    BasicText(if (metered) "Pobieranie zużyje pakiet danych." else "Pobieranie tylko przez sieć nietaryfową.", style = ChatraType.Preview)
                }
                app.chatra.ui.common.TextAction(if (hd.stage == "AVAILABLE") "Pobierz pliki" else "Ponów pobieranie", ::download, enabled = !busy)
            }
            AttachmentCollage(m.attachments, onMedia)
            error?.let { BasicText(it, style = ChatraType.Preview) }
        }
    }
}

@Composable
internal fun HdBadge(vertical: androidx.compose.ui.unit.Dp = 3.dp) {
    BasicText(
        "HD",
        Modifier.clip(RoundedCornerShape(6.dp)).background(ChatraColors.TextPrimary).padding(horizontal = 6.dp, vertical = vertical),
        style = chatraText(11f, 700, letterSpacingEm = 0.04f, color = Color.White),
    )
}

internal fun photosWord(n: Int) = when {
    n == 1 -> "zdjęcie"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "zdjęcia"
    else -> "zdjęć"
}

/** „38,2 MB” (polski separator dziesiętny). */
internal fun formatMegabytes(bytes: Long): String = "%.1f MB".format(bytes / 1_000_000.0).replace('.', ',')

private fun Modifier.drawGradient(angle: Float, a: Color, b: Color) = drawBehind { drawRect(cssLinearGradient(angle, size, a, b)) }

@Composable
private fun Status(m: Message, state: ConversationState, model: ConversationViewModel) {
    val sim = state.sims.firstOrNull { it.id == m.subscriptionId }?.shortLabel
    val operation = m.operationId?.let { state.operations[it] }
    var retryPicker by remember { mutableStateOf(false) }
    var copyWarning by remember { mutableStateOf(false) }
    val demo = LocalContainer.current.isDemo
    val clock = LocalClock.current
    val zone = clock.zone()
    val tertiary = chatraText(12f, color = ChatraColors.TextTertiary)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        when (m.status) {
            DeliveryStatus.Failed -> Row(Modifier.widthIn(max = 330.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    operation?.failureDescription ?: "Nie udało się wysłać. Wybierz kartę SIM i spróbuj ponownie.",
                    Modifier.weight(1f, fill = false),
                    style = chatraText(12f, 600, 16f, color = ChatraColors.ErrorText).copy(textAlign = TextAlign.End),
                )
                if (demo || operation?.canRetry == true) SmallPill("Ponów", ChatraColors.ErrorText, app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.surface, ChatraColors.white(0.9f)) {
                    if (demo) m.operationId?.let { model.retry(it) } else retryPicker = true
                } else SmallPill("Sprawdź", ChatraColors.Link, ChatraColors.white(.85f), null) { m.operationId?.let(model::reconcile) }
            }
            DeliveryStatus.PendingUndo -> {
                val op = m.operationId?.let { state.operations[it] }
                var now by remember { mutableLongStateOf(clock.now().toEpochMilli()) }
                var elapsed by remember { mutableLongStateOf(clock.elapsedRealtimeMillis()) }
                LaunchedEffect(op?.undoDeadline) {
                    while (true) {
                        now = clock.now().toEpochMilli(); elapsed = clock.elapsedRealtimeMillis()
                        kotlinx.coroutines.delay(250)
                    }
                }
                val left = op?.undoElapsedDeadline?.let { ceil((it - elapsed) / 1000.0).toInt().coerceAtLeast(0) } ?: op?.undoDeadline?.let { ceil((it.toEpochMilli() - now) / 1000.0).toInt().coerceAtLeast(0) } ?: 0
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ChatraIcons.Clock, 14.dp, ChatraColors.TextTertiary, 2.2f)
                    BasicText("Wyślę za $left s", style = tertiary)
                    SmallPill("Anuluj", ChatraColors.Link, ChatraColors.white(0.85f), null) { m.operationId?.let(model::cancel) }
                }
            }
            DeliveryStatus.Uncertain, DeliveryStatus.PartiallySent -> Column(Modifier.widthIn(max = 340.dp), horizontalAlignment = Alignment.End) {
                BasicText(if (operation?.state == app.chatra.core.model.SendState.MISSED_NEEDS_DECISION) "Wysyłka wstrzymana po restarcie. Wybierz dalsze działanie."
                    else if (m.status == DeliveryStatus.PartiallySent) "Wysłano tylko część wiadomości. Ponowna wysyłka może ją powielić."
                    else "Nie wiadomo, czy operator przyjął wiadomość. Ponowna wysyłka może ją powielić.", style = tertiary)
                operation?.failureDescription?.let { BasicText(it, style = tertiary) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallPill("Sprawdź status", ChatraColors.Link, ChatraColors.white(.85f), null) { m.operationId?.let(model::reconcile) }
                    if (operation?.canRetry == true) SmallPill("Ponów nieudane", ChatraColors.Link, ChatraColors.white(.85f), null) { retryPicker = true }
                    else SmallPill("Kopia do szkicu", ChatraColors.Link, ChatraColors.white(.85f), null) { copyWarning = true }
                }
            }
            else -> {
                val text = when {
                    m.hd?.downloadedBy != null -> "Pobrane przez ${m.hd?.downloadedBy}" + (sim?.let { " · $it" } ?: "")
                    m.status == DeliveryStatus.Delivered -> "Doręczono ${PolishDates.time((m.statusAt ?: m.timestamp).atZone(zone))}" +
                        (sim?.let { " · $it" } ?: "") + " · to nie oznacza odczytu"
                    m.status == DeliveryStatus.Sent -> "Wysłano" + (sim?.let { " · $it" } ?: "")
                    m.status == DeliveryStatus.Sending -> "Wysyłanie…"
                    m.status == DeliveryStatus.Uncertain -> "Nie wiadomo, czy operator przyjął wiadomość"
                    else -> null
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (text != null) BasicText(text, Modifier.padding(end = 6.dp), style = tertiary)
                    if (operation?.deliveryFailed == true) BasicText("Operator zgłosił błąd doręczenia. SMS został wysłany.", style = tertiary)
                    if (!demo && m.status == DeliveryStatus.Sending) SmallPill("Sprawdź status", ChatraColors.Link, ChatraColors.white(.85f), null) { m.operationId?.let(model::reconcile) }
                }
            }
        }
    }
    if (retryPicker) app.chatra.ui.common.SimPicker(state.sims, m.subscriptionId, { selected -> m.operationId?.let { model.retry(it, selected) } }, { retryPicker = false })
    if (copyWarning) app.chatra.ui.common.ChoiceDialog("Kopia może spowodować ponowne doręczenie tej samej wiadomości", listOf("Zapisz kopię do szkicu"),
        { m.operationId?.let(model::copyToDraft) }, { copyWarning = false })
}

@Composable
private fun SmallPill(text: String, color: Color, background: Color, border: Color?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.heightIn(min = 32.dp).clip(shape).background(background)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .semantics { role = Role.Button }
            .pressable(onClick)
            .padding(horizontal = if (border != null) 13.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = chatraText(13f, 700, color = color)) }
}

@Composable
private fun Header(state: ConversationState, caller: Caller, onBack: () -> Unit, onDetails: () -> Unit, modifier: Modifier) {
    val s = state.summary
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć do rozmów", onBack, strokeWidth = 2.2f)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (s != null) GlassSurface(GlassStyles.Control, RoundedCornerShape(24.dp), Modifier.heightIn(min = 48.dp), shadows = listOf(Shadows.Control)) {
                Row(Modifier.heightIn(min = 48.dp).padding(start = 5.dp, end = 16.dp, top = 5.dp, bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (content, tone) = avatarFor(s)
                    Avatar(content, tone, 38.dp, chatraText(14f, 600), 18.dp)
                    Column(Modifier.weight(1f, fill = false)) {
                        BasicText(s.title, style = chatraText(15f, 600, 19f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        BasicText(subtitle(s), style = chatraText(11f, lineHeight = 14f, color = ChatraColors.TextTertiary))
                    }
                }
            }
        }
        if (s != null) GlassCircleButton(ChatraIcons.Phone, "Zadzwoń do ${s.title}", caller::call, enabled = caller.enabled && !state.busy)
        GlassCircleButton(ChatraIcons.Info, "Szczegóły rozmowy", onDetails)
    }
}

private fun subtitle(s: app.chatra.core.model.ConversationSummary): String = when {
    s.isGroupMms -> "Grupowy MMS · ${s.participants.size + 1} osoby"
    s.participants.firstOrNull()?.address?.canReply == false -> "Nadawca bez możliwości odpowiedzi"
    s.hdCapable -> "SMS · MMS · ma Chatra HD"
    else -> "SMS · MMS"
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun Composer(state: ConversationState, model: ConversationViewModel, caller: Caller, onExtras: () -> Unit, onPickSim: () -> Unit, modifier: Modifier) {
    val reference = LocalContainer.current.referenceFrame
    var editorText by remember(model) { mutableStateOf(state.text) }
    LaunchedEffect(model, state.text) {
        // Combined UI state can arrive after a newer keystroke has already updated the draft.
        if (state.text == model.currentText) editorText = state.text
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    // Dyktowanie systemowym rozpoznawaniem mowy; rozpoznany tekst dochodzi na końcu szkicu.
    val dictation = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (result.resultCode == android.app.Activity.RESULT_OK && !spoken.isNullOrEmpty()) {
            val current = model.currentText
            model.onText(if (current.isBlank()) spoken else current.trimEnd() + " " + spoken)
            editorText = model.currentText
        }
    }
    fun dictate() {
        notice = null
        try {
            dictation.launch(
                android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Podyktuj wiadomość"),
            )
        } catch (_: android.content.ActivityNotFoundException) { notice = "Na tym urządzeniu nie ma rozpoznawania mowy." }
    }
    // Głosówka: przytrzymanie pustego pola nagrywa, puszczenie dokłada nagranie do szkicu, przesunięcie w lewo anuluje.
    val container = LocalContainer.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val recorder = remember { VoiceRecorder(context.applicationContext) }
    androidx.compose.runtime.DisposableEffect(recorder) { onDispose { recorder.cancel() } }
    var slide by remember { mutableStateOf(0f) }
    val cancelAt = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
    val microphone = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        notice = if (granted) "Mikrofon włączony. Przytrzymaj pole, aby nagrać głosówkę." else "Bez dostępu do mikrofonu nie nagrasz głosówki."
    }
    fun keepVoice(file: java.io.File) {
        val ids = state.attachmentIds; val variant = state.mediaVariant ?: app.chatra.core.model.MediaVariant.Mms
        scope.launch {
            try {
                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file).toString()
                val item = container.media.importUri(uri)
                model.attachMedia(ids.mapNotNull { container.media.get(it) } + item, variant)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { notice = "Nie udało się zapisać głosówki." }
            finally { file.delete() }
        }
    }
    fun startVoice(): Boolean {
        notice = null
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            microphone.launch(android.Manifest.permission.RECORD_AUDIO); return false
        }
        if (!recorder.start()) { notice = "Nie udało się włączyć mikrofonu."; return false }
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        slide = 0f
        return true
    }
    fun releaseVoice() {
        if (!recorder.active) return
        val cancelled = slide < -cancelAt
        slide = 0f
        if (cancelled) { recorder.cancel(); return }
        recorder.finish()?.let(::keepVoice) ?: run { notice = "Przytrzymaj pole dłużej, aby nagrać głosówkę." }
    }
    val voiceReady = !reference && !state.busy && editorText.isEmpty() && state.sendingAvailable
    val voice = androidx.compose.runtime.rememberUpdatedState(Triple(voiceReady, ::startVoice, ::releaseVoice))
    LaunchedEffect(recorder.active) {
        while (recorder.active) {
            recorder.sample()
            if (recorder.elapsed >= MaxVoiceMillis) voice.value.third()
            kotlinx.coroutines.delay(80)
        }
    }
    val voiceDrafts by androidx.compose.runtime.produceState(emptyList<app.chatra.core.model.StoredMedia>(), state.attachmentIds) {
        value = state.attachmentIds.mapNotNull { runCatching { container.media.preview(it) }.getOrNull() }.filter { it.mime.startsWith("audio/") }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!reference) {
            val notices = listOfNotNull(
                notice?.let { it to true },
                caller.notice?.let { it to true },
                state.error?.let { it to true },
                ("Wysyłanie grupowego MMS nie jest jeszcze dostępne." to false).takeIf { !state.sendingAvailable && state.summary?.isGroupMms == true },
                ("System zmieniłby treść. Sprawdź podgląd licznika." to true).takeIf { !state.counter.preservesText },
                ("Wiadomość jest zbyt długa. Podziel ją przed wysłaniem." to true).takeIf { state.text.length > 16384 },
            )
            // Pasek wisi nad historią, więc komunikaty dostają własne szkło zamiast gołego tekstu na wiadomościach.
            if (notices.isNotEmpty()) GlassSurface(GlassStyles.Card, RoundedCornerShape(18.dp), Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    notices.forEach { (text, error) -> BasicText(text, style = chatraText(13f, color = if (error) ChatraColors.ErrorText else ChatraColors.TextSecondary)) }
                }
            }
            app.chatra.ui.settings.PermissionPrompt(app.chatra.platform.AccessFeature.Sms)
        }
        FlowRow(Modifier.fillMaxWidth().padding(start = 52.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            SimChip(state.sim, onPickSim)
            if (state.counterEnabled && state.text.isNotEmpty() && state.summary?.isGroupMms != true) {
                // Fixture S03 zachowuje literalny, błędny licznik ze wzorca (CH006, wyjątek).
                val label = if (reference && state.text == "Kupię kwiaty dla Ani") "21/160 · 1 SMS" else state.counter.label
                if (reference) BasicText(label, style = chatraText(12f, color = ChatraColors.TextTertiary).copy(fontFeatureSettings = "tnum"))
                else GlassSurface(GlassStyles.SimChip, RoundedCornerShape(16.dp)) {
                    app.chatra.ui.common.SmsCounterAction(state.text, (state.sim as? SimChoice.Ready)?.sim?.id, model::onText, Modifier.padding(horizontal = 10.dp))
                }
            }
        }
        // Nagrana głosówka czeka w szkicu: można ją odsłuchać, usunąć albo wysłać przyciskiem Wyślij.
        voiceDrafts.forEach { item ->
            VoiceNote(item.uri, outgoing = false, Modifier.fillMaxWidth().padding(start = ComposerButton + 8.dp, end = ComposerButton + 8.dp), onDelete = {
                val ids = state.attachmentIds; val variant = state.mediaVariant ?: app.chatra.core.model.MediaVariant.Mms
                scope.launch {
                    try { model.attachMedia(ids.filter { it != item.id }.mapNotNull { container.media.get(it) }, variant) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { notice = "Nie udało się usunąć głosówki." }
                }
            })
        }
        val glass = app.chatra.core.designsystem.component.activeLiquidGlass()
        val backdrop = app.chatra.core.designsystem.component.LocalBackdrop.current
        val dark = app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.dark
        // Wykluwanie przycisków z pola po wejściu: w pełnym Liquid Glass kroplami szkła, poza nim zwykłym ruchem.
        val drops = glass != null && !glass.simple && backdrop != null && !reference
        val hatch = remember { Hatch(listOf(true, false, false), done = reference) }
        LaunchedEffect(hatch) { if (!reference) hatch.run(listOf(0L, 0L, 70L)) }
        val name = state.summary?.title.orEmpty()
        val canSend = state.canSend
        val sendTint = if (canSend) ChatraColors.Accent else ChatraColors.Accent.copy(alpha = 0.4f)
        val specs = listOf(
            HatchSpec(ChatraIcons.Plus, 22.dp, ChatraColors.TextPrimary, 2.2f, left = true),
            HatchSpec(ChatraIcons.Mic, 22.dp, ChatraColors.TextPrimary.copy(alpha = if (state.busy) .4f else 1f), 2f, left = false),
            HatchSpec(ChatraIcons.ArrowUp, 20.dp, Color.White, 2.4f, left = false, tint = sendTint),
        )
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                with(hatch) {
                    GlassCircleButton(ChatraIcons.Plus, "Dodatki: zdjęcie, aparat, zaplanuj, szablony", onExtras, Modifier.slot(0, drops), size = ComposerButton, strokeWidth = 2.2f)
                    GlassSurface(
                        GlassStyles.Input, RoundedCornerShape(ComposerButton / 2),
                        Modifier.weight(1f).heightIn(min = ComposerButton).onPlaced { field = it.boundsInParent() }
                            .holdToRecord({ voice.value.first }, { voice.value.second() }, { slide = it }, { voice.value.third() }, { recorder.cancel(); slide = 0f }),
                        shadows = listOf(Shadows.Control),
                    ) {
                        Box(Modifier.heightIn(min = ComposerButton).padding(horizontal = 16.dp, vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                            // W czasie nagrywania pole tekstowe znika, więc nie pokaże menu zaznaczenia ani wklejania.
                            if (recorder.active) RecordingField(recorder, slide, slide < -cancelAt)
                            else {
                            // Puste pole to miejsce na głosówkę, więc podpowiada przytrzymanie (tam, gdzie nagrywanie działa).
                            if (editorText.isEmpty()) BasicText(if (!reference && state.sendingAvailable) "Przytrzymaj, by mówić" else "Wiadomość SMS", style = chatraText(16f, color = ChatraColors.TextSecondary))
                            BasicTextField(
                                editorText, { model.onText(it); editorText = model.currentText },
                                Modifier.fillMaxWidth().semantics { contentDescription = "Wiadomość SMS do $name" },
                                readOnly = state.busy,
                                textStyle = chatraText(16f),
                                cursorBrush = SolidColor(ChatraColors.Accent),
                                maxLines = 6,
                            )
                            }
                        }
                    }
                    GlassCircleButton(ChatraIcons.Mic, "Podyktuj wiadomość", ::dictate, Modifier.slot(1, drops), size = ComposerButton, enabled = !state.busy)
                    // Liquid Glass: niebieskie szkło barwione; poza nim pełne koło jak dotąd.
                    val send = Modifier.slot(2, drops).size(ComposerButton).semantics { role = Role.Button; contentDescription = "Wyślij" }.pressable(model::send, enabled = canSend)
                    if (glass != null) GlassSurface(GlassStyles.Control, CircleShape, send, shadows = listOf(Shadows.Control), contentAlignment = Alignment.Center, tint = sendTint) {
                        Icon(ChatraIcons.ArrowUp, 20.dp, Color.White, 2.4f)
                    } else Box(send.clip(CircleShape).background(sendTint), contentAlignment = Alignment.Center) {
                        Icon(ChatraIcons.ArrowUp, 20.dp, Color.White, 2.4f)
                    }
                }
            }
            if (drops && glass != null && backdrop != null) with(hatch) {
                specs.forEachIndexed { i, spec -> if (!done[i]) Drop(i, spec, glass, dark, backdrop) }
            }
        }
    }
}

/** Przyciski paska wiadomości i pole: o 9 wyższe niż 44 z plansz. */
private val ComposerButton = 53.dp

@Composable
private fun SimChip(choice: SimChoice, onPick: () -> Unit) {
    val label = when (choice) {
        is SimChoice.Ready -> choice.sim.label
        is SimChoice.NeedsConfirmation -> "Wybierz kartę SIM"
        SimChoice.NoSim -> "Brak karty SIM"
    }
    GlassSurface(
        GlassStyles.SimChip, RoundedCornerShape(16.dp),
        Modifier.heightIn(min = 32.dp).semantics { role = Role.Button; contentDescription = "Wyślij z karty $label, zmień" }.pressable(onPick),
    ) {
        Row(Modifier.heightIn(min = 32.dp).padding(start = 8.dp, end = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ChatraIcons.Sim, 16.dp, ChatraColors.TextPrimary, 1.9f)
            BasicText(label, Modifier.weight(1f, fill = false), style = chatraText(13f, 600))
            Icon(ChatraIcons.ChevronDown, 14.dp, ChatraColors.TextPrimary, 2.2f)
        }
    }
}



private fun dividerFullyVisible(list: androidx.compose.foundation.lazy.LazyListState, index: Int): Boolean {
    val info = list.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset >= 0 && item.offset + item.size <= info.viewportEndOffset - info.afterContentPadding
}

/** Lista jest odwrócona: scrollToItem kładzie separator na dole, a przewinięcie wstecz unosi go pod nagłówek. */
private suspend fun scrollDividerToTop(list: androidx.compose.foundation.lazy.LazyListState, index: Int) {
    list.scrollToItem(index)
    val info = list.layoutInfo
    val size = info.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
    val viewport = info.viewportEndOffset - info.afterContentPadding
    list.scrollBy(-(viewport - size).coerceAtLeast(0).toFloat())
}


/**
 * Miękkie wygaszenie historii przy krawędziach, jak „scroll edge” w iOS: wiadomości przechodzą pod szkło
 * nagłówka i paska, a pasek stanu i przyciski pozostają czytelne. Bez osobnego pudełka z tłem.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ScrollEdges(top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp) {
    val tone = app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.background
    // Pasek stanu i nagłówek muszą zostać czytelne: pod nimi treść prawie znika, niżej łagodnie się odsłania.
    Box(Modifier.align(Alignment.TopStart).fillMaxWidth().height(top + 12.dp).background(
        androidx.compose.ui.graphics.Brush.verticalGradient(0f to tone.copy(alpha = 0.96f), 0.62f to tone.copy(alpha = 0.86f), 1f to tone.copy(alpha = 0f)),
    ))
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(bottom * 0.7f).background(
        androidx.compose.ui.graphics.Brush.verticalGradient(0f to tone.copy(alpha = 0f), 0.6f to tone.copy(alpha = 0.45f), 1f to tone.copy(alpha = 0.75f)),
    ))
}

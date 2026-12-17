package app.chatra.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.zIndex
import app.chatra.core.designsystem.glass.LocalCardTextShadow
import app.chatra.core.designsystem.glass.cardTextShadow
import app.chatra.core.designsystem.glass.onCard
import app.chatra.core.designsystem.glass.GlassStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.Avatar
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.LocalBackdrop
import app.chatra.core.designsystem.component.LocalReduceTransparency
import app.chatra.core.designsystem.glass.CardPointer
import app.chatra.core.designsystem.glass.LiquidCard
import app.chatra.core.designsystem.glass.LiquidGlass
import app.chatra.core.designsystem.glass.LiquidSurface
import app.chatra.core.designsystem.glass.LocalLiquidGlass
import app.chatra.core.designsystem.glass.glass
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.designsystem.glass.trackCardPointer
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.component.SmallTag
import app.chatra.core.designsystem.component.UnreadBadge
import app.chatra.core.designsystem.component.cssShadow
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.ChatraType
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.ConversationId
import app.chatra.core.model.ConversationSummary
import app.chatra.core.model.ConversationSummary.Preview
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.common.MainDock
import app.chatra.ui.common.PopoverItem
import app.chatra.ui.common.PopoverPlacement
import app.chatra.ui.common.popoverAnchor
import app.chatra.ui.common.avatarFor
import app.chatra.ui.common.drawTopLine
import app.chatra.ui.common.formatListTime

/** S02 Skrzynka. */
@Composable
fun InboxScreen(
    model: InboxViewModel,
    listState: LazyListState,
    onOpen: (ConversationId) -> Unit,
    onSearch: () -> Unit,
    onMore: (androidx.compose.ui.geometry.Rect) -> Unit,
    dock: MainDock,
    onDetails: (ConversationId) -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    val chrome = LocalChrome.current
    val container = app.chatra.ui.LocalContainer.current
    val scope = rememberCoroutineScope()
    val notifications by container.notifications.value.collectAsStateWithLifecycle()
    val blocks by container.organization.blocked.collectAsStateWithLifecycle()
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val performer = remember(container, appContext) {
        val shortcuts = app.chatra.local.ConversationShortcuts(appContext)
        InboxActionPerformer(container.conversations, container.notifications, container.organization, container.clock) { shortcuts.disable(it) }
    }
    var notice by remember { mutableStateOf<ActionResult?>(null) }
    val accessibility = androidx.compose.ui.platform.LocalAccessibilityManager.current
    LaunchedEffect(notice) {
        val current = notice ?: return@LaunchedEffect
        // 8 s jak pasek z działaniem; TalkBack i ustawienia „Czas na reakcję” mogą go wydłużyć.
        delay(accessibility?.calculateRecommendedTimeoutMillis(8_000, containsIcons = false, containsText = true, containsControls = current.undo != null) ?: 8_000)
        notice = null
    }
    val rowContext = RowContext(performer, onOpen, onDetails, { notice = it }, notifications, blocks.map { it.id }.toSet(), container.organization.editable)
    // Elementy listy przed kartą rozmów: nagłówek, [wersja testowa], wyszukiwarka, filtr.
    val cardStart = if (container.isDemo) 3 else 4
    ChatraScreen(
        Backgrounds.Inbox,
        floating = {
            dock.Render(Modifier.align(Alignment.BottomStart))
            notice?.let { current ->
                UndoBar(current, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = chrome.bottom(26.dp) + app.chatra.core.designsystem.component.dockHeight() + 12.dp)) { undo ->
                    notice = null
                    scope.launch {
                        try { undo() } catch (c: CancellationException) { throw c } catch (_: Exception) { notice = ActionResult("Nie udało się cofnąć zmiany.", null) }
                    }
                }
            }
        },
    ) {
        // Własny Box: zIndex szkła porządkuje je tylko względem listy, nie względem tła ekranu.
        val cardGlass = cardLiquidGlass()
        val cardPointer = remember { app.chatra.core.designsystem.glass.CardPointer() }
        // Ciemny motyw: jasny tekst na jasnym, załamanym tle karty dostaje cień treści karty biblioteki.
        val cardDark = app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.dark
        val density = LocalDensity.current.density
        val cardShadow = remember(cardGlass != null, cardDark, density) { if (cardGlass != null && cardDark) cardTextShadow(density) else null }
        Box(Modifier.fillMaxSize().then(if (cardGlass != null) Modifier.trackCardPointer(cardPointer) else Modifier)) {
            CompositionLocalProvider(LocalCardTextShadow provides cardShadow) { LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                flingBehavior = app.chatra.ui.common.rememberChatraFling(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = chrome.top(52.dp), bottom = chrome.bottom(26.dp) + app.chatra.core.designsystem.component.dockHeight() + 16.dp),
            ) {
                item("header") { Box(Modifier.padding(bottom = SectionGap)) { Header(onMore) } }
                if (!container.isDemo) item("development") {
                    Column(Modifier.padding(bottom = SectionGap)) {
                        BasicText("Wersja testowa: SMS i MMS. Obsługa MMS czeka na sprawdzenie u operatorów. Harmonogram działa lokalnie i wymaga dokładnych alarmów. Chatra HD jest jeszcze niedostępna.", style = chatraText(14f, 600, color = ChatraColors.ErrorText))
                        app.chatra.ui.settings.PermissionPrompt(app.chatra.platform.AccessFeature.Sms)
                        if (state.history is app.chatra.core.model.HistoryStatus.Error) {
                            BasicText((state.history as app.chatra.core.model.HistoryStatus.Error).message, style = ChatraType.Preview)
                            app.chatra.ui.common.TextAction("Odśwież historię", model::refresh)
                        }
                    }
                }
                item("search") { Box(Modifier.padding(bottom = SectionGap)) { SearchField(onSearch) } }
                item("filter") { Box(Modifier.padding(bottom = SectionGap)) { Filter(state.filter, state.unreadConversations, model::setFilter) } }
                conversationCard(state, rowContext)
            } }
            // Mierzone po liście (czyta jej świeży układ w tym samym przebiegu), rysowane pod nią.
            if (cardGlass != null) LiquidConversationCard(listState, cardStart, cardGlass, cardPointer, Modifier.zIndex(-1f))
            else ConversationCardGlass(listState, cardStart, Modifier.zIndex(-1f))
        }
    }
}

private val SectionGap = 12.dp
private val CardShape = RoundedCornerShape(28.dp)

/** Zapas tła karty poza ekranem: większy niż promień narożnika, więc ucięta krawędź nigdy nie jest widoczna. */
private val CardOverscan = 64.dp
private val CardInset = 16.dp

/**
 * Wiersze karty jako osobne elementy listy: komponowane i mierzone są tylko widoczne rozmowy,
 * a nie wszystkie naraz (setki wierszy w jednym elemencie dawały klatki po kilka sekund).
 */
private fun LazyListScope.conversationCard(state: InboxState, context: RowContext) {
    when {
        state.loading -> item("card-status", contentType = "status") { EmptyLine("Wczytujemy rozmowy z telefonu…") }
        state.pinned.isEmpty() && state.others.isEmpty() -> item("card-status", contentType = "status") {
            EmptyLine(if (state.filter == InboxFilter.Unread) "Wszystko przeczytane." else "Nie masz jeszcze rozmów.")
        }
        else -> {
            if (state.pinned.isNotEmpty()) {
                item("label-pinned", contentType = "label") { GroupLabel("Przypięte", divider = false) }
                items(state.pinned, key = { "c:" + it.id.value }, contentType = { "row" }) { ConversationRow(it, context) }
            }
            if (state.others.isNotEmpty()) {
                item("label-others", contentType = "label") { GroupLabel("Pozostałe", divider = state.pinned.isNotEmpty()) }
                items(state.others, key = { "c:" + it.id.value }, contentType = { "row" }) { ConversationRow(it, context) }
            }
        }
    }
}

/** Położenie karty w układzie listy (px, względem góry kontenera); karta to elementy od [cardStart] do końca. */
private class CardGeometry(
    /** Rysowany fragment tła karty: jej widoczne brzegi, a poza nimi zapas za krawędzią ekranu. */
    val top: Int, val bottom: Int,
    /** Cała karta: dokładnie, gdy jej brzeg jest widoczny, inaczej szacunek ze średniej wysokości wiersza. */
    val cardTop: Float, val cardHeight: Float,
)

private fun cardGeometry(info: LazyListLayoutInfo, cardStart: Int, overscan: Int): CardGeometry? {
    val visible = info.visibleItemsInfo.filter { it.index >= cardStart }
    if (visible.isEmpty()) return null
    val first = visible.first()
    val last = visible.last()
    val lastIndex = info.totalItemsCount - 1
    val origin = info.beforeContentPadding
    val average = visible.sumOf { it.size }.toFloat() / visible.size
    val cardTop = origin + first.offset - (first.index - cardStart) * average
    val cardBottom = origin + last.offset + last.size + (lastIndex - last.index) * average
    val exactTop = origin + first.offset
    val exactBottom = origin + last.offset + last.size
    // Gdy jeden brzeg karty jest poza ekranem, fragment ma stałą wysokość (ekran + zapas z obu stron) i tylko
    // się przesuwa. Zmiana wysokości w każdej klatce przewijania przy górze listy wymuszała ponowne
    // wygenerowanie dużego rozmytego cienia karty — na A15 ≈ 16 % spóźnionych klatek.
    val span = info.viewportSize.height + 2 * overscan
    val topVisible = first.index == cardStart
    val bottomVisible = last.index == lastIndex
    val top: Int
    val bottom: Int
    when {
        topVisible && bottomVisible -> { top = exactTop; bottom = exactBottom }
        topVisible -> { top = exactTop; bottom = exactTop + span }
        bottomVisible -> { top = exactBottom - span; bottom = exactBottom }
        else -> { top = -overscan; bottom = info.viewportSize.height + overscan }
    }
    if (bottom <= top) return null
    return CardGeometry(top, bottom, cardTop, (cardBottom - cardTop).coerceAtLeast((bottom - top).toFloat()))
}

/**
 * Szkło karty rozmów rysowane raz, tylko pod widocznym fragmentem karty — rozmycie i cień
 * nie obejmują już całej wysokości wszystkich rozmów. Gradient powierzchni jest przycięty do
 * tego fragmentu, więc długa karta wygląda tak samo jak wcześniej jedna wysoka powierzchnia.
 *
 * Całość (cień, rozmycie, gradient, refleks, obramowanie) leży w jednej warstwie wielkości listy,
 * którą HWUI trzyma jako gotową teksturę. Przy przewijaniu środka listy karta stoi w miejscu,
 * więc w każdej klatce GPU tylko ją kopiuje zamiast malować pięć przebiegów od nowa (na A15 kilka ms
 * na klatkę). Warstwa obejmuje cały obszar listy, więc cień karty nie jest przycinany.
 */
@Composable
private fun ConversationCardGlass(list: LazyListState, cardStart: Int, modifier: Modifier) {
    val density = LocalDensity.current
    val overscan = with(density) { CardOverscan.roundToPx() }
    val inset = with(density) { CardInset.roundToPx() }
    val base = GlassStyles.Card
    val style by remember(list, cardStart, overscan, inset, base) {
        derivedStateOf {
            val info = list.layoutInfo
            val geometry = cardGeometry(info, cardStart, overscan) ?: return@derivedStateOf base
            val width = (info.viewportSize.width - 2 * inset).toFloat()
            val (from, to) = cardGradient(base, width, geometry)
            base.copy(from = from, to = to)
        }
    }
    GlassSurface(
        style, CardShape,
        modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.layout { measurable, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val geometry = cardGeometry(list.layoutInfo, cardStart, overscan)
                ?: return@layout layout(width, height) {}
            val placeable = measurable.measure(Constraints.fixed((width - 2 * inset).coerceAtLeast(0), geometry.bottom - geometry.top))
            layout(width, height) { placeable.place(inset, geometry.top) }
        },
        shadows = listOf(Shadows.Card),
    )
}

/**
 * Liquid Glass (test): blok rozmów jak karta liquid-glass-react (przykład „User Info Card”, tryb polar,
 * w ciemnym motywie Over Light). Bez trybu prostego, ograniczenia przezroczystości i poniżej Androida 13
 * zostaje zwykła karta.
 */
@Composable
private fun cardLiquidGlass(): LiquidGlass? {
    val tokens = app.chatra.core.designsystem.theme.LocalAppearanceTokens.current
    val matte = LocalReduceTransparency.current || tokens.matte
    return LocalLiquidGlass.current?.takeIf { !matte && !it.simple && liquidGlassSupported() }
}

/** Promień karty z przykładu biblioteki (`cornerRadius` 32). */
private val LiquidCardShape = RoundedCornerShape(32.dp)

/** Ten sam fragment karty co [ConversationCardGlass], rysowany jak karta liquid-glass-react; cień rysuje szkło. */
@Composable
private fun LiquidConversationCard(list: LazyListState, cardStart: Int, glass: LiquidGlass, pointer: CardPointer, modifier: Modifier) {
    val density = LocalDensity.current
    val overscan = with(density) { CardOverscan.roundToPx() }
    val inset = with(density) { CardInset.roundToPx() }
    val dark = app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.dark
    val surface = remember(glass, dark, pointer) {
        LiquidSurface(glass, .38f, dark, card = LiquidCard.of(glass, dark, pointer))
    }
    Box(
        modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.layout { measurable, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val geometry = cardGeometry(list.layoutInfo, cardStart, overscan)
                ?: return@layout layout(width, height) {}
            val placeable = measurable.measure(Constraints.fixed((width - 2 * inset).coerceAtLeast(0), geometry.bottom - geometry.top))
            layout(width, height) { placeable.place(inset, geometry.top) }
        }.glass(LocalBackdrop.current, LiquidCardShape, GlassStyles.Card, liquid = surface),
    )
}

/**
 * Kolory gradientu CSS (kąt stylu) całej karty w punktach, w których wypada gradient widocznego
 * fragmentu. Kwantyzowane do 1/255, żeby przewijanie nie przebudowywało stylu w każdej klatce.
 */
private fun cardGradient(style: GlassStyle, width: Float, g: CardGeometry): Pair<Color, Color> {
    // Jak cssLinearGradient: 0° w górę, zgodnie z ruchem wskazówek; półdługość z rzutu prostokąta.
    val a = style.angleDegrees * PI.toFloat() / 180f
    val dx = sin(a)
    val dy = -cos(a)
    val partHeight = (g.bottom - g.top).toFloat()
    val halfCard = (abs(width * dx) + abs(g.cardHeight * dy)) / 2f
    val halfPart = (abs(width * dx) + abs(partHeight * dy)) / 2f
    if (halfCard <= 0f) return style.from to style.to
    // Rzut środka fragmentu na oś gradientu karty, liczony od jej środka (te same krawędzie poziome).
    val center = (g.top + partHeight / 2f - (g.cardTop + g.cardHeight / 2f)) * dy
    fun at(t: Float): Color {
        val s = (t - .5f) * 2f * halfPart + center
        val fraction = (s / (2f * halfCard) + .5f).coerceIn(0f, 1f)
        return quantize(lerp(style.from, style.to, fraction))
    }
    return at(0f) to at(1f)
}

private fun quantize(c: Color): Color = Color(
    (c.red * 255f).roundToInt(), (c.green * 255f).roundToInt(), (c.blue * 255f).roundToInt(), (c.alpha * 255f).roundToInt(),
)

@Composable
private fun Header(onMore: (androidx.compose.ui.geometry.Rect) -> Unit) {
    var anchor by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText("Rozmowy", Modifier.weight(1f).semantics { heading() }, style = ChatraType.ListTitle)
        Box(Modifier.popoverAnchor { anchor = it }) {
            GlassCircleButton(ChatraIcons.More, "Więcej opcji", { onMore(anchor) })
        }
    }
}

@Composable
private fun SearchField(onSearch: () -> Unit) {
    GlassSurface(
        GlassStyles.Control, RoundedCornerShape(23.dp),
        Modifier.fillMaxWidth().heightIn(min = 46.dp).semantics { role = Role.Button; contentDescription = "Szukaj kontaktu, treści lub kodu" }.pressable(onSearch),
        shadows = listOf(Shadows.Search),
    ) {
        Row(Modifier.heightIn(min = 46.dp).padding(start = 15.dp, end = 15.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ChatraIcons.Search, 19.dp, ChatraColors.TextSecondary, 2f)
            BasicText("Szukaj kontaktu, treści lub kodu", Modifier.weight(1f).padding(vertical = 8.dp), style = chatraText(17f, color = ChatraColors.TextSecondary))
        }
    }
}

@Composable
private fun Filter(filter: InboxFilter, unread: Int, onSelect: (InboxFilter) -> Unit) {
    val largeFont = LocalDensity.current.fontScale > 1.15f
    GlassSurface(
        GlassStyles.Segment, RoundedCornerShape(20.dp),
        Modifier.fillMaxWidth().then(if (largeFont) Modifier else Modifier.height(40.dp)).semantics { contentDescription = "Filtr rozmów" },
    ) {
        if (largeFont) {
            Column(Modifier.fillMaxWidth().padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SegmentButton("Wszystkie", filter == InboxFilter.All, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { onSelect(InboxFilter.All) }
                SegmentButton("Nieprzeczytane · $unread", filter == InboxFilter.Unread, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { onSelect(InboxFilter.Unread) }
            }
        } else Row(Modifier.fillMaxSize().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            SegmentButton("Wszystkie", filter == InboxFilter.All, Modifier.weight(1f).fillMaxHeight()) { onSelect(InboxFilter.All) }
            SegmentButton("Nieprzeczytane · $unread", filter == InboxFilter.Unread, Modifier.weight(1f).fillMaxHeight()) { onSelect(InboxFilter.Unread) }
        }
    }
}

@Composable
private fun SegmentButton(text: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    Box(
        modifier
            .then(if (active) Modifier.cssShadow(shape, Shadows.SegmentThumb).clip(shape).background(app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.surface) else Modifier)
            .semantics { role = Role.Tab; selected = active }
            .pressable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, Modifier.padding(vertical = 4.dp), style = chatraText(15f, if (active) 600 else 500, color = if (active) ChatraColors.TextPrimary else ChatraColors.TextTertiary))
    }
}

@Composable
private fun GroupLabel(text: String, divider: Boolean) {
    Box(
        Modifier.fillMaxWidth()
            .then(if (divider) Modifier.drawTopLine(ChatraColors.Ink07) else Modifier)
            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp),
    ) { BasicText(text.uppercase(), style = ChatraType.SectionLabel.onCard()) }
}

@Composable
private fun EmptyLine(text: String) {
    BasicText(text, Modifier.padding(18.dp), style = ChatraType.Preview.onCard())
}

/** Zależności wierszy wspólne dla całej listy (CH069). */
private class RowContext(
    val performer: InboxActionPerformer,
    val onOpen: (ConversationId) -> Unit,
    val onDetails: (ConversationId) -> Unit,
    val onResult: (ActionResult) -> Unit,
    val notifications: app.chatra.core.model.NotificationPrefs,
    val blockedKeys: Set<String>,
    val canBlock: Boolean,
)

private val SwipeThreshold = 88.dp
private val SwipeLimit = 148.dp

@Composable
private fun ConversationRow(row: ConversationSummary, context: RowContext) {
    val unread = row.isUnread
    val container = app.chatra.ui.LocalContainer.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<InboxAction?>(null) }
    var rowBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val popover = app.chatra.ui.common.LocalPopover.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val threshold = with(density) { SwipeThreshold.toPx() }
    val limit = with(density) { SwipeLimit.toPx() }
    val haptics = LocalHapticFeedback.current
    var dragX by remember { mutableFloatStateOf(0f) }
    var armed by remember { mutableStateOf(false) }
    val now = container.clock.now().toEpochMilli()
    val muted = context.notifications.muted(row.id.value, now)
    val people = row.participants.map { app.chatra.core.model.recipientKey(it.address.raw) }
    val blocked = row.blocked || people.isNotEmpty() && people.all { it in context.blockedKeys }
    val actions = menuActions(row, muted, blocked, context.canBlock)

    fun run(action: InboxAction, mute: MuteDuration = MuteDuration.Forever) {
        if (action == InboxAction.Details) { context.onDetails(row.id); return }
        scope.launch {
            try { context.performer.perform(action, row, mute)?.let(context.onResult) }
            catch (c: CancellationException) { throw c }
            catch (_: Exception) { context.onResult(ActionResult("Nie udało się zapisać zmiany. Spróbuj ponownie.", null)) }
        }
    }
    fun request(action: InboxAction) {
        when {
            // Czas wyciszenia wybiera się w drugim małym menu w tym samym miejscu, jak podmenu w iOS.
            action == InboxAction.Mute -> popover.show(rowBounds, MuteDuration.entries.map { duration -> PopoverItem(duration.label) { run(InboxAction.Mute, duration) } },
                title = "Wycisz powiadomienia", placement = PopoverPlacement.BelowStart)
            action.needsConfirmation() -> pending = action
            else -> run(action)
        }
    }
    fun showMenu() {
        popover.show(rowBounds, actions.map { action ->
            PopoverItem(actionLabel(action, row), destructive = action == InboxAction.Trash || action == InboxAction.Block) { request(action) }
        }, title = row.title, placement = PopoverPlacement.BelowStart)
    }

    val measurer = rememberTextMeasurer()
    val labelStyle = chatraText(14f, 600, color = Color.White)
    val readText = remember(unread, labelStyle) { measurer.measure(if (unread) "Przeczytane" else "Nieprzeczytane", labelStyle) }
    val pinText = remember(row.pinned, labelStyle) { measurer.measure(if (row.pinned) "Odepnij" else "Przypnij", labelStyle) }
    val readColor = ChatraColors.Accent
    val pinColor = ChatraColors.Decision
    val edge = with(density) { 16.dp.toPx() }
    Box(
        Modifier.fillMaxWidth().clipToBounds()
            .popoverAnchor { rowBounds = it }
            .drawBehind {
                val x = dragX
                if (x == 0f) return@drawBehind
                val startToEnd = (x > 0f) != rtl
                val width = abs(x)
                val left = if (x > 0f) 0f else size.width - width
                val active = width >= threshold
                drawRect((if (startToEnd) readColor else pinColor).copy(alpha = if (active) 1f else .6f), Offset(left, 0f), Size(width, size.height))
                val text = if (startToEnd) readText else pinText
                if (text.size.width + edge * 1.5f < width) {
                    val tx = if (x > 0f) edge else size.width - edge - text.size.width
                    drawText(text, topLeft = Offset(tx, (size.height - text.size.height) / 2f))
                }
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    val next = (dragX + delta).coerceIn(-limit, limit)
                    val nowArmed = abs(next) >= threshold
                    if (nowArmed != armed) {
                        armed = nowArmed
                        if (nowArmed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    dragX = next
                },
                onDragStopped = {
                    val x = dragX
                    if (abs(x) >= threshold) request(swipeAction(if ((x > 0f) != rtl) SwipeDirection.StartToEnd else SwipeDirection.EndToStart))
                    armed = false
                    animate(x, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> dragX = value }
                },
            ),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .graphicsLayer { translationX = dragX }
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    customActions = actions.map { action -> CustomAccessibilityAction(actionLabel(action, row)) { request(action); true } }
                }
                .combinedClickable(interactionSource = null, indication = null, onClick = { context.onOpen(row.id) }, onLongClickLabel = "Akcje rozmowy", onLongClick = { showMenu() })
                .padding(horizontal = 16.dp, vertical = if (app.chatra.core.designsystem.theme.LocalAppearanceTokens.current.compact) 4.dp else 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (content, tone) = avatarFor(row)
            Avatar(content, tone)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BasicText(row.title, Modifier.weight(1f, fill = false), style = (if (unread) ChatraType.ContactNameUnread else ChatraType.ContactName).onCard(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (row.pinned) Box(Modifier.semantics { contentDescription = "Przypięta" }) { Icon(ChatraIcons.Pin, 13.dp, ChatraColors.TextSecondary, 2f) }
                        if (muted) SmallTag("Wyciszona")
                        if (ConversationSummary.Tag.Code in row.tags) SmallTag("Kod")
                    }
                    // Na przyciemnionej karcie Liquid Glass (ciemny motyw) godziny są białe.
                    val timeColor = if (LocalCardTextShadow.current != null) Color.White else null
                    BasicText(
                        formatListTime(row.lastActivity),
                        style = (if (unread) chatraText(13f, 600, color = timeColor ?: ChatraColors.TextPrimary) else chatraText(13f, color = timeColor ?: ChatraColors.TextSecondary)).onCard(),
                    )
                }
                if (!container.referenceFrame && row.isUnknownSender) BasicText("Nieznany nadawca", style = ChatraType.Meta.onCard())
                Preview(row, unread)
            }
        }
    }
    when (pending) {
        InboxAction.Block -> app.chatra.ui.common.ChoiceDialog("Zablokować lokalnie uczestników? Historia pozostanie, a powiadomienia zostaną wyłączone.", listOf("Zablokuj"), {
            run(InboxAction.Block)
        }, { pending = null })
        InboxAction.Trash -> app.chatra.ui.common.ChoiceDialog("Przenieść dotychczasowe wiadomości do kosza na 30 dni? Nowe wiadomości pozostaną widoczne.", listOf("Przenieś do kosza"), {
            run(InboxAction.Trash)
        }, { pending = null })
        else -> Unit
    }
}

/** Komunikat po szybkim działaniu; „Cofnij” tylko dla zmian odwracalnych. */
@Composable
private fun UndoBar(result: ActionResult, modifier: Modifier, onUndo: (suspend () -> Unit) -> Unit) {
    GlassSurface(GlassStyles.Card, RoundedCornerShape(20.dp), modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(result.message, Modifier.weight(1f).padding(vertical = 6.dp), style = chatraText(15f, 600))
            result.undo?.let { undo -> app.chatra.ui.common.TextAction("Cofnij", { onUndo(undo) }, Modifier.heightIn(min = 48.dp)) }
        }
    }
}

@Composable
private fun Preview(row: ConversationSummary, unread: Boolean) {
    when (val p = row.preview) {
        is Preview.SendFailed -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ChatraIcons.Alert, 15.dp, ChatraColors.Error, 2.2f)
            BasicText("Nie wysłano. Dotknij, aby ponowić.", style = chatraText(14f, 600, 19f, color = ChatraColors.Error).onCard())
        }
        is Preview.Draft -> BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = ChatraColors.Draft, fontWeight = FontWeight.W600)) { append("Szkic: ") }
                append(p.text)
            },
            style = ChatraType.Preview.onCard(), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        is Preview.Text -> {
            val text = if (p.senderPrefix != null) "${p.senderPrefix}: ${p.text}" else p.text
            val singleLine = row.isGroupMms || row.isUnknownSender
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (row.isUnknownSender) {
                        SmallTag("Nieznany numer")
                        Spacer(Modifier.width(6.dp))
                    }
                    BasicText(
                        text,
                        style = (if (unread) ChatraType.PreviewUnread else ChatraType.Preview).onCard(),
                        maxLines = if (singleLine) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (unread) UnreadBadge(row.unreadCount, if (row.unreadCount == 1) "1 nieprzeczytana" else "${row.unreadCount} nieprzeczytane")
            }
        }
    }
}

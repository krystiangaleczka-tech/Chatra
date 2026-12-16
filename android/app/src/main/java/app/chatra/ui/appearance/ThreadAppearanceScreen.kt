package app.chatra.ui.appearance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.ChatraSwitch
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.icon.ChatraIcon
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.AppearanceTokens
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.LocalAppearanceTokens
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.designsystem.theme.cssBorder
import app.chatra.core.model.*
import app.chatra.core.model.Composition as ThemeComposition
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.LocalContainer
import app.chatra.ui.common.GlassGroup
import app.chatra.ui.common.GlassRow
import app.chatra.ui.common.drawTopLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ThreadAppearanceScreen(id: ConversationId, onBack: () -> Unit) {
    val container = LocalContainer.current
    val store = container.conversationAppearance ?: return
    val all by store.value.collectAsStateWithLifecycle()
    val global by container.appearance.value.collectAsStateWithLifecycle()
    val notifications by container.notifications.value.collectAsStateWithLifecycle()
    val summaryFlow = remember(container, id) { container.conversations.conversation(id) }
    val summary by summaryFlow.collectAsStateWithLifecycle(null)
    val pro = container.billing?.state?.collectAsStateWithLifecycle()?.value?.entitled == true
    val style = all[id.value] ?: AppearanceOverride()
    val effective = resolveAppearance(global, style, pro)
    val chrome = LocalChrome.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(container.clock.now().toEpochMilli()) }
    LaunchedEffect(container.clock) {
        while (true) { now = container.clock.now().toEpochMilli(); delay(30_000) }
    }
    suspend fun attempt(action: suspend () -> Unit) {
        try { action() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Nie udało się zapisać ustawienia. Spróbuj ponownie." }
    }
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch { try { attempt(action) } finally { busy = false } }
    }
    // Próbki zapisują się bez blokady: każde stuknięcie od razu trafia do magazynu, który szereguje
    // zmiany (DataStore edit), więc szybkie stuknięcia po kolei nie giną — wygrywa ostatnie.
    fun update(transform: (AppearanceOverride) -> AppearanceOverride) {
        error = null
        scope.launch { attempt { store.update { values -> values + (id.value to transform(values[id.value] ?: AppearanceOverride())) } } }
    }
    val photoAvailable by produceState<Boolean?>(null, style.backgroundPhoto) {
        value = style.backgroundPhoto?.let { container.media.preview(it) != null }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) change {
            val photo = container.media.importUri(uri.toString(), MediaVariant.NoLocationCopy)
            require(photo.mime.startsWith("image/"))
            store.update { values -> values + (id.value to (values[id.value] ?: AppearanceOverride()).copy(
                background = ConversationBackground.Photo, backgroundPhoto = photo.id,
            )) }
        }
    }
    val tokens = LocalAppearanceTokens.current
    val pick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    ChatraScreen(Backgrounds.Appearance) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = app.chatra.ui.common.rememberChatraFling())
            .padding(start = 16.dp, end = 16.dp, top = chrome.top(24.dp), bottom = chrome.bottom(24.dp))
            .semantics { paneTitle = "Wygląd rozmowy" }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć do szczegółów rozmowy", onBack, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    BasicText("Wygląd rozmowy", Modifier.semantics { heading() }, style = chatraText(22f, 700))
                    BasicText(summary?.title?.let { "$it · tylko na tym telefonie" } ?: "Wygląd jest lokalny na tym telefonie.", style = chatraText(14f, color = ChatraColors.TextSecondary))
                }
            }
            ConversationPreview(effective, summary?.title ?: "Podgląd rozmowy")
            error?.let { BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, color = ChatraColors.ErrorText)) }
            GlassGroup {
                val themes = ThemeComposition.entries.filter { pro || !it.pro }
                OptionBlock("Kompozycja", first = true) {
                    Swatches("Kompozycja rozmowy", listOf(Swatch("Globalna", null, ChatraIcons.Sliders, style.composition == null) { update { it.copy(composition = null) } }) +
                        themes.map { item -> Swatch(item.label, compositionBrush(item), null, style.composition == item) { update { it.copy(composition = item) } } })
                }
                OptionBlock("Tryb") {
                    val light = Color(0xFFF7F8FC); val dark = Color(0xFF1A1F2E)
                    Swatches("Tryb rozmowy", listOf(
                        Swatch("Globalny", null, ChatraIcons.Sliders, style.mode == null) { update { it.copy(mode = null) } },
                        Swatch("Jasny", Brush.linearGradient(listOf(light, light)), null, style.mode == ThemeMode.Light) { update { it.copy(mode = ThemeMode.Light) } },
                        Swatch("Ciemny", Brush.linearGradient(listOf(dark, dark)), null, style.mode == ThemeMode.Dark) { update { it.copy(mode = ThemeMode.Dark) } },
                        Swatch("Auto", Brush.horizontalGradient(0f to light, .5f to light, .5f to dark, 1f to dark), null, style.mode == ThemeMode.Auto) { update { it.copy(mode = ThemeMode.Auto) } },
                    ))
                }
                OptionBlock("Tło") {
                    val solid = listOf(ConversationBackground.Neutral, ConversationBackground.Blue, ConversationBackground.Rose)
                    Swatches("Tło rozmowy", listOf(Swatch("Globalne", null, ChatraIcons.Sliders, style.background == null) { update { it.copy(background = null, backgroundPhoto = null) } }) +
                        solid.map { item -> Swatch(item.label(), Brush.linearGradient(listOf(item.color(tokens), item.color(tokens))), null, style.background == item) { update { it.copy(background = item, backgroundPhoto = null) } } } +
                        Swatch("Zdjęcie", null, ChatraIcons.Photo, style.background == ConversationBackground.Photo, onClick = pick))
                    if (style.background == ConversationBackground.Photo && photoAvailable == false) BasicText(
                        "Zdjęcie tła jest niedostępne. Wybierz je ponownie.", Modifier.padding(top = 8.dp), style = chatraText(14f, color = ChatraColors.ErrorText),
                    )
                    if (effective.increaseContrast || effective.composition == ThemeComposition.Contrast) BasicText(
                        "Zwiększony kontrast używa jednolitego tła i kolorów dostępności.", Modifier.padding(top = 8.dp), style = chatraText(13f, lineHeight = 17f, color = ChatraColors.TextSecondary),
                    )
                }
                OptionBlock("Akcent") {
                    Swatches("Akcent rozmowy", listOf(Swatch("Globalny", null, ChatraIcons.Sliders, style.accent == null) { update { it.copy(accent = null) } }) +
                        ConversationAccent.entries.map { item ->
                            val color = Color(item.argb)
                            Swatch(item.label(), Brush.linearGradient(listOf(color, color)), null, style.accent == item, check = true) { update { it.copy(accent = item) } }
                        })
                }
                OptionBlock("Dymki", last = true) {
                    BubbleChoices(style.bubbles) { choice -> update { it.copy(bubbles = choice) } }
                }
            }
            val notificationsOn = !notifications.muted(id.value, now)
            GlassGroup {
                GlassRow("Powiadomienia", if (notificationsOn) ChatraIcons.Bell else ChatraIcons.BellOff, Color(0xFFC0262D), summary = if (notificationsOn) "Włączone dla tej rozmowy" else "Wyciszone", first = true, enabled = !busy, trailing = {
                    ChatraSwitch(notificationsOn, { on -> change { container.notifications.update { it.copy(mutedUntil = it.mutedUntil + (id.value to if (on) 0L else Long.MAX_VALUE)) } } }, "Powiadomienia tej rozmowy")
                })
            }
            GlassGroup {
                GlassRow("Przywróć wygląd globalny tej rozmowy", ChatraIcons.Appearance, Color(0xFF5B6275), summary = "Usuwa ustawienia tylko z tej rozmowy", first = true,
                    enabled = !busy && all.containsKey(id.value), onClick = { change { store.update { it - id.value } } }, trailing = {})
            }
        }
    }
}

private class Swatch(val label: String, val fill: Brush?, val icon: ChatraIcon?, val selected: Boolean, val check: Boolean = false, val onClick: () -> Unit)

/** Sekcja karty: nagłówek i kontrolka pod nim, oddzielona linią od poprzedniej. */
@Composable
private fun OptionBlock(title: String, first: Boolean = false, last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().then(if (first) Modifier else Modifier.drawTopLine(ChatraColors.Ink06))
        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (last) 14.dp else 10.dp)) {
        BasicText(title, Modifier.padding(start = 4.dp, bottom = 6.dp).semantics { heading() }, style = chatraText(16f, 600))
        content()
    }
}

/** Okrągłe próbki z podpisem; wybrana ma pierścień akcentu. Rząd ma najwyżej pięć pozycji. */
@Composable
private fun Swatches(label: String, items: List<Swatch>) {
    val columns = if (LocalDensity.current.fontScale > 1.3f) 4 else 5
    Column(Modifier.fillMaxWidth().semantics { contentDescription = label; selectableGroup() }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { item -> SwatchItem(item, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SwatchItem(item: Swatch, modifier: Modifier) {
    Column(
        modifier.heightIn(min = 76.dp).clip(RoundedCornerShape(16.dp))
            .selectable(item.selected, role = Role.RadioButton, onClick = item.onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(48.dp).border(2.dp, if (item.selected) ChatraColors.Accent else Color.Transparent, CircleShape).padding(4.dp)
                .clip(CircleShape).then(if (item.fill != null) Modifier.background(item.fill) else Modifier.background(ChatraColors.Ink06))
                .border(cssBorder(), ChatraColors.ink(.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            when {
                item.icon != null -> Icon(item.icon, 20.dp, ChatraColors.TextSecondary, 2f)
                item.check && item.selected -> Icon(ChatraIcons.Check, 20.dp, Color.White, 2.6f)
            }
        }
        BasicText(item.label, style = chatraText(12f, if (item.selected) 600 else 500, color = if (item.selected) ChatraColors.TextPrimary else ChatraColors.TextSecondary).copy(textAlign = TextAlign.Center))
    }
}

/** Kształt dymka pokazany wprost: globalny, zaokrąglony, łagodny prostokąt. */
@Composable
private fun BubbleChoices(selected: BubbleStyle?, onSelect: (BubbleStyle?) -> Unit) {
    val options = listOf<BubbleStyle?>(null) + BubbleStyle.entries
    Row(Modifier.fillMaxWidth().semantics { contentDescription = "Dymki rozmowy"; selectableGroup() }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val active = option == selected
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.weight(1f).heightIn(min = 84.dp).clip(shape)
                    .background(ChatraColors.white(if (active) .9f else .45f))
                    .border(if (active) 2.dp else cssBorder(), if (active) ChatraColors.Accent else ChatraColors.ink(.1f), shape)
                    .selectable(active, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                if (option == null) Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { Icon(ChatraIcons.Sliders, 20.dp, ChatraColors.TextSecondary, 2f) }
                else Box(Modifier.size(52.dp, 24.dp).clip(if (option == BubbleStyle.Rounded) RoundedCornerShape(12.dp) else RoundedCornerShape(5.dp)).background(ChatraColors.Accent))
                BasicText(option?.label() ?: "Globalne", style = chatraText(12f, if (active) 600 else 500, color = if (active) ChatraColors.TextPrimary else ChatraColors.TextSecondary).copy(textAlign = TextAlign.Center))
            }
        }
    }
}

private fun compositionBrush(item: ThemeComposition): Brush = when (item) {
    ThemeComposition.Glass -> Brush.linearGradient(listOf(Color(0xFF9CC3FF), Color(0xFFFFC2AE)))
    ThemeComposition.Mist -> Brush.linearGradient(listOf(Color(0xFFE4E8F2), Color(0xFFF7F8FC)))
    ThemeComposition.Graphite -> Brush.linearGradient(listOf(Color(0xFF1A1F2E), Color(0xFF3A3F5C)))
    ThemeComposition.Contrast -> Brush.horizontalGradient(0f to Color.Black, .5f to Color.Black, .5f to Color.White, 1f to Color.White)
    else -> AppearanceTokens(composition = item.name).let { Brush.linearGradient(listOf(it.background, it.surface)) }
}

private fun ConversationBackground.color(tokens: AppearanceTokens): Color = when (this) {
    ConversationBackground.Blue -> if (tokens.dark) Color(0xFF162B43) else Color(0xFFDDEAFF)
    ConversationBackground.Rose -> if (tokens.dark) Color(0xFF36232E) else Color(0xFFF9E2E8)
    else -> tokens.background
}

private fun ConversationBackground.label() = when (this) {
    ConversationBackground.Neutral -> "Jednolite"; ConversationBackground.Blue -> "Błękitne"
    ConversationBackground.Rose -> "Różowe"; ConversationBackground.Photo -> "Zdjęcie"
}
private fun ConversationAccent.label() = when (this) {
    ConversationAccent.Blue -> "Niebieski"; ConversationAccent.Plum -> "Śliwkowy"
    ConversationAccent.Forest -> "Zielony"; ConversationAccent.Rust -> "Ceglasty"
}
private fun BubbleStyle.label() = when (this) { BubbleStyle.Rounded -> "Zaokrąglone"; BubbleStyle.SoftSquare -> "Łagodny prostokąt" }

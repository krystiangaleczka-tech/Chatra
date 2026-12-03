package app.chatra.ui.appearance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.*
import app.chatra.core.model.Composition as ThemeComposition
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.LocalContainer
import app.chatra.ui.common.ChoiceDialog
import app.chatra.ui.common.TextAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ThreadChoice { Theme, Mode, Background, Accent, Bubbles }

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
    var picker by remember { mutableStateOf<ThreadChoice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(container.clock.now().toEpochMilli()) }
    LaunchedEffect(container.clock) {
        while (true) { now = container.clock.now().toEpochMilli(); delay(30_000) }
    }
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Nie udało się zapisać ustawienia. Spróbuj ponownie." }
            finally { busy = false }
        }
    }
    fun update(transform: (AppearanceOverride) -> AppearanceOverride) = change {
        store.update { values -> values + (id.value to transform(values[id.value] ?: AppearanceOverride())) }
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
    ChatraScreen(Backgrounds.Appearance) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = app.chatra.ui.common.rememberChatraFling())
            .padding(start = 16.dp, end = 16.dp, top = chrome.top(24.dp), bottom = chrome.bottom(24.dp))
            .semantics { paneTitle = "Wygląd rozmowy" }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć do szczegółów rozmowy", onBack, size = 48.dp)
                BasicText("Wygląd rozmowy", Modifier.weight(1f).semantics { heading() }, style = chatraText(22f, 700))
            }
            summary?.let { BasicText(it.title, style = chatraText(18f, 600)) }
            BasicText("Wygląd jest lokalny na tym telefonie.", style = chatraText(14f, color = ChatraColors.TextSecondary))
            ConversationPreview(effective, summary?.title ?: "Podgląd rozmowy")
            error?.let { BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, color = ChatraColors.ErrorText)) }
            ThreadAction("Kompozycja · ${style.composition?.label ?: "z ustawień globalnych"}", !busy) { picker = ThreadChoice.Theme }
            ThreadAction("Tryb · ${style.mode?.label() ?: "z ustawień globalnych"}", !busy) { picker = ThreadChoice.Mode }
            ThreadAction("Tło · ${style.background?.label() ?: "z ustawień globalnych"}", !busy) { picker = ThreadChoice.Background }
            ThreadAction("Wybierz zdjęcie jako tło", !busy) { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            if (style.background == ConversationBackground.Photo && photoAvailable == false) BasicText(
                "Zdjęcie tła jest niedostępne. Wybierz je ponownie.", style = chatraText(14f),
            )
            if (effective.increaseContrast || effective.composition == ThemeComposition.Contrast) BasicText(
                "Zwiększony kontrast używa jednolitego tła i kolorów dostępności.", style = chatraText(14f),
            )
            ThreadAction("Akcent · ${style.accent?.label() ?: "z ustawień globalnych"}", !busy) { picker = ThreadChoice.Accent }
            ThreadAction("Dymki · ${style.bubbles?.label() ?: "z ustawień globalnych"}", !busy) { picker = ThreadChoice.Bubbles }
            val enabled = !notifications.muted(id.value, now)
            ThreadAction("Powiadomienia · ${if (enabled) "włączone" else "wyciszone"}", !busy) {
                change { container.notifications.update { it.copy(mutedUntil = it.mutedUntil + (id.value to if (enabled) Long.MAX_VALUE else 0L)) } }
            }
            ThreadAction("Przywróć wygląd globalny tej rozmowy", !busy) { change { store.update { it - id.value } } }
        }
    }
    when (picker) {
        ThreadChoice.Theme -> {
            val themes = ThemeComposition.entries.filter { pro || !it.pro }
            ChoiceDialog("Kompozycja rozmowy", listOf("Z ustawień globalnych") + themes.map { it.label }, { choice ->
                update { it.copy(composition = themes.getOrNull(choice - 1)) }
            }, { picker = null })
        }
        ThreadChoice.Mode -> ChoiceDialog("Tryb rozmowy", listOf("Z ustawień globalnych") + ThemeMode.entries.map { it.label() }, { choice ->
            update { it.copy(mode = ThemeMode.entries.getOrNull(choice - 1)) }
        }, { picker = null })
        ThreadChoice.Background -> {
            val choices = listOf(ConversationBackground.Neutral, ConversationBackground.Blue, ConversationBackground.Rose)
            ChoiceDialog("Tło rozmowy", listOf("Z ustawień globalnych") + choices.map { it.label() }, { choice ->
                update { it.copy(background = choices.getOrNull(choice - 1), backgroundPhoto = null) }
            }, { picker = null })
        }
        ThreadChoice.Accent -> ChoiceDialog("Akcent rozmowy", listOf("Z ustawień globalnych") + ConversationAccent.entries.map { it.label() }, { choice ->
            update { it.copy(accent = ConversationAccent.entries.getOrNull(choice - 1)) }
        }, { picker = null })
        ThreadChoice.Bubbles -> ChoiceDialog("Dymki rozmowy", listOf("Z ustawień globalnych") + BubbleStyle.entries.map { it.label() }, { choice ->
            update { it.copy(bubbles = BubbleStyle.entries.getOrNull(choice - 1)) }
        }, { picker = null })
        null -> Unit
    }
}

@Composable
private fun ThreadAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextAction(label, onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled)
}
private fun ThemeMode.label() = when (this) { ThemeMode.Light -> "Jasny"; ThemeMode.Dark -> "Ciemny"; ThemeMode.Auto -> "Auto" }
private fun ConversationBackground.label() = when (this) {
    ConversationBackground.Neutral -> "Jednolite"; ConversationBackground.Blue -> "Błękitne"
    ConversationBackground.Rose -> "Różowe"; ConversationBackground.Photo -> "Zdjęcie"
}
private fun ConversationAccent.label() = when (this) {
    ConversationAccent.Blue -> "Niebieski"; ConversationAccent.Plum -> "Śliwkowy"
    ConversationAccent.Forest -> "Zielony"; ConversationAccent.Rust -> "Ceglasty"
}
private fun BubbleStyle.label() = when (this) { BubbleStyle.Rounded -> "Zaokrąglone"; BubbleStyle.SoftSquare -> "Łagodny prostokąt" }

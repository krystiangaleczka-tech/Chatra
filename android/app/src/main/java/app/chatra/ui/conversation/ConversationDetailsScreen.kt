package app.chatra.ui.conversation

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.Avatar
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.ChatraSwitch
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.SimChoice
import app.chatra.core.model.isOutgoingNumber
import app.chatra.core.model.recipientKey
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.LocalContainer
import app.chatra.ui.common.ChoiceDialog
import app.chatra.ui.common.GlassGroup
import app.chatra.ui.common.GlassQuickAction
import app.chatra.ui.common.GlassRow
import app.chatra.ui.common.SimPicker
import app.chatra.ui.common.LocalPopover
import app.chatra.ui.common.PopoverItem
import app.chatra.ui.common.PopoverPlacement
import app.chatra.ui.common.popoverAnchor
import app.chatra.ui.common.avatarFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class DetailsDialog { Call, Block, Trash, ExportRange, ExportNumbers, Shortcut }

/** CH065. Shares the conversation model so navigation retains its draft and SIM selection. */
@Composable
fun ConversationDetailsScreen(
    model: ConversationViewModel,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onSchedule: () -> Unit,
    onTrashed: () -> Unit,
    onGallery: () -> Unit,
    onAppearance: () -> Unit,
) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val chrome = LocalChrome.current
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsStateWithLifecycle()
    val notifications by container.notifications.value.collectAsStateWithLifecycle()
    val blocks by container.organization.blocked.collectAsStateWithLifecycle()
    val summary = state.summary
    val participants = summary?.participants.orEmpty().distinctBy { recipientKey(it.address.raw) }
    val numbers = participants.filter { isOutgoingNumber(it.address.raw) }
    val allBlocked = participants.isNotEmpty() && participants.all { person ->
        blocks.any { it.id == recipientKey(person.address.raw) }
    }
    var now by remember { mutableLongStateOf(container.clock.now().toEpochMilli()) }
    LaunchedEffect(container.clock) {
        while (true) {
            now = container.clock.now().toEpochMilli()
            delay(30_000)
        }
    }
    val muted = summary != null && notifications.muted(summary.id.value, now)
    var dialog by remember { mutableStateOf<DetailsDialog?>(null) }
    var simPicker by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var exportRange by remember { mutableStateOf(app.chatra.local.ExportRange.Month) }
    val shortcuts = remember(context) { app.chatra.local.ConversationShortcuts(context.applicationContext) }
    val exporter = remember(context) { app.chatra.local.ConversationExporter(context.applicationContext) }
    // Skrót: wyłącznie w pełnej wersji (identyfikatory demo nie przechodzą walidacji wejścia) i gdy launcher go obsługuje.
    val shortcutAvailable = !container.isDemo && shortcuts.supported
    val popover = LocalPopover.current
    var muteBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Nie udało się zapisać zmiany. Spróbuj ponownie." }
            finally { busy = false }
        }
    }

    fun dial(index: Int) {
        val person = numbers.getOrNull(index) ?: return
        try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", person.address.raw, null))) }
        catch (_: ActivityNotFoundException) { error = "Na tym urządzeniu nie ma aplikacji do wybierania numeru." }
        catch (_: SecurityException) { error = "System nie pozwolił otworzyć aplikacji telefonu." }
    }

    fun mute(summary: app.chatra.core.model.ConversationSummary, choice: Int) = change {
        val at = container.clock.now().toEpochMilli()
        val until = when (choice) { 1 -> at + 3_600_000; 2 -> at + 28_800_000; 3 -> Long.MAX_VALUE; else -> 0L }
        container.notifications.update { it.copy(mutedUntil = it.mutedUntil + (summary.id.value to until)) }
    }

    ChatraScreen(Backgrounds.Conversation) {
        Column(
            Modifier.fillMaxSize().semantics { paneTitle = "Szczegóły rozmowy" }
                .verticalScroll(rememberScrollState(), flingBehavior = app.chatra.ui.common.rememberChatraFling())
                .padding(start = 16.dp, end = 16.dp, top = chrome.top(24.dp), bottom = chrome.bottom(24.dp)),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć do wiadomości", onBack, size = 48.dp)
                BasicText("Szczegóły rozmowy", Modifier.weight(1f).semantics { heading() }, style = chatraText(22f, 700))
            }
            error?.let { BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, color = ChatraColors.ErrorText)) }
            notice?.let { BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, 600)) }
            if (summary == null) {
                BasicText(if (state.busy) "Wczytywanie rozmowy…" else "Rozmowa jest niedostępna. Sprawdź dostęp do wiadomości i spróbuj ponownie.", style = chatraText(16f))
                GlassGroup {
                    GlassRow("Powtórz", ChatraIcons.Chat, ChatraColors.Accent, first = true, enabled = !busy, onClick = { change { container.conversations.refresh() } })
                }
            } else {
                GlassSurface(GlassStyles.Card, RoundedCornerShape(24.dp), Modifier.fillMaxWidth(), shadows = listOf(Shadows.Card)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val (content, tone) = avatarFor(summary)
                        Avatar(content, tone, 76.dp, textStyle = chatraText(26f, 600), iconSize = 34.dp)
                        BasicText(summary.title, Modifier.padding(top = 6.dp).semantics { heading() }, style = chatraText(24f, 700).copy(textAlign = TextAlign.Center))
                        BasicText(if (summary.isGroupMms) "Rozmowa grupowa MMS" else "Rozmowa SMS i MMS", style = chatraText(14f, color = ChatraColors.TextSecondary))
                        participants.forEach { person ->
                            val address = person.address.raw.ifBlank { "Brak adresu nadawcy" }
                            val line = if (participants.size > 1 && person.displayName != null) "${person.displayName} · $address" else address
                            BasicText(line, style = chatraText(15f, 500).copy(textAlign = TextAlign.Center))
                        }
                        if (numbers.isEmpty()) BasicText("Ten nadawca nie udostępnia numeru do połączeń.", style = chatraText(14f, color = ChatraColors.TextSecondary).copy(textAlign = TextAlign.Center))
                        Row(
                            Modifier.padding(top = 6.dp).clip(RoundedCornerShape(14.dp)).background(ChatraColors.Ink06).padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (muted) ChatraIcons.BellOff else ChatraIcons.Bell, 15.dp, ChatraColors.TextSecondary, 2f)
                            BasicText(if (muted) "Powiadomienia wyciszone" else "Powiadomienia włączone", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(13f, 600, color = ChatraColors.TextSecondary))
                        }
                        if (blocks.any { block -> participants.any { recipientKey(it.address.raw) == block.id } }) {
                            BasicText("Lokalna blokada tłumi powiadomienia. Dostarczone wiadomości pozostają w historii.", style = chatraText(14f, color = ChatraColors.TextSecondary).copy(textAlign = TextAlign.Center))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Numery z danych demonstracyjnych mogą należeć do prawdziwych osób, więc demo nie otwiera dialera.
                    GlassQuickAction("Zadzwoń", ChatraIcons.Phone, Modifier.weight(1f), enabled = !busy && numbers.isNotEmpty() && !container.isDemo) {
                        if (numbers.size == 1) dial(0) else dialog = DetailsDialog.Call
                    }
                    GlassQuickAction("Szukaj", ChatraIcons.Search, Modifier.weight(1f), enabled = !busy, onClick = onSearch)
                    GlassQuickAction(if (muted) "Wyciszona" else "Wycisz", if (muted) ChatraIcons.BellOff else ChatraIcons.Bell, Modifier.weight(1f).popoverAnchor { muteBounds = it }, enabled = !busy) {
                        popover.show(muteBounds, listOf("Włącz powiadomienia", "Wycisz na godzinę", "Wycisz na 8 godzin", "Wycisz do odwołania").mapIndexed { index, label ->
                            PopoverItem(label) { mute(summary, index) }
                        }, title = "Powiadomienia tej rozmowy", placement = PopoverPlacement.BelowEnd)
                    }
                }
                if (container.isDemo) BasicText("Połączenia są wyłączone w podglądzie demonstracyjnym.", Modifier.fillMaxWidth(), style = chatraText(13f, color = ChatraColors.TextSecondary).copy(textAlign = TextAlign.Center))
                GlassGroup("Ta rozmowa") {
                    GlassRow("Przypnij rozmowę", ChatraIcons.Pin, Color(0xFFC2570C), summary = if (summary.pinned) "Zostaje na górze listy rozmów" else "Wyświetlaj na górze listy rozmów", first = true, enabled = !busy, trailing = {
                        ChatraSwitch(summary.pinned, { pinned -> change { container.conversations.setPinned(summary.id, pinned) } }, "Przypnij rozmowę")
                    })
                    GlassRow("Wygląd tej rozmowy", ChatraIcons.Appearance, Color(0xFF6A4FD8), summary = "Tło, akcent i dymki tylko tutaj", enabled = !busy && container.conversationAppearance != null, onClick = onAppearance)
                    GlassRow("Karta SIM", ChatraIcons.Sim, ChatraColors.Accent, summary = when (val sim = state.sim) {
                        is SimChoice.Ready -> sim.sim.label
                        is SimChoice.NeedsConfirmation -> "Wybierz kartę SIM przed wysłaniem."
                        SimChoice.NoSim -> "Brak dostępnej karty SIM."
                    }, enabled = !busy && state.sims.any { it.available }, onClick = { simPicker = true })
                    GlassRow("Wspólne media", ChatraIcons.Photo, ChatraColors.Success, summary = "Zdjęcia, filmy, linki i dokumenty", enabled = !busy && container.gallery != null, onClick = onGallery)
                }
                GlassGroup("Działania") {
                    GlassRow("Zaplanuj wiadomość", ChatraIcons.Clock, Color(0xFF0E7C86), first = true, enabled = !busy, onClick = onSchedule)
                    GlassRow("Eksportuj rozmowę…", ChatraIcons.Share, Color(0xFF5B6275), summary = "Plik tekstowy z wybranego okresu", enabled = !busy, onClick = { dialog = DetailsDialog.ExportRange })
                    if (shortcutAvailable) GlassRow("Dodaj skrót na ekranie głównym…", ChatraIcons.PlusCircle, Color(0xFF5B6275), enabled = !busy, onClick = { dialog = DetailsDialog.Shortcut })
                }
                GlassGroup {
                    GlassRow(if (allBlocked) "Odblokuj lokalnie" else "Zablokuj lokalnie", ChatraIcons.Blocked, ChatraColors.Error, first = true, enabled = !busy, destructive = !allBlocked, onClick = {
                        if (container.organization.editable) dialog = DetailsDialog.Block else error = "Zmiana blokad jest niedostępna w tym wariancie aplikacji."
                    })
                    GlassRow("Przenieś do kosza…", ChatraIcons.Trash, ChatraColors.Error, enabled = !busy, destructive = true, onClick = { dialog = DetailsDialog.Trash })
                }
            }
        }
    }
    if (simPicker) SimPicker(state.sims, (state.sim as? SimChoice.Ready)?.sim?.id, model::selectSim, { simPicker = false })
    if (summary != null) when (dialog) {
        DetailsDialog.Call -> ChoiceDialog("Wybierz numer", numbers.map { "${it.label} · ${it.address.raw}" }, ::dial, { dialog = null })
        // CH071: zakres i numery wybiera użytkownik, zanim powstanie plik; eksport obejmuje tylko tę rozmowę.
        DetailsDialog.ExportRange -> ChoiceDialog("Co wyeksportować? Plik tekstowy trafi tylko tam, gdzie go udostępnisz.", app.chatra.local.ExportRange.entries.map { it.label }, { choice ->
            exportRange = app.chatra.local.ExportRange.entries[choice]
            dialog = DetailsDialog.ExportNumbers
        }, { if (dialog == DetailsDialog.ExportRange) dialog = null })
        DetailsDialog.ExportNumbers -> ChoiceDialog("Dołączyć numery telefonów uczestników?", listOf("Bez numerów (tylko nazwy kontaktów)", "Z numerami telefonów"), { choice ->
            val withNumbers = choice == 1
            change {
                notice = "Przygotowuję eksport…"
                val at = container.clock.now()
                val messages = exporter.collect(container.conversations, summary.id, exportRange, at)
                val text = app.chatra.local.exportText(summary.title, participants, messages, exportRange, withNumbers, at, container.clock.zone())
                val uri = exporter.write(text)
                notice = "Eksport gotowy: ${messages.size} wiadomości."
                try { context.startActivity(exporter.shareIntent(uri)) }
                catch (_: ActivityNotFoundException) { notice = null; error = "Brak aplikacji, która może przyjąć plik eksportu." }
            }
        }, { if (dialog == DetailsDialog.ExportNumbers) dialog = null })
        DetailsDialog.Shortcut -> ChoiceDialog("Etykieta skrótu będzie widoczna na ekranie głównym i dla innych osób, które go zobaczą.", listOf("Z nazwą: ${summary.title.take(25)}", "Bez nazwy: ${app.chatra.local.ConversationShortcuts.NeutralLabel}"), { choice ->
            val label = if (choice == 0) summary.title else app.chatra.local.ConversationShortcuts.NeutralLabel
            if (!shortcuts.request(summary.id, label)) error = "Launcher nie pozwolił dodać skrótu."
            else notice = "Potwierdź dodanie skrótu w oknie launchera."
        }, { if (dialog == DetailsDialog.Shortcut) dialog = null })
        DetailsDialog.Block -> ChoiceDialog(if (allBlocked) "Odblokować uczestników tej rozmowy?" else "Zablokować lokalnie uczestników? Historia pozostanie dostępna.", listOf(if (allBlocked) "Odblokuj" else "Zablokuj"), {
            change { participants.forEach { person ->
                if (allBlocked) container.organization.unblock(recipientKey(person.address.raw)) else container.organization.block(person.address)
            } }
        }, { dialog = null })
        DetailsDialog.Trash -> ChoiceDialog("Przenieść dotychczasowe wiadomości do kosza na 30 dni? Nowe wiadomości pozostaną widoczne.", listOf("Przenieś do kosza"), {
            change { container.conversations.moveToTrash(summary.id); shortcuts.disable(summary.id); onTrashed() }
        }, { dialog = null })
        null -> Unit
    }
}


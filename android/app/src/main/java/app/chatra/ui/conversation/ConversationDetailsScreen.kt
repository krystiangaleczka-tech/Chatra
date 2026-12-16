package app.chatra.ui.conversation

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.Avatar
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.SimChoice
import app.chatra.core.model.isOutgoingNumber
import app.chatra.core.model.recipientKey
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.LocalContainer
import app.chatra.ui.common.ChoiceDialog
import app.chatra.ui.common.SimPicker
import app.chatra.ui.common.TextAction
import androidx.compose.foundation.layout.Box
import app.chatra.ui.common.LocalPopover
import app.chatra.ui.common.PopoverItem
import app.chatra.ui.common.PopoverPlacement
import app.chatra.ui.common.popoverAnchor
import app.chatra.ui.common.avatarFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class DetailsDialog { Call, Mute, More, Block, Trash, ExportRange, ExportNumbers, Shortcut }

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
    var moreBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    fun moreOptions(summary: app.chatra.core.model.ConversationSummary): List<Pair<String, () -> Unit>> = buildList {
        add("Zaplanuj wiadomość" to { onSchedule() })
        add((if (allBlocked) "Odblokuj lokalnie" else "Zablokuj lokalnie") to {
            if (container.organization.editable) dialog = DetailsDialog.Block else error = "Zmiana blokad jest niedostępna w tym wariancie aplikacji."
        })
        add("Eksportuj rozmowę…" to { dialog = DetailsDialog.ExportRange })
        if (shortcutAvailable) add("Dodaj skrót na ekranie głównym…" to { dialog = DetailsDialog.Shortcut })
        add("Przenieś do kosza…" to { dialog = DetailsDialog.Trash })
    }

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
                TextAction("Powtórz", { change { container.conversations.refresh() } }, enabled = !busy)
            } else {
                GlassSurface(GlassStyles.Card, RoundedCornerShape(24.dp), Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val (content, tone) = avatarFor(summary)
                        Avatar(content, tone, 64.dp)
                        BasicText(summary.title, Modifier.semantics { heading() }, style = chatraText(24f, 700))
                        BasicText(if (summary.isGroupMms) "Rozmowa grupowa MMS" else "Rozmowa SMS i MMS", style = chatraText(14f, color = ChatraColors.TextSecondary))
                        participants.forEach { person ->
                            Column {
                                person.displayName?.let { BasicText(it, style = chatraText(16f, 600)) }
                                BasicText(person.address.raw.ifBlank { "Brak adresu nadawcy" }, style = chatraText(16f))
                            }
                        }
                        if (numbers.isEmpty()) BasicText("Ten nadawca nie udostępnia numeru do połączeń.", style = chatraText(14f, color = ChatraColors.TextSecondary))
                        BasicText(if (muted) "Powiadomienia wyciszone" else "Powiadomienia włączone", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, 600))
                        if (blocks.any { block -> participants.any { recipientKey(it.address.raw) == block.id } }) {
                            BasicText("Lokalna blokada tłumi powiadomienia. Dostarczone wiadomości pozostają w historii.", style = chatraText(14f, color = ChatraColors.TextSecondary))
                        }
                    }
                }
                // Numery z danych demonstracyjnych mogą należeć do prawdziwych osób, więc demo nie otwiera dialera.
                DetailsAction("Zadzwoń", !busy && numbers.isNotEmpty() && !container.isDemo) { if (numbers.size == 1) dial(0) else dialog = DetailsDialog.Call }
                if (container.isDemo) BasicText("Połączenia są wyłączone w podglądzie demonstracyjnym.", style = chatraText(14f, color = ChatraColors.TextSecondary))
                DetailsAction("Szukaj w tej rozmowie", !busy, onSearch)
                DetailsAction(if (muted) "Zmień wyciszenie" else "Wycisz", !busy) { dialog = DetailsDialog.Mute }
                DetailsAction(if (summary.pinned) "Odepnij rozmowę" else "Przypnij rozmowę", !busy) {
                    change { container.conversations.setPinned(summary.id, !summary.pinned) }
                }
                DetailsAction("Wygląd tej rozmowy", !busy && container.conversationAppearance != null, onAppearance)
                DetailsAction("Karta SIM", !busy && state.sims.any { it.available }) { simPicker = true }
                BasicText(when (val sim = state.sim) {
                    is SimChoice.Ready -> sim.sim.label
                    is SimChoice.NeedsConfirmation -> "Wybierz kartę SIM przed wysłaniem."
                    SimChoice.NoSim -> "Brak dostępnej karty SIM."
                }, style = chatraText(14f, color = ChatraColors.TextSecondary))
                DetailsAction("Wspólne media", !busy && container.gallery != null, onGallery)
                Box(Modifier.fillMaxWidth().popoverAnchor { moreBounds = it }) {
                    DetailsAction("Więcej", !busy) {
                        popover.show(moreBounds, moreOptions(summary).map { (label, action) ->
                            PopoverItem(label, destructive = label.startsWith("Przenieś do kosza")) { action() }
                        }, placement = PopoverPlacement.BelowStart)
                    }
                }
                DetailsAction("Wróć do wiadomości", !busy, onBack)
            }
        }
    }
    if (simPicker) SimPicker(state.sims, (state.sim as? SimChoice.Ready)?.sim?.id, model::selectSim, { simPicker = false })
    if (summary != null) when (dialog) {
        DetailsDialog.Call -> ChoiceDialog("Wybierz numer", numbers.map { "${it.label} · ${it.address.raw}" }, ::dial, { dialog = null })
        DetailsDialog.Mute -> ChoiceDialog("Powiadomienia tej rozmowy", listOf("Włącz powiadomienia", "Wycisz na godzinę", "Wycisz na 8 godzin", "Wycisz do odwołania"), { choice ->
            change {
                val at = container.clock.now().toEpochMilli()
                val until = when (choice) { 1 -> at + 3_600_000; 2 -> at + 28_800_000; 3 -> Long.MAX_VALUE; else -> 0L }
                container.notifications.update { it.copy(mutedUntil = it.mutedUntil + (summary.id.value to until)) }
            }
        }, { dialog = null })
        DetailsDialog.More -> Unit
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

@Composable
private fun DetailsAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextAction(label, onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled)
}

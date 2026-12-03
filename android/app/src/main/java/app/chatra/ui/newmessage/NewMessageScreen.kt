package app.chatra.ui.newmessage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.*
import app.chatra.core.designsystem.icon.*
import app.chatra.core.designsystem.theme.*
import app.chatra.core.model.*
import app.chatra.ui.*
import app.chatra.ui.common.*
import app.chatra.ui.settings.PermissionCard
import app.chatra.platform.AccessFeature

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewMessageScreen(model: NewMessageViewModel, onCancel: () -> Unit, onSent: (ConversationId) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    var editorText by remember(model) { mutableStateOf(state.text) }
    var recipientInput by remember(model) { mutableStateOf(state.input) }
    LaunchedEffect(model, state.text, state.input) {
        if (state.text == model.currentText) editorText = state.text
        if (state.input == model.currentRecipientInput) recipientInput = state.input
    }
    val chrome = LocalChrome.current
    val density = LocalDensity.current
    val largeFont = density.fontScale > 1.15f
    var composerHeight by remember { mutableIntStateOf(0) }
    val keyboard = LocalSoftwareKeyboardController.current
    val savedDrafts by model.drafts.collectAsStateWithLifecycle()
    var draftPicker by remember { mutableStateOf(false) }
    var simPicker by remember { mutableStateOf(false) }
    ChatraScreen(Backgrounds.NewMessage, floating = {
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().onSizeChanged { composerHeight = it.height }.padding(start = 12.dp, end = 12.dp, bottom = chrome.bottom(26.dp)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                GlassSurface(GlassStyles.SimChip, RoundedCornerShape(16.dp), Modifier.heightIn(min = 34.dp).semantics { role = Role.Button; contentDescription = "Wybierz kartę SIM" }.pressable({ simPicker = true })) {
                    Row(Modifier.heightIn(min = 34.dp).padding(start = 8.dp, end = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(ChatraIcons.Sim, 16.dp, ChatraColors.TextPrimary)
                        BasicText((state.sim as? SimChoice.Ready)?.sim?.label ?: if (state.sim is SimChoice.NoSim) "Brak karty SIM" else "Wybierz SIM", Modifier.weight(1f, fill = false), style = chatraText(13f, 600))
                        Icon(ChatraIcons.ChevronDown, 14.dp, ChatraColors.TextPrimary)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    BasicText(state.operationLabel, style = chatraText(12f, color = ChatraColors.TextTertiary))
                    if (!LocalContainer.current.referenceFrame && state.counterEnabled && state.text.isNotEmpty() && state.mode != RecipientMode.GroupMms) app.chatra.ui.common.SmsCounterAction(state.text, (state.sim as? SimChoice.Ready)?.sim?.id, model::text)
                }
            }
            GlassSurface(GlassStyles.Input.copy(from = ChatraColors.white(.88f), to = ChatraColors.white(.62f)), RoundedCornerShape(24.dp), Modifier.fillMaxWidth(), shadows = listOf(Shadows.Control)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicTextField(editorText, { model.text(it); editorText = model.currentText }, Modifier.weight(1f).heightIn(max = 120.dp).semantics { contentDescription = "Treść wiadomości" }, readOnly = state.busy, textStyle = chatraText(16f), maxLines = 5, decorationBox = { field -> Box { if (editorText.isEmpty()) BasicText("Wiadomość SMS", style = chatraText(16f, color = ChatraColors.TextSecondary)); field() } })
                    Box(Modifier.size(40.dp).clip(CircleShape).background(if (state.canSend) ChatraColors.Accent else ChatraColors.ink(.12f)).semantics { role = Role.Button; contentDescription = "Wyślij"; if (!state.canSend) disabled() }.pressable({ keyboard?.hide(); model.send(onSent) }, state.canSend), contentAlignment = Alignment.Center) { Icon(ChatraIcons.ArrowUp, 20.dp, if (state.canSend) Color.White else ChatraColors.TextSecondary, 2.4f) }
                }
            }
        }
    }) {
        val bottom = if (LocalContainer.current.referenceFrame) chrome.bottom(26.dp) + 120.dp else with(density) { composerHeight.toDp() } + 12.dp
        Column(Modifier.fillMaxSize().padding(bottom = bottom).verticalScroll(rememberScrollState(), flingBehavior = app.chatra.ui.common.rememberChatraFling()).padding(start = 16.dp, end = 16.dp, top = chrome.top(20.dp)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetHandle()
            if (largeFont) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextAction("Anuluj", { keyboard?.hide(); model.leave(onCancel) })
                    if (!LocalContainer.current.isDemo) TextAction("Szkice", { draftPicker = true }, enabled = !state.busy)
                }
                BasicText("Nowa wiadomość", Modifier.semantics { heading() }, style = chatraText(17f, 700))
            } else {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    TextAction("Anuluj", { keyboard?.hide(); model.leave(onCancel) }, Modifier.width(70.dp))
                    BasicText("Nowa wiadomość", Modifier.semantics { heading() }, style = chatraText(17f, 700))
                    if (!LocalContainer.current.isDemo) TextAction("Szkice", { draftPicker = true }, Modifier.width(70.dp), enabled = !state.busy) else Spacer(Modifier.width(70.dp))
                }
            }
            GlassSurface(GlassStyles.Input.copy(from = ChatraColors.white(.88f), to = ChatraColors.white(.62f)), RoundedCornerShape(22.dp), Modifier.fillMaxWidth(), shadows = listOf(Shadows.Search)) {
                FlowRow(Modifier.padding(start = 14.dp + cssBorder(), end = 10.dp + cssBorder(), top = 8.dp + cssBorder(), bottom = 8.dp + cssBorder()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    BasicText("Do:", Modifier.padding(end = 2.dp), style = chatraText(16f, color = ChatraColors.TextSecondary))
                    state.recipients.forEachIndexed { i, p ->
                        Row(Modifier.widthIn(max = 300.dp).heightIn(min = 30.dp).clip(RoundedCornerShape(15.dp)).background(ChatraColors.Accent.copy(alpha = .12f)).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            BasicText(p.label, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = chatraText(15f, 600, color = ChatraColors.Link))
                            Box(Modifier.size(24.dp).semantics { role = Role.Button; contentDescription = "Usuń: ${p.label}" }.pressable({ model.remove(i) }), contentAlignment = Alignment.Center) { Icon(ChatraIcons.Close, 12.dp, ChatraColors.Link, 2.4f) }
                        }
                    }
                    BasicTextField(recipientInput, { model.input(it); recipientInput = model.currentRecipientInput }, Modifier.widthIn(min = 100.dp).weight(1f).heightIn(min = 30.dp).semantics { contentDescription = "Dodaj odbiorcę" }, readOnly = state.busy, singleLine = true, textStyle = chatraText(16f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { model.addInput() }), decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { if (recipientInput.isEmpty()) BasicText("Imię lub numer", style = chatraText(16f, color = ChatraColors.TextSecondary)); field() } })
                }
            }
            if (state.input.isNotBlank()) TextAction("Dodaj numer", model::addInput)
            if (state.attachmentCount > 0) {
                BasicText("Wybrane pliki: ${state.attachmentCount}. Wyślemy je jako MMS; tekst i pliki pozostają w szkicu do przyjęcia operacji.", style = chatraText(14f, color = ChatraColors.TextSecondary))
                app.chatra.ui.common.TextAction("Usuń załączniki", model::clearAttachments)
            }
            state.error?.let { BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(14f, color = ChatraColors.ErrorText)) }
            if (!state.sendingAvailable) BasicText("Wysyłanie jest niedostępne. Treść pozostaje w szkicu.", style = chatraText(14f, color = ChatraColors.TextSecondary))
            if (!state.counter.preservesText) BasicText("System zmieniłby treść. Zmień ją świadomie i sprawdź podgląd licznika.", style = chatraText(14f, color = ChatraColors.ErrorText))
            if (state.text.length > 16384) BasicText("Wiadomość jest zbyt długa. Podziel ją przed wysłaniem.", style = chatraText(14f, color = ChatraColors.ErrorText))
            app.chatra.ui.settings.PermissionPrompt(AccessFeature.Contacts)
            app.chatra.ui.settings.PermissionPrompt(AccessFeature.Sms)
            if (state.recipients.size > 1) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText("Jak wysłać do ${state.recipients.size} osób?", Modifier.padding(start = 4.dp), style = chatraText(15f, 600))
                        SendOption(state.mode != RecipientMode.GroupMms, "Wyślij osobno do każdego", "Każdy dostanie własny SMS. Odpowiedzi wrócą do osobnych rozmów. Nikt nie zobaczy numerów pozostałych.") { model.mode(RecipientMode.SeparateSms) }
                        SendOption(state.mode == RecipientMode.GroupMms, "Rozmowa grupowa MMS", "Wszyscy zobaczą odpowiedzi i swoje numery telefonów. Działanie zależy od operatorów i telefonów uczestników.") { model.mode(RecipientMode.GroupMms) }
                    }
            }
            if (state.suggestions.isNotEmpty()) GlassSurface(GlassStyles.Card, RoundedCornerShape(22.dp), Modifier.fillMaxWidth()) {
                Column(Modifier.padding(cssBorder())) {
                    SectionLabel("Sugerowane", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp))
                    state.suggestions.forEachIndexed { i, p ->
                        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { role = Role.Button }.pressable({ model.add(p) }).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (i == state.suggestions.lastIndex) 12.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(AvatarContent.Initials(p.initials()), if (i == 0) AvatarTones.Lilac else AvatarTones.Slate, 40.dp, chatraText(15f, 600))
                            Column(Modifier.weight(1f)) {
                                BasicText(p.label, style = chatraText(16f, 500))
                                BasicText(if (p.label == "Marek (praca)" && LocalContainer.current.isDemo) "służbowy · zwykle z SIM 2" else "komórka · ${p.address.raw}", style = chatraText(13f, color = ChatraColors.TextSecondary))
                            }
                            Icon(ChatraIcons.PlusCircle, 20.dp, ChatraColors.Accent)
                        }
                    }
                }
            }
        }
    }
    if (draftPicker) {
        val choices = savedDrafts.filter { it.conversationId == null && (it.text.isNotEmpty() || it.recipients.isNotEmpty() || it.recipientInput.isNotEmpty()) }
        ChoiceDialog("Szkice", choices.map { "${it.recipients.joinToString { a -> a.raw }} · ${it.text.take(60)}" }.ifEmpty { listOf("Brak zapisanych szkiców") },
            { index -> choices.getOrNull(index)?.let(model::restore) }, { draftPicker = false })
    }
    if (simPicker) app.chatra.ui.common.SimPicker(state.sims, (state.sim as? SimChoice.Ready)?.sim?.id, model::sim, { simPicker = false })
}

@Composable
private fun SendOption(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    RadioOption(selected, onClick, radius = 20.dp, verticalPadding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(title, style = chatraText(16f, 600))
            BasicText(detail, style = chatraText(13f, lineHeight = 18f, color = ChatraColors.TextSecondary))
        }
    }
}

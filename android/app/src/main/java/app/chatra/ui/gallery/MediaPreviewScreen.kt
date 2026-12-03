package app.chatra.ui.gallery

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.component.GlassCircleButton
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.*
import app.chatra.local.GalleryFiles
import app.chatra.ui.ChatraScreen
import app.chatra.ui.LocalChrome
import app.chatra.ui.common.TextAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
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
    val activeId = AttachmentId(selectedId)
    var album by remember(id) { mutableStateOf(emptyList<GalleryItem>()) }
    var item by remember(id) { mutableStateOf<GalleryItem?>(null) }
    var loading by remember(id) { mutableStateOf(true) }
    var busy by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var saveUri by rememberSaveable(id.value) { mutableStateOf<String?>(null) }
    var saveSource by rememberSaveable(id.value) { mutableStateOf<String?>(null) }
    LaunchedEffect(gallery, conversation, activeId, access) {
        combine(gallery.changes, access) { _, allowed -> allowed }.collectLatest { allowed ->
            item = null
            error = null
            album = emptyList()
            loading = allowed
            if (allowed) {
                try {
                    val metadata = gallery.find(conversation, activeId)
                    album = metadata?.takeUnless { it.isLink }?.let { gallery.album(conversation, it.source) }.orEmpty()
                    item = if (metadata?.availability == GalleryAvailability.Available && gallery.readable(metadata.id) == null) metadata.copy(availability = GalleryAvailability.Missing) else metadata
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { error = "Nie udało się odczytać załącznika." }
            }
            loading = false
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
        } else {
            val export = files.export(conversation, activeId)
            val intent = Intent(if (share) Intent.ACTION_SEND else Intent.ACTION_VIEW).apply {
                if (share) { type = export.mime; putExtra(Intent.EXTRA_STREAM, export.uri) }
                else setDataAndType(export.uri, export.mime)
                clipData = ClipData.newUri(context.contentResolver, export.name, export.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(if (share) Intent.createChooser(intent, "Udostępnij plik") else intent)
        }
    }
    ChatraScreen(Backgrounds.Conversation) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = app.chatra.ui.common.rememberChatraFling())
            .padding(start = 16.dp, end = 16.dp, top = chrome.top(24.dp), bottom = chrome.bottom(24.dp))
            .semantics { paneTitle = "Podgląd załącznika" }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircleButton(ChatraIcons.ChevronLeft, "Wróć", onBack, size = 48.dp)
                BasicText("Podgląd", Modifier.weight(1f).semantics { heading() }, style = chatraText(22f, 700))
            }
            val current = item
            if (current == null) BasicText(if (loading) "Wczytywanie…" else "Element jest niedostępny. Sprawdź dostęp do wiadomości lub wróć do galerii.", style = chatraText(16f))
            else {
                val position = album.indexOfFirst { it.id == current.id }
                if (album.size > 1 && position >= 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextAction("Poprzedni plik", { selectedId = album[position - 1].id.value }, Modifier.heightIn(min = 48.dp), enabled = !busy && position > 0)
                    BasicText("${position + 1} / ${album.size}", Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(16f, 600))
                    TextAction("Następny plik", { selectedId = album[position + 1].id.value }, Modifier.heightIn(min = 48.dp), enabled = !busy && position < album.lastIndex)
                }
                BasicText(current.label, style = chatraText(18f, 600))
                BasicText(current.availability.label(), style = chatraText(15f))
                if (current.availability == GalleryAvailability.Available) {
                    when {
                        current.mime.startsWith("image/") -> MediaImage(current, 2048, Modifier.fillMaxWidth().height(340.dp))
                        current.mime.startsWith("video/") -> key(current.id) { VideoPreview(current) { error = "Nie można odtworzyć filmu. Możesz spróbować otworzyć go w innej aplikacji." } }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextAction(if (current.isLink) "Otwórz link" else "Otwórz w aplikacji", { open(false) }, Modifier.heightIn(min = 48.dp), enabled = !busy)
                        TextAction("Udostępnij", { open(true) }, Modifier.heightIn(min = 48.dp), enabled = !busy)
                        if (!current.isLink) TextAction("Zapisz", {
                            runAction {
                                val export = files.export(conversation, activeId)
                                saveUri = export.uri.toString()
                                saveSource = current.source.toString()
                                save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                    .setType(export.mime).putExtra(Intent.EXTRA_TITLE, export.name))
                            }
                        }, Modifier.heightIn(min = 48.dp), enabled = !busy)
                    }
                }
                TextAction("Pokaż w rozmowie", {
                    runAction {
                        val verified = gallery.find(conversation, activeId) ?: error("source_unavailable")
                        onSource(verified.source)
                    }
                }, Modifier.heightIn(min = 48.dp), enabled = !busy)
            }
            error?.let { BasicText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = chatraText(15f, color = ChatraColors.TextSecondary)) }
        }
    }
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
        modifier = Modifier.fillMaxWidth().height(280.dp),
        onRelease = { it.stopPlayback() },
    )
}

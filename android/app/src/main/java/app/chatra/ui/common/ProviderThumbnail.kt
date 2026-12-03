package app.chatra.ui.common

import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import app.chatra.core.designsystem.theme.ChatraType
import app.chatra.core.model.AttachmentSummary
import app.chatra.ui.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dekodowanie dopiero po wejściu bąbelka do LazyColumn; bez kopiowania oryginału. */
@Composable
fun ProviderThumbnail(attachment: AttachmentSummary, height: Dp = 140.dp, showLabel: Boolean = true) {
    val context = LocalContext.current
    val container = LocalContainer.current
    var complete by remember(attachment.id, attachment.contentUri) { mutableStateOf(false) }
    val bitmap by produceState(attachment.contentUri?.let { ImageCache.get(it, 384) }, attachment.contentUri) {
        val uri = attachment.contentUri ?: run { complete = true; return@produceState }
        if (value != null) { complete = true; return@produceState }
        if (!attachment.mimeType.startsWith("image/")) { complete = true; return@produceState }
        value = withContext(Dispatchers.IO) {
            if (!container.isDemo && !container.smsRole.isHeld()) return@withContext null
            runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))) { decoder, info, _ ->
                val scale = minOf(1f, 384f / maxOf(info.size.width, info.size.height))
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.asImageBitmap() }.getOrNull()?.also { ImageCache.put(uri, 384, it) }
        }
        complete = true
    }
    Column(Modifier.widthIn(max = 270.dp)) {
        bitmap?.let { Image(it, attachment.label, Modifier.fillMaxWidth().height(height), contentScale = ContentScale.Fit) }
        if (bitmap == null) Box(Modifier.fillMaxWidth().height(height), contentAlignment = androidx.compose.ui.Alignment.Center) {
            BasicText(when {
                attachment.mimeType.startsWith("video/") -> "Film"
                !attachment.mimeType.startsWith("image/") -> "Plik"
                complete -> "Miniatura niedostępna"
                else -> "Wczytywanie…"
            }, style = ChatraType.Preview)
        }
        if (showLabel) BasicText(attachment.label, style = ChatraType.Preview)
    }
}

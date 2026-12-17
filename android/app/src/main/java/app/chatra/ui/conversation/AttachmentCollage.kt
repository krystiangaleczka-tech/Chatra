package app.chatra.ui.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.AttachmentId
import app.chatra.core.model.AttachmentSummary
import app.chatra.ui.common.ProviderThumbnail

/** The caller supplies attachments from one MessageRef in their original order. Voice notes get a player above the tiles. */
@Composable
internal fun AttachmentCollage(attachments: List<AttachmentSummary>, onOpen: (AttachmentId) -> Unit, modifier: Modifier = Modifier, outgoing: Boolean = false) {
    val (voice, media) = attachments.partition { it.mimeType.startsWith("audio/") }
    if (voice.isEmpty()) { Collage(attachments, onOpen, modifier); return }
    Column(horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        voice.forEach { VoiceNote(it.contentUri, outgoing, Modifier.width(232.dp)) }
        Collage(media, onOpen, modifier)
    }
}

@Composable
private fun Collage(attachments: List<AttachmentSummary>, onOpen: (AttachmentId) -> Unit, modifier: Modifier) {
    if (attachments.isEmpty()) return
    Column(modifier.widthIn(max = 298.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (attachments.size == 1) Tile(attachments, 0, 160.dp, onOpen, Modifier.fillMaxWidth())
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tile(attachments, 0, if (attachments.size == 3) 200.dp else 108.dp, onOpen, Modifier.weight(1f))
                if (attachments.size == 3) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tile(attachments, 1, 98.dp, onOpen, Modifier.fillMaxWidth())
                    Tile(attachments, 2, 98.dp, onOpen, Modifier.fillMaxWidth())
                } else Tile(attachments, 1, 108.dp, onOpen, Modifier.weight(1f))
            }
            if (attachments.size >= 4) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tile(attachments, 2, 108.dp, onOpen, Modifier.weight(1f))
                Tile(attachments, 3, 108.dp, onOpen, Modifier.weight(1f), remaining = attachments.size - 4)
            }
        }
    }
}

@Composable
private fun Tile(attachments: List<AttachmentSummary>, index: Int, height: Dp, onOpen: (AttachmentId) -> Unit, modifier: Modifier, remaining: Int = 0) {
    val attachment = attachments[index]
    val label = "${attachment.label}, załącznik ${index + 1} z ${attachments.size}" + if (remaining > 0) ", jeszcze $remaining" else ""
    Box(modifier.height(height).clip(RoundedCornerShape(10.dp)).background(ChatraColors.white(.65f))
        .clickable(role = Role.Button, onClickLabel = "Otwórz podgląd") { onOpen(attachment.id) }
        .semantics(mergeDescendants = true) { contentDescription = label }) {
        ProviderThumbnail(attachment, height, showLabel = false)
        if (remaining > 0) BasicText("+$remaining", Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .7f)).padding(8.dp),
            style = chatraText(18f, 700, color = Color.White))
    }
}

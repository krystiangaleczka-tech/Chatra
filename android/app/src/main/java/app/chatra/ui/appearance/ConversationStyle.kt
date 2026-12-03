package app.chatra.ui.appearance

import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.chatra.core.designsystem.background.CssBackground
import app.chatra.core.designsystem.theme.AppearanceTokens
import app.chatra.core.designsystem.theme.LocalAppearanceTokens
import app.chatra.core.model.AppearanceOverride
import app.chatra.core.model.ConversationBackground
import app.chatra.ui.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val LocalConversationStyle = staticCompositionLocalOf<AppearanceOverride?> { null }

internal fun conversationBackground(base: CssBackground, tokens: AppearanceTokens, style: AppearanceOverride?): CssBackground {
    if (tokens.contrast) return CssBackground(tokens.background, emptyList())
    val color = when (style?.background) {
        ConversationBackground.Blue -> if (tokens.dark) Color(0xFF162B43) else Color(0xFFDDEAFF)
        ConversationBackground.Rose -> if (tokens.dark) Color(0xFF36232E) else Color(0xFFF9E2E8)
        ConversationBackground.Neutral, ConversationBackground.Photo -> tokens.background
        null -> return base
    }
    return CssBackground(color, emptyList())
}

@Composable
internal fun rememberConversationPhoto(): ImageBitmap? {
    val style = LocalConversationStyle.current
    val id = style?.backgroundPhoto
    if (style?.background != ConversationBackground.Photo || id == null || LocalAppearanceTokens.current.contrast) return null
    val media = LocalContainer.current.media
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(null, id, media) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = media.preview(id) ?: return@runCatching null
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(file.uri))) { decoder, info, _ ->
                    val scale = minOf(1f, 1280f / maxOf(info.size.width, info.size.height))
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.asImageBitmap()
            }.getOrNull()
        }
    }
    return photo
}

/** An opaque-tone scrim keeps text readable even over a low-contrast photograph. */
internal fun DrawScope.drawConversationPhoto(photo: ImageBitmap?, dark: Boolean) {
    if (photo == null || size == Size.Zero) return
    val scale = maxOf(size.width / photo.width, size.height / photo.height)
    val width = (size.width / scale).toInt().coerceIn(1, photo.width)
    val height = (size.height / scale).toInt().coerceIn(1, photo.height)
    drawImage(photo, srcOffset = IntOffset((photo.width - width) / 2, (photo.height - height) / 2), srcSize = IntSize(width, height),
        dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)))
    drawRect(if (dark) Color.Black.copy(alpha = .85f) else Color.White.copy(alpha = .88f))
}

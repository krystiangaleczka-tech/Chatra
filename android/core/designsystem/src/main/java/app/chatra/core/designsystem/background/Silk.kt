package app.chatra.core.designsystem.background

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Ciemna tapeta „jedwab” launchera Luma (repozytorium ios27-launcher-android, `Pictures.silk`, paleta
 * domyślna „dusk”): te same kontury Béziera, gradienty i dithering. Rysowana raz, poza wątkiem UI, do
 * bitmapy 1260 × 2730 jak w launcherze i kładziona na ekran jak tapeta (pokrycie, środek).
 */
object Silk {
    @Volatile private var cached: ImageBitmap? = null

    /** Gotowa tapeta albo null, jeśli jeszcze nie powstała. */
    val ready: ImageBitmap? get() = cached

    suspend fun load(): ImageBitmap = cached ?: withContext(Dispatchers.Default) {
        cached ?: render().asImageBitmap().also { cached = it }
    }

    private val shades = listOf(
        0xFF242047, 0xFF885197, 0xFFFFAA8A, 0xFFCE4C69, 0xFF421737, 0xFFF78972, 0xFF472856, 0xFF101329,
    ).map { it.toInt() }

    internal fun render(): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        Canvas(bitmap).apply {
            scale(1.26f, 1.26f)
            fun fill(path: Path?, ax: Float, ay: Float, bx: Float, by: Float, vararg colors: Int) {
                paint.shader = LinearGradient(ax, ay, bx, by, colors.map { shades[it] }.toIntArray(), null, Shader.TileMode.CLAMP)
                if (path == null) drawRect(0f, 0f, 1000f, 2200f, paint) else drawPath(path, paint)
            }
            fill(null, 150f, -50f, 800f, 1230f, 0, 1, 3, 2)
            val arc = Path().apply {
                moveTo(-10f, 1270f)
                cubicTo(440f, 790f, 840f, 1160f, 1020f, 130f)
                lineTo(1020f, 2200f)
                lineTo(-10f, 2200f)
                close()
            }
            fill(arc, 260f, 890f, 630f, 1510f, 2, 5, 3, 4)
            val wave = Path().apply {
                moveTo(-50f, 1740f)
                cubicTo(80f, 1000f, 1030f, 1240f, 1050f, 510f)
                lineTo(1050f, 2200f)
                lineTo(-50f, 2200f)
                close()
            }
            fill(wave, 420f, 1080f, 830f, 1840f, 2, 3, 4, 0)
            for (i in 0..4) {
                val n = i * 18f
                val ribbon = Path().apply {
                    moveTo(-50f, 1950f + n)
                    cubicTo(100f + n, 1260f, 800f + n, 1370f + n, 1110f, 740f + n * 2)
                    lineTo(1110f, 2200f)
                    lineTo(-50f, 2200f)
                    close()
                }
                fill(ribbon, 250f, 1330f + n, 720f, 2020f, if (i == 0) 5 else 6, if (i == 4) 0 else 4, 7)
                paint.shader = LinearGradient(0f, 1700f, 900f, 1150f, 0x08FFFFFF, 0x79FFFFFF, Shader.TileMode.CLAMP)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = if (i == 0) 2f else .9f
                drawPath(ribbon, paint)
                paint.style = Paint.Style.FILL
            }
            paint.shader = RadialGradient(910f, 550f, 730f, 0x60FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            drawRect(0f, 0f, 1000f, 2200f, paint)
        }
        return bitmap
    }

    internal const val WIDTH = 1260
    internal const val HEIGHT = 2730
}

/** Tapeta jedwab, gdy [enabled]; null, dopóki się rysuje (wtedy zostaje zwykłe tło). */
@Composable
fun rememberSilk(enabled: Boolean): ImageBitmap? {
    val silk by produceState(Silk.ready, enabled) { if (enabled && value == null) value = Silk.load() }
    return if (enabled) silk else null
}

/** Położenie tapety o rozmiarze [image] w [area]: pokrycie i środek, jak `Paper(x = .5, y = .5, zoom = 1)` launchera. */
internal fun silkPlacement(area: Size, image: IntSize): Pair<IntOffset, IntSize> {
    val scale = max(area.width / image.width, area.height / image.height)
    val w = (image.width * scale).roundToInt()
    val h = (image.height * scale).roundToInt()
    return IntOffset(((area.width - w) / 2f).roundToInt(), ((area.height - h) / 2f).roundToInt()) to IntSize(w, h)
}

fun DrawScope.drawSilk(image: ImageBitmap, area: Size = size) {
    val (offset, dst) = silkPlacement(area, IntSize(image.width, image.height))
    drawImage(image, dstOffset = offset, dstSize = dst, filterQuality = FilterQuality.Medium)
}

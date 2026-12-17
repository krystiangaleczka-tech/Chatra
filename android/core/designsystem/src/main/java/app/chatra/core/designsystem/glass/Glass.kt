package app.chatra.core.designsystem.glass

import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Parametry `backdrop-filter` i powierzchni z HTML: rozmycie (odchylenie standardowe CSS),
 * saturacja, gradient liniowy pod kątem CSS, obramowanie i wewnętrzny refleks u góry.
 */
@Immutable
data class GlassStyle(
    val blur: Dp,
    val saturation: Float,
    val angleDegrees: Float,
    val from: Color,
    val to: Color,
    val border: Color,
    val borderWidth: Dp = 1.dp,
    val topHighlight: Color = Color.Transparent,
    val lens: GlassLens? = null,
)

/**
 * Szkło nad [backdrop]: scena → fragment pod panelem → rozmycie, saturacja i refrakcja → maska kształtu →
 * gradient powierzchni → refleks → obramowanie → ostra treść. Treść nie jest rozmywana.
 * Przy [matte] (ograniczenie przezroczystości) rysowana jest tylko nieprzezroczysta powierzchnia.
 */
fun Modifier.glass(
    backdrop: Backdrop?,
    shape: Shape,
    style: GlassStyle,
    matte: Boolean = false,
): Modifier = this then GlassElement(backdrop, shape, style, matte)

private data class GlassElement(
    val backdrop: Backdrop?,
    val shape: Shape,
    val style: GlassStyle,
    val matte: Boolean,
) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(backdrop, shape, style, matte)
    override fun update(node: GlassNode) {
        node.backdrop = backdrop
        node.shape = shape
        node.style = style
        node.matte = matte
        node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "glass"
    }
}

private class GlassNode(
    var backdrop: Backdrop?,
    var shape: Shape,
    var style: GlassStyle,
    var matte: Boolean,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var blurLayer: GraphicsLayer? = null

    /**
     * Scena przesunięta pod panel. Przesunięcie to właściwość warstwy (RenderNode), więc ruch panelu —
     * np. przewijanie przy górze skrzynki — nie wymaga ponownego nagrania ani rysowania węzła. HWUI i tak
     * przelicza rozmycie, bo zmiana właściwości uszkadza warstwę z efektem. Przerysowanie węzła przy każdym
     * przesunięciu kosztowało na A15 kilka ms wątku UI na klatkę.
     */
    private var shiftLayer: GraphicsLayer? = null
    private var position = Offset.Unspecified
    private var effectFor: EffectKey? = null
    private var lensFilter: LiquidLens? = null

    /** Ostatnio nagrana warstwa rozmycia (scena, rozmiar, skala, zapas); położenie nie należy do klucza. */
    private var recordedFor: RecordKey? = null

    /** Zapas warstwy rozmycia z ostatniego rysowania (px) — potrzebny do przesunięcia sceny bez rysowania. */
    private var margin = Float.NaN

    override fun onDetach() = releaseLayers()

    private fun releaseLayers() {
        val graphics = requireGraphicsContext()
        blurLayer?.let(graphics::releaseGraphicsLayer)
        shiftLayer?.let(graphics::releaseGraphicsLayer)
        blurLayer = null
        shiftLayer = null
        effectFor = null
        lensFilter = null
        recordedFor = null
        margin = Float.NaN
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val p = coordinates.positionInRoot()
        if (p == position) return
        val first = !position.isSpecified
        position = p
        if (first || (!matte && !shiftScene())) invalidateDraw()
    }

    /** Ustawia przesunięcie sceny pod panelem; false, gdy warstwa nie jest jeszcze nagrana. */
    private fun shiftScene(): Boolean {
        val source = backdrop ?: return false
        val shift = shiftLayer ?: return false
        if (recordedFor == null || margin.isNaN() || !source.positionInRoot.isSpecified || !position.isSpecified) return false
        val offset = position - source.positionInRoot
        shift.translationX = margin - offset.x
        shift.translationY = margin - offset.y
        return true
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = outline.toPath()
        val source = backdrop
        // Płótno programowe nie obsługuje RenderEffect. Mat nie potrzebuje tekstur
        // i przy zmianie ustawień może od razu oddać obie warstwy.
        val opaque = matte || !drawContext.canvas.nativeCanvas.isHardwareAccelerated
        if (opaque && blurLayer != null) releaseLayers()
        if (!opaque && source != null && source.recorded &&
            source.positionInRoot.isSpecified && position.isSpecified
        ) {
            val layer = blurLayer ?: requireGraphicsContext().createGraphicsLayer().also { blurLayer = it }
            val shift = shiftLayer ?: requireGraphicsContext().createGraphicsLayer().also { shiftLayer = it }
            drawBackdrop(source, layer, shift, path, outline)
        }
        val surface = if (opaque) style.copy(from = style.from.copy(alpha = 1f), to = style.to.copy(alpha = 1f)) else style
        drawOutline(outline, cssLinearGradient(surface.angleDegrees, size, surface.from, surface.to))
        if (style.lens != null && !opaque) {
            drawLiquidRim(outline, path, style.borderWidth.toPx())
        } else {
            drawTopHighlight(path)
            clipPath(path) { drawOutline(outline, style.border, style = Stroke(width = style.borderWidth.toPx() * 2)) }
        }
        drawContent()
    }

    private fun DrawScope.drawBackdrop(source: Backdrop, layer: GraphicsLayer, shift: GraphicsLayer, clip: Path, outline: Outline) {
        val lens = style.lens
        val sigma = (lens?.blur ?: style.blur).toPx()
        val margin = ceil(sigma * 3f)
        // Zachowaj oszczędność CH003 także przy lżejszym rozmyciu. Ostry rant powstaje
        // osobno, w pełnej rozdzielczości, podobnie jak tekst i ikony.
        val k = if (lens == null) downsample(sigma) else lensScale(sigma, density)
        val geometry = if (lens != null && outline is Outline.Rounded && Build.VERSION.SDK_INT >= 33) {
            lensGeometry(outline.roundRect, lens.depth.toPx(), margin, k)
        } else null
        val key = EffectKey(sigma * k, style.saturation, geometry)
        if (effectFor != key) {
            val r = sigmaToRadius(key.sigma)
            val blurred = RenderEffect.createColorFilterEffect(
                ColorMatrixColorFilter(ColorMatrix().apply { setToSaturation(style.saturation) }.values),
                RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP),
            )
            val effect = if (geometry != null && Build.VERSION.SDK_INT >= 33) {
                val filter = lensFilter ?: LiquidLens().also { lensFilter = it }
                filter.applyTo(blurred, geometry)
            } else blurred
            layer.renderEffect = effect.asComposeRenderEffect()
            effectFor = key
        }
        val layerSize = IntSize(ceil((size.width + 2 * margin) * k).toInt(), ceil((size.height + 2 * margin) * k).toInt())
        // Nagrywać tylko po zmianie rozmiaru panelu lub sceny. Zmiany treści sceny przechodzą same przez
        // odwołanie do jej RenderNode, a niezmieniona warstwa pozwala HWUI nie liczyć rozmycia od nowa,
        // gdy przerysowuje się tylko treść panelu (np. przewijanie wariantów w arkuszu S04, CH003).
        // Położenie panelu ustawia shiftScene() jako przesunięcie warstwy sceny.
        val recordKey = RecordKey(source, source.layer.size, layerSize, k, margin)
        if (recordedFor != recordKey) {
            shift.record(source.layer.size) { drawLayer(source.layer) }
            layer.record(layerSize) {
                scale(k, k, pivot = Offset.Zero) { drawLayer(shift) }
            }
            recordedFor = recordKey
        }
        this@GlassNode.margin = margin
        shiftScene()
        clipPath(clip) {
            // Android 12 nie udostępnia RuntimeShader. Lekkie powiększenie wokół środka
            // zachowuje głębię i nie przesuwa maski ani treści.
            val zoom = if (lens != null && geometry == null) 1.035f else 1f
            scale(zoom) {
                translate(-margin, -margin) { scale(1f / k, 1f / k, pivot = Offset.Zero) { drawLayer(layer) } }
            }
        }
    }

    private fun DrawScope.drawTopHighlight(clip: Path) {
        if (style.topHighlight.alpha == 0f) return
        // CSS `inset 0 1px 0 color`: jasna linia 1 px wzdłuż górnej krawędzi wewnątrz kształtu.
        val line = 1.dp.toPx()
        clipPath(clip) {
            val inner = Path().apply {
                addOutline(shape.createOutline(Size(size.width, size.height), layoutDirection, this@drawTopHighlight))
                translate(Offset(0f, line))
            }
            clipPath(inner, clipOp = androidx.compose.ui.graphics.ClipOp.Difference) {
                drawRect(style.topHighlight)
            }
        }
    }
}

private data class EffectKey(val sigma: Float, val saturation: Float, val geometry: LensGeometry?)

private data class RecordKey(val source: Backdrop, val sourceSize: IntSize, val size: IntSize, val scale: Float, val margin: Float)

/** Maksymalnie 1,25 próbki na dp, nie mniej niż 1/4 rozdzielczości fizycznej. */
internal fun lensScale(sigmaPx: Float, density: Float) = minOf(downsample(sigmaPx), (1.25f / density).coerceIn(.25f, 1f))

/** Ostry refleks oraz cień wewnątrz obrysu. Także na Androidzie 12 i nad jednolitym tłem. */
internal fun DrawScope.drawLiquidRim(outline: Outline, clip: Path, width: Float) {
    val glint = Brush.linearGradient(
        0f to Color.White,
        .18f to Color.White.copy(alpha = .80f),
        .42f to Color.White.copy(alpha = .12f),
        .66f to Color.White.copy(alpha = .24f),
        .91f to Color.White.copy(alpha = .88f),
        1f to Color.White.copy(alpha = .42f),
        end = Offset(size.width, size.height),
    )
    clipPath(clip) {
        drawOutline(outline, Color(0x10203460), style = Stroke(width * 4.5f))
        drawOutline(outline, glint, style = Stroke(width * 2f))
    }
}

/**
 * Współczynnik próbkowania warstwy rozmycia: σ po zmniejszeniu ≥ 16 px (bez widocznych schodków przy
 * powiększeniu), najwyżej 4 × w każdej osi. Małe rozmycia zostają w pełnej rozdzielczości.
 */
internal fun downsample(sigmaPx: Float): Float = if (sigmaPx <= 16f) 1f else (16f / sigmaPx).coerceIn(0.25f, 1f)

/** HWUI zamienia „radius” RenderEffect na sigma = 0.57735 · r + 0.5; CSS blur() podaje sigma. */
internal fun sigmaToRadius(sigma: Float): Float = if (sigma <= 0.5f) 0f else (sigma - 0.5f) / 0.57735f

/** `linear-gradient(<angle>deg, from, to)`: 0° w górę, zgodnie z ruchem wskazówek, długość wg CSS. */
fun cssLinearGradient(angleDegrees: Float, size: Size, from: Color, to: Color): Brush {
    val a = angleDegrees * PI.toFloat() / 180f
    val dx = sin(a)
    val dy = -cos(a)
    val half = (abs(size.width * dx) + abs(size.height * dy)) / 2f
    val center = Offset(size.width / 2f, size.height / 2f)
    return Brush.linearGradient(
        colors = listOf(from, to),
        start = center - Offset(dx * half, dy * half),
        end = center + Offset(dx * half, dy * half),
    )
}

private fun Outline.toPath(): Path = Path().apply { addOutline(this@toPath) }

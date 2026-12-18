package app.chatra.core.designsystem.glass

import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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
)

/**
 * Szkło nad [backdrop]: scena → fragment pod panelem → rozmycie i saturacja → maska kształtu →
 * gradient powierzchni → refleks → obramowanie → ostra treść. Treść nie jest rozmywana.
 * Przy [matte] (ograniczenie przezroczystości) rysowana jest tylko nieprzezroczysta powierzchnia.
 * [liquid] (test, Android 13+): zamiast tego szkło launchera Luma — optyka nad ostrą i zmrożoną kopią
 * sceny, pigment i refleksy z shadera; gradient, refleks u góry i obramowanie stylu nie są wtedy rysowane.
 */
fun Modifier.glass(
    backdrop: Backdrop?,
    shape: Shape,
    style: GlassStyle,
    matte: Boolean = false,
    liquid: LiquidSurface? = null,
): Modifier = this then GlassElement(backdrop, shape, style, matte, liquid)

private data class GlassElement(
    val backdrop: Backdrop?,
    val shape: Shape,
    val style: GlassStyle,
    val matte: Boolean,
    val liquid: LiquidSurface?,
) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(backdrop, shape, style, matte, liquid)
    override fun update(node: GlassNode) {
        node.backdrop = backdrop
        node.shape = shape
        node.style = style
        node.matte = matte
        node.liquid = liquid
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
    var liquid: LiquidSurface?,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {

    private var blurLayer: GraphicsLayer? = null

    /**
     * Scena przesunięta pod panel. Przesunięcie to właściwość warstwy (RenderNode), więc ruch panelu —
     * np. przewijanie przy górze skrzynki — nie wymaga ponownego nagrania ani rysowania węzła. HWUI i tak
     * przelicza rozmycie, bo zmiana właściwości uszkadza warstwę z efektem. Przerysowanie węzła przy każdym
     * przesunięciu kosztowało na A15 kilka ms wątku UI na klatkę.
     */
    private var shiftLayer: GraphicsLayer? = null
    private var position = Offset.Unspecified
    /** Klucz efektu warstwy rozmycia: zwykłe szkło lub karta liquid-glass-react ([CardBlur]). */
    private var effectFor: Any? = null

    /** Ostatnio nagrana warstwa rozmycia (scena, rozmiar, skala, zapas); położenie nie należy do klucza. */
    private var recordedFor: Any? = null

    /** Zapas warstwy rozmycia z ostatniego rysowania (px) — potrzebny do przesunięcia sceny bez rysowania. */
    private var margin = Float.NaN

    /** Liquid Glass: ostra i zmrożona kopia sceny obok siebie, z przebiegiem optyki jako efektem warstwy. */
    private var opticsLayer: GraphicsLayer? = null
    private var opticsRecordedFor: Any? = null
    private var opticsEffectFor: Any? = null

    /** Scena, za którą panel podąża ([Backdrop.followers]); przesunięcie sceny przestawia tylko warstwy. */
    private var followed: Backdrop? = null
    private val follow: () -> Unit = { if (isAttached && !matte && !shiftScene()) invalidateDraw() }

    private fun track(source: Backdrop?) {
        if (followed === source) return
        followed?.followers?.remove(follow)
        source?.followers?.add(follow)
        followed = source
    }

    /** Wycinek wspólnej zmrożonej sceny ([Frost]) przesuwany jak [shiftLayer]; skala 0, gdy panel liczy własną. */
    private var frostShift: GraphicsLayer? = null
    private var frostScale = 0f
    private var frostFor: Any? = null

    override fun onAttach() {
        val graphics = currentValueOf(LocalGraphicsContext)
        blurLayer = graphics.createGraphicsLayer()
        shiftLayer = graphics.createGraphicsLayer()
    }

    override fun onDetach() {
        track(null)
        val graphics = currentValueOf(LocalGraphicsContext)
        opticsLayer?.let(graphics::releaseGraphicsLayer)
        frostShift?.let(graphics::releaseGraphicsLayer)
        frostShift = null
        frostScale = 0f
        frostFor = null
        blurLayer?.let(graphics::releaseGraphicsLayer)
        shiftLayer?.let(graphics::releaseGraphicsLayer)
        opticsLayer = null
        blurLayer = null
        shiftLayer = null
        effectFor = null
        recordedFor = null
        opticsRecordedFor = null
        opticsEffectFor = null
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
        val frost = frostShift
        if (frostScale > 0f && frost != null) {
            frost.translationX = (margin - offset.x) * frostScale
            frost.translationY = (margin - offset.y) * frostScale
        }
        return true
    }

    override fun ContentDrawScope.draw() {
        track(if (matte) null else backdrop)
        val surface = liquid
        if (surface != null && !matte && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            drawLiquid(surface)
            drawContent()
            return
        }
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = outline.toPath()
        val source = backdrop
        val layer = blurLayer
        val shift = shiftLayer
        if (!matte && source != null && layer != null && shift != null && source.recorded &&
            source.placed && position.isSpecified
        ) {
            drawBackdrop(source, layer, shift, path)
        }
        val surfaceStyle = if (matte) style.copy(from = style.from.copy(alpha = 1f), to = style.to.copy(alpha = 1f)) else style
        drawOutline(outline, cssLinearGradient(surfaceStyle.angleDegrees, size, surfaceStyle.from, surfaceStyle.to))
        drawTopHighlight(path)
        val stroke = style.borderWidth.toPx()
        clipPath(path) { drawOutline(outline, style.border, style = Stroke(width = stroke * 2)) }
        drawContent()
    }

    private fun DrawScope.drawBackdrop(source: Backdrop, layer: GraphicsLayer, shift: GraphicsLayer, clip: Path) {
        val sigma = style.blur.toPx()
        val (margin, k) = prepareBlur(source, layer, shift, sigma, style.saturation, 0f)
        clipPath(clip) {
            translate(-margin, -margin) { scale(1f / k, 1f / k, pivot = Offset.Zero) { drawLayer(layer) } }
        }
    }

    /**
     * Nagrywa warstwę rozmycia sceny pod panelem (σ [sigma] px, saturacja [saturation], zapas co najmniej
     * [minMargin]) i zwraca jej zapas oraz skalę. Saturacja 1 i σ ≤ 0,5 px pomijają odpowiednie filtry.
     */
    private fun DrawScope.prepareBlur(
        source: Backdrop,
        layer: GraphicsLayer,
        shift: GraphicsLayer,
        sigma: Float,
        saturation: Float,
        minMargin: Float,
    ): Pair<Float, Float> {
        val margin = max(ceil(sigma * 3f), minMargin)
        // Scena próbkowana w obniżonej rozdzielczości: przy σ 28–40 dp (≈ 100–140 px) rozmycie i tak usuwa
        // szczegóły, a warstwa zajmuje 1/16 pamięci i pracy GPU (CH003). Po rozmyciu skalowana z powrotem.
        val k = downsample(sigma)
        val key = Triple(sigma, saturation, k)
        if (effectFor != key) {
            val r = sigmaToRadius(sigma * k)
            val blur = if (r > 0f) RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) else null
            layer.renderEffect = when {
                saturation == 1f -> blur
                blur == null -> RenderEffect.createColorFilterEffect(saturationFilter(saturation))
                else -> RenderEffect.createColorFilterEffect(saturationFilter(saturation), blur)
            }?.asComposeRenderEffect()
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
        frostScale = 0f
        shiftScene()
        return margin to k
    }

    /**
     * Nieruchoma scena: ostra kopia jak w [prepareBlur], a zamiast własnego rozmycia wycinek wspólnej zmrożonej
     * sceny. Przy przewijaniu zmienia się tylko przesunięcie obu warstw, więc HWUI nie liczy rozmycia od nowa.
     * Zwraca skalę zmrożonej kopii; zapas jest równy [margin].
     */
    private fun DrawScope.prepareShared(source: Backdrop, shift: GraphicsLayer, sigma: Float, margin: Float): Float {
        val k = downsample(sigma)
        val graphics = currentValueOf(LocalGraphicsContext)
        val frost = source.frosts.getOrPut(sigma) {
            Frost(graphics.createGraphicsLayer(), k).also { f ->
                val r = sigmaToRadius(sigma * k)
                if (r > 0f) f.layer.renderEffect = RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP).asComposeRenderEffect()
            }
        }
        val frostSize = IntSize(ceil(source.layer.size.width * k).toInt().coerceAtLeast(1), ceil(source.layer.size.height * k).toInt().coerceAtLeast(1))
        if (frost.size != frostSize) {
            frost.layer.record(frostSize) { scale(k, k, pivot = Offset.Zero) { drawLayer(source.layer) } }
            frost.size = frostSize
        }
        val cut = frostShift ?: graphics.createGraphicsLayer().also { frostShift = it }
        val cutKey = Triple(frost, frostSize, k)
        if (frostFor != cutKey) {
            cut.record(frostSize) { drawLayer(frost.layer) }
            frostFor = cutKey
        }
        val recordKey = SharpRecord(source, source.layer.size)
        if (recordedFor != recordKey) {
            shift.record(source.layer.size) { drawLayer(source.layer) }
            recordedFor = recordKey
        }
        this@GlassNode.margin = margin
        frostScale = k
        shiftScene()
        return k
    }

    /**
     * Szkło launchera Luma. Pełne: warstwa optyki ma po lewej ostrą kopię sceny pod panelem (z zapasem
     * [OpticsMargin]), a obok zmrożoną (σ jak w launcherze, w skali warstwy rozmycia); shader OPTICS liczy
     * z nich szkło i zwraca przezroczystość poza konturem. Proste (lub zanim scena jest gotowa): zmrożona
     * scena, pigment i krawędź 1,35 dp, jak `simpleGlass` launchera.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun ContentDrawScope.drawLiquid(surface: LiquidSurface) {
        val glass = surface.glass
        val coverage = glass.coverage(surface.strength, surface.dark) * (surface.tint?.alpha ?: 1f)
        val part = surface.region?.invoke(size)
        val frame = part?.bounds ?: Rect(Offset.Zero, size)
        if (frame.isEmpty) return
        val outline = if (part == null) shape.createOutline(size, layoutDirection, this) else null
        val cap = frame.minDimension / 2f
        val radii = if (part != null) CornerRadii.all(cap) else cornerRadii(shape, size, layoutDirection, this)
            ?: CornerRadii.all(
                when (outline) {
                    is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                    is Outline.Generic -> size.minDimension * .268f
                    else -> 0f
                }.coerceIn(0f, cap),
            )
        val source = backdrop
        val layer = blurLayer
        val shift = shiftLayer
        val ready = source != null && layer != null && shift != null && source.recorded &&
            source.placed && position.isSpecified
        val card = surface.card
        if (card != null && !glass.simple && part == null && ready) {
            drawCard(card, source, layer, shift)
            return
        }
        val sigma = if (ready) frostSigma(source.layer.size.width, source.layer.size.height) else 0f
        val path = outline?.toPath() ?: Path().apply {
            addRoundRect(
                RoundRect(
                    frame,
                    CornerRadius(radii.topLeft), CornerRadius(radii.topRight),
                    CornerRadius(radii.bottomRight), CornerRadius(radii.bottomLeft),
                ),
            )
        }
        if (glass.simple || !ready) {
            if (ready && part == null) {
                val (margin, k) = prepareBlur(source, layer, shift, sigma, 1f, 0f)
                clipPath(path) {
                    translate(-margin, -margin) { scale(1f / k, 1f / k, pivot = Offset.Zero) { drawLayer(layer) } }
                }
            }
            drawPath(path, (surface.tint ?: if (surface.dark) Color(0xFF171825) else Color(0xFFFAFBFF)).copy(alpha = coverage))
            clipPath(path) { drawPath(path, SimpleRim, style = Stroke(1.35.dp.toPx())) }
            return
        }
        val m = ceil(OpticsMargin.toPx())
        val shared = source.still
        val (mb, k) = if (shared) m to prepareShared(source, shift, sigma, m) else prepareBlur(source, layer, shift, sigma, 1f, m)
        val optics = opticsLayer ?: currentValueOf(LocalGraphicsContext).createGraphicsLayer().also { opticsLayer = it }
        val wc = size.width + 2 * m
        val hc = size.height + 2 * m
        val fw = wc * k
        val fh = hc * k
        val ox = ceil(wc) + 2f
        val record = OpticsRecord(IntSize(ceil(ox + fw).toInt(), ceil(max(hc, fh)).toInt()), m, mb, k, shared)
        if (opticsRecordedFor != record) {
            val cut = frostShift
            optics.record(record.size) {
                clipRect(0f, 0f, wc, hc) { translate(m - mb, m - mb) { drawLayer(shift) } }
                clipRect(ox, 0f, ox + fw, fh) {
                    if (shared && cut != null) translate(ox, 0f) { drawLayer(cut) }
                    else translate(ox + (m - mb) * k, (m - mb) * k) { drawLayer(layer) }
                }
            }
            opticsRecordedFor = record
        }
        val lift = surface.motion?.lift?.coerceIn(0f, 1f) ?: 0f
        val touch = surface.motion?.focus
        val focus = if (lift > 0f && touch != null && touch.isSpecified) touch else frame.center
        val shoulder = min(frame.minDimension * .34f, density * 17f)
        val o = Optics(
            box = frame.translate(m, m),
            radii = radii,
            shoulder = shoulder,
            depth = glass.refraction * shoulder * (.89f + .38f * lift),
            density = density,
            opacity = coverage,
            dark = surface.dark,
            haze = glass.blur * (1f - .46f * lift),
            prism = glass.dispersion,
            focus = focus + Offset(m, m),
            lift = lift,
            trail = part?.trail ?: 0f,
            sharp = Rect(.5f, .5f, wc - .5f, hc - .5f),
            frostOrigin = Offset(ox, 0f),
            frostScale = k,
            frostEnd = Offset(ox + fw - .5f, fh - .5f),
            tint = surface.tint,
        )
        if (opticsEffectFor != o) {
            optics.renderEffect = LiquidShaders.optics(o).asComposeRenderEffect()
            opticsEffectFor = o
        }
        translate(-m, -m) { drawLayer(optics) }
    }

    /**
     * Karta liquid-glass-react: cień `.glass` (tylko poza ramką, jak `box-shadow`) → `backdrop-filter` z warstwami
     * „Over Light” w obrębie ramki (krawędzie lustrzane, jak w Chromium) → filtr SVG przesunięcia mapą polar
     * (shader CARD) → przycięcie do kształtu → dwa obramowania (screen 20 % i overlay) → ostra treść.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun ContentDrawScope.drawCard(card: LiquidCard, source: Backdrop, layer: GraphicsLayer, shift: GraphicsLayer) {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = outline.toPath()
        drawCardShadow(outline, path, card.overLight)
        val sigma = card.blurDp * density
        val k = downsample(sigma)
        val blurKey = CardBlur(sigma, card.saturation, k)
        if (effectFor != blurKey) {
            val r = sigmaToRadius(sigma * k)
            val saturate = saturationFilter(card.saturation / 100f)
            layer.renderEffect = (
                if (r > 0f) RenderEffect.createColorFilterEffect(saturate, RenderEffect.createBlurEffect(r, r, Shader.TileMode.MIRROR))
                else RenderEffect.createColorFilterEffect(saturate)
            ).asComposeRenderEffect()
            effectFor = blurKey
        }
        val layerSize = IntSize(ceil(size.width * k).toInt().coerceAtLeast(1), ceil(size.height * k).toInt().coerceAtLeast(1))
        val recordKey = CardRecord(source, source.layer.size, layerSize, k, size, shape, card.overLight)
        if (recordedFor != recordKey) {
            shift.record(source.layer.size) { drawLayer(source.layer) }
            layer.record(layerSize) {
                scale(k, k, pivot = Offset.Zero) {
                    drawLayer(shift)
                    // Over Light: czarna warstwa 20 % i czarna w trybie overlay pod szkłem, więc w jego tle.
                    if (card.overLight) {
                        drawPath(path, Color.Black.copy(alpha = .2f))
                        drawPath(path, Color.Black, blendMode = BlendMode.Overlay)
                    }
                }
            }
            recordedFor = recordKey
        }
        this@GlassNode.margin = 0f
        frostScale = 0f
        shiftScene()
        val optics = opticsLayer ?: currentValueOf(LocalGraphicsContext).createGraphicsLayer().also { opticsLayer = it }
        val opticsSize = IntSize(ceil(size.width).toInt().coerceAtLeast(1), ceil(size.height).toInt().coerceAtLeast(1))
        val opticsKey = CardOpticsRecord(opticsSize, k)
        if (opticsRecordedFor != opticsKey) {
            optics.record(opticsSize) { scale(1f / k, 1f / k, pivot = Offset.Zero) { drawLayer(layer) } }
            opticsRecordedFor = opticsKey
        }
        val context = currentValueOf(LocalContext)
        val map = CardShaders.polarMap(context)
        val (origin, texel) = sliceMapping(size, map.width, map.height)
        val (red, green, blue) = card.channelScales()
        val o = CardOptics(size, origin, texel, red * density, green * density, blue * density)
        if (opticsEffectFor != o) {
            optics.renderEffect = CardShaders.effect(context, o).asComposeRenderEffect()
            opticsEffectFor = o
        }
        clipPath(path) { drawLayer(optics) }
        if (card.shade > 0f) drawPath(path, Color.Black.copy(alpha = card.shade))
        drawCardRims(outline, path, cardRim(card.pointer?.offset ?: Offset.Zero))
    }

    /** `box-shadow` `.glass`: 0 12px 40px czerń .25, a przy Over Light 0 16px 70px czerń .75; pod ramką go nie ma. */
    private fun DrawScope.drawCardShadow(outline: Outline, path: Path, overLight: Boolean) {
        val y = (if (overLight) 16 else 12).dp.toPx()
        val sigma = (if (overLight) 70 else 40).dp.toPx() / 2f
        val color = Color.Black.copy(alpha = if (overLight) .75f else .25f)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.BLACK
            setShadowLayer(sigmaToRadius(sigma), 0f, y, color.toArgb())
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.clipOutPath(path.asAndroidPath())
            if (outline is Outline.Rounded && outline.roundRect.isSimple) {
                val r = outline.roundRect
                native.drawRoundRect(r.left, r.top, r.right, r.bottom, r.topLeftCornerRadius.x, r.topLeftCornerRadius.y, paint)
            } else native.drawPath(path.asAndroidPath(), paint)
            native.restore()
        }
    }

    /**
     * Dwie obwódki biblioteki (1,5 px CSS): gradient pod kątem 135° + 1,2·x, cienka biała linia i miękki refleks
     * u góry (wewnętrzne cienie); pierwsza w trybie screen z kryciem 20 %, druga w trybie overlay. Każdy element
     * miesza się z tłem osobno, bez warstwy pośredniej wielkości karty (w CSS cała obwódka jest jedną grupą;
     * różnica dotyczy tylko półpikselowej linii na brzegu).
     */
    private fun DrawScope.drawCardRims(outline: Outline, path: Path, rim: CardRim) {
        val a = rim.angle * PI.toFloat() / 180f
        val dx = sin(a)
        val dy = -cos(a)
        val half = (abs(size.width * dx) + abs(size.height * dy)) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val width = 1.5.dp.toPx()
        val line = .5.dp.toPx()
        val glow = (4.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(1f)
        val top = Brush.verticalGradient(0f to Color.White.copy(alpha = .25f), glow to Color.White.copy(alpha = 0f))
        fun ring(blend: BlendMode, opacity: Float, first: Float, second: Float) {
            val gradient = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0f),
                rim.first to Color.White.copy(alpha = (first + rim.x * .008f).coerceIn(0f, 1f)),
                rim.second to Color.White.copy(alpha = (second + rim.x * .012f).coerceIn(0f, 1f)),
                1f to Color.White.copy(alpha = 0f),
                start = center - Offset(dx * half, dy * half),
                end = center + Offset(dx * half, dy * half),
            )
            drawOutline(outline, gradient, alpha = opacity, style = Stroke(width * 2f), blendMode = blend)
            // inset 0 0 0 .5px biel .5 oraz inset 0 1px 3px biel .25, widoczne tylko w obwódce.
            drawOutline(outline, Color.White.copy(alpha = .5f), alpha = opacity, style = Stroke(line * 2f), blendMode = blend)
            drawOutline(outline, top, alpha = opacity, style = Stroke(width * 2f), blendMode = blend)
        }
        clipPath(path) {
            ring(BlendMode.Screen, .2f, .12f, .4f)
            ring(BlendMode.Overlay, 1f, .32f, .6f)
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

private data class RecordKey(val source: Backdrop, val sourceSize: IntSize, val size: IntSize, val scale: Float, val margin: Float)

private data class OpticsRecord(val size: IntSize, val margin: Float, val blurMargin: Float, val scale: Float, val shared: Boolean)

private data class SharpRecord(val source: Backdrop, val sourceSize: IntSize)

private data class CardBlur(val sigma: Float, val saturation: Float, val scale: Float)

private data class CardRecord(
    val source: Backdrop, val sourceSize: IntSize, val size: IntSize, val scale: Float,
    val box: Size, val shape: Shape, val overLight: Boolean,
)

private data class CardOpticsRecord(val size: IntSize, val scale: Float)

/** Zapas ostrej kopii wokół panelu: próbki przy krawędzi i rozszczepienie sięgają kilka dp na zewnątrz. */
private val OpticsMargin = 8.dp

/** Krawędź prostego szkła launchera: biel .54 → .06 → .31 po przekątnej. */
private val SimpleRim = Brush.linearGradient(listOf(Color.White.copy(alpha = .54f), Color.White.copy(alpha = .06f), Color.White.copy(alpha = .31f)))

private fun saturationFilter(saturation: Float) = ColorMatrixColorFilter(ColorMatrix().apply { setToSaturation(saturation) }.values)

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

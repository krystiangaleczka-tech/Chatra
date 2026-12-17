package app.chatra.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.chatra.core.designsystem.glass.Backdrop
import app.chatra.core.designsystem.glass.GlassMotion
import app.chatra.core.designsystem.glass.LensRegion
import app.chatra.core.designsystem.glass.LiquidGlass
import app.chatra.core.designsystem.glass.LiquidSurface
import app.chatra.core.designsystem.glass.glass
import app.chatra.core.designsystem.glass.rememberBackdrop
import app.chatra.core.designsystem.theme.ChatraColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Soczewka wybranej zakładki docka (Liquid Glass), zachowaniem jak soczewka paska kart iOS 26 opisana przy
 * LiquidLensView w LiquidGlassKit (bez kodu tej biblioteki): w spoczynku półprzezroczysta pigułka pod wybraną
 * zakładką; po dotknięciu unosi się w szkło, które powiększa to, co pod nim, idzie za palcem na sprężynie
 * i w ruchu rozciąga się (wlokąca się druga kropla shadera OPTICS); po puszczeniu przejeżdża na zakładkę
 * pod palcem i dopiero tam opada z powrotem w pigułkę.
 *
 * Położenie jest w jednostkach zakładek (0 = pierwsza). Stan żyje nad ekranami ([LocalDockLens]), bo każda
 * karta ma własny dock: przy przenikaniu ekranów oba docki rysują tę samą, jadącą soczewkę.
 */
@Stable
class DockLens internal constructor(selected: Int) {
    private var selected by mutableIntStateOf(selected)
    private var target by mutableFloatStateOf(selected.toFloat())
    private var pressed by mutableStateOf(false)
    private var carrying by mutableStateOf(false)
    internal val position = Animatable(selected.toFloat())
    private val following = Animatable(selected.toFloat())
    internal val lift = Animatable(0f)

    /** Opóźnienie śladu za soczewką, w zakładkach (do rozciągnięcia w ruchu). */
    internal val trail: Float get() = following.value - position.value

    internal fun select(index: Int) {
        selected = index
        if (!pressed) target = index.toFloat()
    }

    internal fun press(slot: Float) {
        pressed = true
        target = slot
    }

    /** Puszczenie nad zakładką [index]: soczewka jedzie tam uniesiona i opada na miejscu. */
    internal fun release(index: Int) {
        target = index.toFloat()
        carrying = true
        pressed = false
    }

    /** Gest przerwany: powrót na wybraną zakładkę. */
    internal fun abort() {
        if (pressed) release(selected)
    }

    internal suspend fun run() = coroutineScope {
        launch { snapshotFlow { target to pressed }.collectLatest { (t, p) -> position.animateTo(t, if (p) Follow else Settle) } }
        launch { snapshotFlow { target }.collectLatest { following.animateTo(it, Trail) } }
        launch {
            snapshotFlow { pressed || (carrying && abs(position.value - target) > .06f) }
                .distinctUntilChanged()
                .collectLatest { up ->
                    if (!up) carrying = false
                    lift.animateTo(if (up) 1f else 0f, if (up) Rise else Fall)
                }
        }
    }

    private companion object {
        val Follow = spring<Float>(dampingRatio = .82f, stiffness = 700f)
        val Settle = spring<Float>(dampingRatio = .67f, stiffness = 295f)
        val Trail = spring<Float>(dampingRatio = .84f, stiffness = 135f)
        val Rise = spring<Float>(dampingRatio = .62f, stiffness = 520f)
        val Fall = spring<Float>(dampingRatio = .8f, stiffness = 380f)
    }
}

/** Soczewka docka wspólna dla ekranów (zapewnia ją aplikacja nad przejściami ekranów). */
val LocalDockLens = staticCompositionLocalOf<DockLens?> { null }

@Composable
fun rememberDockLens(selected: Int): DockLens {
    val lens = remember { DockLens(selected) }
    LaunchedEffect(lens) { lens.run() }
    LaunchedEffect(lens, selected) { lens.select(selected) }
    return lens
}

/** Zapas wokół docka na uniesioną soczewkę i próbki jej krawędzi. */
private val LensBleed = 12.dp

/** Siła pigmentu soczewki: prawie przezroczysta kropla, jak próbka w ustawieniach Liquid Glass. */
private const val LensStrength = .015f

/** Powiększenie obrazu pod w pełni uniesioną soczewką (oprócz załamania shadera). */
private const val LensZoom = .2f

/**
 * Układ zakładek docka (S02: pigułka z paddingiem 4 i odstępem 2) w polu [width] × [height] px z zapasem
 * [bleed] z każdej strony; położenia w jednostkach zakładek.
 */
internal class DockGeometry(val width: Float, val height: Float, val bleed: Float, val count: Int, density: Float) {
    private val pad = 4f * density
    private val gap = 2f * density
    private val grow = 18f * density
    private val rise = 14f * density
    val slotWidth = (width - 2f * bleed - 2f * pad - (count - 1) * gap) / count
    val slotHeight = height - 2f * bleed - 2f * pad
    val step = slotWidth + gap

    fun centerX(slot: Float) = bleed + pad + slotWidth / 2f + slot * step
    val centerY get() = height / 2f

    /** Zakładka (ułamkowa) pod punktem [x]. */
    fun slotAt(x: Float) = ((x - centerX(0f)) / step).coerceIn(0f, count - 1f)

    /** Pigułka spoczynkowa w położeniu [slot]. */
    fun pill(slot: Float): Rect {
        val left = centerX(slot) - slotWidth / 2f
        val top = centerY - slotHeight / 2f
        return Rect(left, top, left + slotWidth, top + slotHeight)
    }

    /**
     * Soczewka uniesiona o [lift]: szersza o 18 dp i wyższa o 14 dp (wystaje poza dock), w ruchu spłaszczona do
     * 10 % i rozciągnięta wlokącą się kroplą o [trail] zakładek (najwyżej 0,6 szerokości). Bez uniesienia pusta.
     */
    fun lens(slot: Float, trail: Float, lift: Float): LensRegion {
        if (lift <= .001f) return LensRegion(Rect.Zero)
        val l = lift.coerceIn(0f, 1.25f)
        val w = slotWidth + grow * l
        val stretch = (trail * step).coerceIn(-w * .6f, w * .6f)
        val h = (slotHeight + rise * l) * (1f - .1f * min(1f, abs(stretch) / w))
        val cx = centerX(slot)
        return LensRegion(Rect(cx - w / 2f, centerY - h / 2f, cx + w / 2f, centerY + h / 2f), stretch)
    }
}

/**
 * Zakładki docka z soczewką. [page]: scena pod dockiem (tło z treścią); soczewka widzi ją razem z ikonami,
 * powiększone wokół swojego środka. Zakładki nie mają własnego kliknięcia: dotyk, przeciągnięcie i puszczenie
 * obsługuje pasek, a czytnik ekranu dostaje akcję kliknięcia każdej zakładki.
 */
@Composable
internal fun LensTabs(
    count: Int,
    onSelect: (Int) -> Unit,
    lens: DockLens,
    glass: LiquidGlass,
    page: Backdrop,
    dark: Boolean,
    items: @Composable RowScope.(index: Int, select: () -> Unit) -> Unit,
) {
    val density = LocalDensity.current.density
    val scene = rememberBackdrop()
    val select by rememberUpdatedState(onSelect)
    val pill = if (dark) Color.White.copy(alpha = .14f) else ChatraColors.white(0.85f)
    val surface = remember(glass, dark, lens, count, density) {
        val motion = object : GlassMotion {
            override val lift: Float get() = lens.lift.value.coerceIn(0f, 1f)
            override val focus: Offset get() = Offset.Unspecified
        }
        LiquidSurface(glass, LensStrength, dark, motion) { size ->
            DockGeometry(size.width, size.height, LensBleed.value * density, count, density)
                .lens(lens.position.value, lens.trail, lens.lift.value)
        }
    }
    Box(
        Modifier.fillMaxSize().pointerInput(lens, count) {
            val geometry = { DockGeometry(size.width.toFloat(), size.height.toFloat(), 0f, count, density) }
            try {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    lens.press(geometry().slotAt(down.position.x))
                    var x = down.position.x
                    var released = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        x = change.position.x
                        if (!change.pressed) {
                            released = true
                            break
                        }
                        lens.press(geometry().slotAt(x))
                        change.consume()
                    }
                    if (released) {
                        val index = geometry().slotAt(x).roundToInt()
                        lens.release(index)
                        select(index)
                    } else lens.abort()
                }
            } finally {
                lens.abort()
            }
        },
    ) {
        Box(Modifier.matchParentSize().bleed(LensBleed).lensSource(scene, page, lens, count, LensBleed)) {
            Row(
                Modifier.fillMaxSize()
                    .drawBehind {
                        val alpha = 1f - (lens.lift.value * 3f).coerceIn(0f, 1f)
                        if (alpha > 0f) {
                            val rect = DockGeometry(size.width, size.height, LensBleed.toPx(), count, density).pill(lens.position.value)
                            drawRoundRect(pill, rect.topLeft, rect.size, CornerRadius(27.dp.toPx()), alpha = alpha)
                        }
                    }
                    .padding(LensBleed + 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) { repeat(count) { i -> items(i) { lens.release(i); select(i) } } }
        }
        Box(
            Modifier.matchParentSize().bleed(LensBleed)
                .graphicsLayer { alpha = (lens.lift.value * 3f).coerceIn(0f, 1f) }
                .glass(scene, RectangleShape, GlassStyles.Dock, liquid = surface),
        )
    }
}

/** Węzeł rozszerzony o [amount] z każdej strony bez zmiany miejsca, które zajmuje w układzie. */
private fun Modifier.bleed(amount: Dp) = layout { measurable, constraints ->
    val px = amount.roundToPx()
    val placeable = measurable.measure(constraints.offset(2 * px, 2 * px))
    layout(placeable.width - 2 * px, placeable.height - 2 * px) { placeable.place(-px, -px) }
}

/**
 * Scena soczewki: na ekran idzie tylko treść (ikony i pigułka), a do [scene] — dopóki soczewka jest uniesiona —
 * scena [under] pod tym miejscem z treścią na wierzchu, powiększone wokół środka soczewki.
 */
private fun Modifier.lensSource(scene: Backdrop, under: Backdrop, lens: DockLens, count: Int, bleed: Dp): Modifier =
    this then LensSourceElement(scene, under, lens, count, bleed)

private data class LensSourceElement(
    val scene: Backdrop,
    val under: Backdrop,
    val lens: DockLens,
    val count: Int,
    val bleed: Dp,
) : ModifierNodeElement<LensSourceNode>() {
    override fun create() = LensSourceNode(scene, under, lens, count, bleed)
    override fun update(node: LensSourceNode) {
        node.scene = scene
        node.under = under
        node.lens = lens
        node.count = count
        node.bleed = bleed
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "lensSource"
    }
}

private class LensSourceNode(
    var scene: Backdrop,
    var under: Backdrop,
    var lens: DockLens,
    var count: Int,
    var bleed: Dp,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    private var content: GraphicsLayer? = null

    override fun onAttach() {
        content = currentValueOf(LocalGraphicsContext).createGraphicsLayer()
    }

    override fun onDetach() {
        content?.let(currentValueOf(LocalGraphicsContext)::releaseGraphicsLayer)
        content = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val position = coordinates.positionInRoot()
        if (scene.positionInRoot != position) scene.positionInRoot = position
    }

    override fun ContentDrawScope.draw() {
        val layer = content
        if (layer == null) {
            drawContent()
            return
        }
        layer.record { this@draw.drawContent() }
        drawLayer(layer)
        val lift = lens.lift.value
        if (lift <= 0f) return
        val source = under
        val origin = scene.positionInRoot
        val center = Offset(DockGeometry(size.width, size.height, bleed.toPx(), count, density).centerX(lens.position.value), size.height / 2f)
        val zoom = 1f + LensZoom * lift.coerceIn(0f, 1.2f)
        scene.layer.record {
            clipRect {
                scale(zoom, zoom, pivot = center) {
                    if (source.recorded && source.positionInRoot.isSpecified && origin.isSpecified) {
                        val shift = source.positionInRoot - origin
                        translate(shift.x, shift.y) { drawLayer(source.layer) }
                    }
                    drawLayer(layer)
                }
            }
        }
        if (!scene.recorded) scene.recorded = true
    }
}

package app.chatra.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.glass.Backdrop
import app.chatra.core.designsystem.glass.GlassMotion
import app.chatra.core.designsystem.glass.GlassStyle
import app.chatra.core.designsystem.glass.LiquidGlass
import app.chatra.core.designsystem.glass.LiquidSurface
import app.chatra.core.designsystem.glass.TintedGlassStrength
import app.chatra.core.designsystem.glass.LocalLiquidGlass
import app.chatra.core.designsystem.glass.glass
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.designsystem.icon.ChatraIcon
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.LocalAppearanceTokens
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Scena tła ekranu, którą próbkują panele (ustawiana przez [app.chatra.core.designsystem.component.ChatraScreen]). */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Ograniczenie przezroczystości (S09): panele matowe zamiast szkła. */
val LocalReduceTransparency = staticCompositionLocalOf { false }

@Composable
fun ProvideBackdrop(backdrop: Backdrop?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalBackdrop provides backdrop, content = content)

private fun white(a: Float) = Color.White.copy(alpha = a)

/** Parametry `backdrop-filter` i tła powierzchni z plansz (specyfikacja 4, szkło i geometria). */
object GlassStyles {
    val Control = GlassStyle(28.dp, 1.7f, 160f, white(0.74f), white(0.44f), white(0.85f), topHighlight = white(0.95f))
    val Card = GlassStyle(28.dp, 1.7f, 160f, white(0.78f), white(0.52f), white(0.85f), topHighlight = white(0.95f))
    val Sheet = GlassStyle(40.dp, 1.8f, 170f, white(0.86f), white(0.70f), white(0.95f), topHighlight = Color.White)
    val Dock = GlassStyle(30.dp, 1.8f, 160f, white(0.72f), white(0.42f), white(0.85f), topHighlight = white(0.95f))
    val Segment = GlassStyle(28.dp, 1.7f, 160f, white(0.38f), white(0.38f), white(0.75f))

    // S03 rozmowa
    val Bubble = GlassStyle(24.dp, 1.7f, 160f, white(0.88f), white(0.66f), white(0.9f))
    /** S06 „Wymaga decyzji”: ciepły gradient rgba(255,244,236,.92) → biel .62. */
    val Decision = GlassStyle(28.dp, 1.7f, 160f, Color(255, 244, 236).copy(alpha = 0.92f), white(0.62f), white(0.9f), topHighlight = white(0.95f))
    val HdCard = GlassStyle(24.dp, 1.7f, 160f, white(0.86f), white(0.60f), white(0.9f))
    val DayChip = GlassStyle(20.dp, 1f, 180f, white(0.55f), white(0.55f), white(0.8f))
    val SimChip = GlassStyle(24.dp, 1f, 160f, white(0.80f), white(0.50f), white(0.9f))
    val Input = GlassStyle(28.dp, 1.7f, 160f, white(0.86f), white(0.60f), white(0.9f), topHighlight = white(0.95f))
}

/** Jeden cień CSS `box-shadow: x y blur spread color` (bez `inset`). */
@Immutable
data class CssShadow(val y: Dp, val blur: Dp, val color: Color, val x: Dp = 0.dp, val spread: Dp = 0.dp)

object Shadows {
    val Control = CssShadow(6.dp, 18.dp, Color(27, 35, 74).copy(alpha = 0.12f))
    val Search = CssShadow(6.dp, 18.dp, Color(27, 35, 74).copy(alpha = 0.10f))
    val Card = CssShadow(10.dp, 30.dp, Color(27, 35, 74).copy(alpha = 0.10f))
    val Dock = CssShadow(12.dp, 32.dp, Color(27, 35, 74).copy(alpha = 0.18f))
    val Fab = CssShadow(12.dp, 28.dp, Color(10, 60, 160).copy(alpha = 0.32f))
    val Sheet = CssShadow((-10).dp, 40.dp, Color(14, 18, 32).copy(alpha = 0.18f))
    val SegmentThumb = CssShadow(2.dp, 8.dp, Color(27, 35, 74).copy(alpha = 0.12f))
    val Bubble = CssShadow(4.dp, 14.dp, Color(27, 35, 74).copy(alpha = 0.08f))
    val BubbleOut = CssShadow(4.dp, 14.dp, Color(10, 60, 160).copy(alpha = 0.2f))
    val Decision = CssShadow(10.dp, 30.dp, Color(27, 35, 74).copy(alpha = 0.12f))
    val HdCard = CssShadow(6.dp, 18.dp, Color(27, 35, 74).copy(alpha = 0.10f))
}

fun Modifier.cssShadow(shape: Shape, vararg shadows: CssShadow): Modifier =
    shadows.fold(this) { m, s ->
        m.dropShadow(shape, Shadow(radius = s.blur, color = s.color, spread = s.spread, offset = DpOffset(s.x, s.y)))
    }

/** Panel szklany: cień → szkło nad [LocalBackdrop] → ostra treść. */
@Composable
fun GlassSurface(
    style: GlassStyle,
    shape: Shape,
    modifier: Modifier = Modifier,
    shadows: List<CssShadow> = emptyList(),
    backdrop: Backdrop? = LocalBackdrop.current,
    contentAlignment: Alignment = Alignment.TopStart,
    /** Liquid Glass barwione tym kolorem (bez Liquid Glass nie ma wpływu). */
    tint: Color? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val tokens = LocalAppearanceTokens.current
    val resolved = if (tokens.dark || tokens.contrast || tokens.composition != "Glass") style.copy(
        from = tokens.surface.copy(alpha = if (tokens.matte) 1f else .94f),
        to = tokens.surface.copy(alpha = if (tokens.matte) 1f else .84f),
        border = tokens.primary.copy(alpha = if (tokens.contrast) .65f else .18f),
        topHighlight = tokens.primary.copy(alpha = .08f),
    ) else style
    val matte = LocalReduceTransparency.current || tokens.matte
    val glass = LocalLiquidGlass.current?.takeIf { !matte && liquidGlassSupported() }
    // Szkło launchera reaguje na dotyk poza arkuszami (tam `interactive = depth < 10.dp`); proste szkło nie.
    val moving = glass != null && !glass.simple && style != GlassStyles.Sheet
    val glint = remember { Glint() }
    val liquid = glass?.let { LiquidSurface(it, style.liquidStrength(tint), tokens.dark, glint.takeIf { moving }, tint = tint) }
    Box(
        modifier
            .then(if (moving) Modifier.glint(glint) else Modifier)
            .cssShadow(shape, *shadows.toTypedArray())
            // Własna warstwa panelu: jego przerysowanie (nacisk, kropla) nie nagrywa od nowa ekranu pod nim,
            // a z nim sceny, którą próbkują inne panele (każdy liczyłby wtedy rozmycie od nowa).
            .graphicsLayer()
            .glass(backdrop, shape, resolved, matte = matte, liquid = liquid),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/** Liquid Glass panelu albo null (zwykłe szkło, mat, Android < 13), jak w [GlassSurface]. */
@Composable
fun activeLiquidGlass(): LiquidGlass? {
    val tokens = LocalAppearanceTokens.current
    val matte = LocalReduceTransparency.current || tokens.matte
    return LocalLiquidGlass.current?.takeIf { !matte && liquidGlassSupported() }
}

/**
 * Siła pigmentu Liquid Glass dla stylu, według odpowiedników w launcherze Luma: arkusz .84, karty .38,
 * kontrolki i pola .25, tor segmentów .2. Dymki i karta decyzji .45, bo niosą dłuższy tekst.
 * Szkło barwione ([tint]) ma [TintedGlassStrength].
 */
fun GlassStyle.liquidStrength(tint: Color? = null): Float = if (tint != null) TintedGlassStrength else when (this) {
    GlassStyles.Sheet -> .84f
    GlassStyles.Card, GlassStyles.HdCard, GlassStyles.SimChip -> .38f
    GlassStyles.Bubble, GlassStyles.Decision -> .45f
    GlassStyles.Segment -> .2f
    else -> .25f
}

private val PressSpring = spring<Float>(dampingRatio = .68f, stiffness = 520f)
private val ImpulseSpring = spring<Offset>(dampingRatio = .73f, stiffness = 360f)

/**
 * Bierny obserwator dotyku (także myszy i rysika) jak `Glint` w launcherze Luma: gesty należą do kontrolki.
 * Nacisk i bezwładność są sprężynami czytanymi przy rysowaniu, więc ruch nie przebudowuje kompozycji.
 */
@Stable
private class Glint : GlassMotion {
    private val pressure = Animatable(0f)
    private val impulse = Animatable(Offset.Zero, Offset.VectorConverter)
    private var target by mutableFloatStateOf(0f)
    private var inertia by mutableStateOf(Offset.Zero)
    private var point by mutableStateOf(Offset.Zero)

    override val lift: Float get() = pressure.value.coerceIn(0f, 1f)
    override val focus: Offset get() = point

    fun stretch(width: Float, height: Float, density: Float) = stretch(width, height, density, point, impulse.value, pressure.value)

    suspend fun animate() = coroutineScope {
        launch { snapshotFlow { target }.collectLatest { pressure.animateTo(it, PressSpring) } }
        launch { snapshotFlow { if (target > 0f) inertia else Offset.Zero }.collectLatest { impulse.animateTo(it, ImpulseSpring) } }
    }

    suspend fun reset() {
        target = 0f
        pressure.snapTo(0f)
        impulse.snapTo(Offset.Zero)
    }

    suspend fun observe(scope: PointerInputScope) {
        scope.awaitPointerEventScope {
            var last = 0L
            var previous = Offset.Zero
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.singleOrNull()
                if (
                    change == null ||
                    event.type == PointerEventType.Exit ||
                    event.type == PointerEventType.Release ||
                    (!change.pressed && change.type == PointerType.Touch)
                ) {
                    target = 0f
                    last = 0L
                    previous = Offset.Zero
                    continue
                }
                val next = Offset(change.position.x.coerceIn(0f, size.width.toFloat()), change.position.y.coerceIn(0f, size.height.toFloat()))
                val dt = change.uptimeMillis - last
                val speed = if (dt in 1..96) (next - point) * (16f / dt) else Offset.Zero
                val acceleration = speed - previous
                val push = (speed + acceleration * .38f) / (density * 23f)
                inertia = Offset(push.x.coerceIn(-1f, 1f), push.y.coerceIn(-1f, 1f))
                last = change.uptimeMillis
                previous = speed
                point = next
                target = if (change.pressed) 1f else .38f
            }
        }
    }
}

/** Nacisk i rozciągnięcie szkła pod palcem; układ i obszar dotyku zostają na miejscu. */
private fun Modifier.glint(glint: Glint): Modifier =
    pointerInput(glint) {
        try {
            coroutineScope {
                launch { glint.animate() }
                glint.observe(this@pointerInput)
            }
        } finally {
            withContext(NonCancellable) { glint.reset() }
        }
    }.graphicsLayer {
        val deformation = glint.stretch(size.width, size.height, density)
        scaleX = deformation.scaleX
        scaleY = deformation.scaleY
        translationX = deformation.x
        translationY = deformation.y
    }

private data class Stretch(val scaleX: Float, val scaleY: Float, val x: Float, val y: Float)

/** Deformacja launchera Luma: wzdłuż ruchu szkło się wydłuża, w poprzek zwęża, i przesuwa ku palcowi. */
private fun stretch(width: Float, height: Float, density: Float, point: Offset, impulse: Offset, pressure: Float): Stretch {
    val dx = (2f * point.x / max(width, 1f) - 1f).coerceIn(-1f, 1f)
    val dy = (2f * point.y / max(height, 1f) - 1f).coerceIn(-1f, 1f)
    val x = abs(dx) * .45f + abs(impulse.x) * .55f
    val y = abs(dy) * .45f + abs(impulse.y) * .55f
    val lift = pressure.coerceIn(-.12f, 1.14f)
    val base = min(1f, 112f * density / max(width, height).coerceAtLeast(1f)) * lift
    return Stretch(
        1f + base * (.045f + x * .077f - y * .052f),
        1f + base * (.045f + y * .077f - x * .052f),
        (dx * 2.7f + impulse.x * 1.65f) * density * lift,
        (dy * 2.7f + impulse.y * 1.65f) * density * lift,
    )
}

/** Okrągła akcja 44 × 44 (więcej, wróć, szczegóły) z ikoną 22. */
@Composable
fun GlassCircleButton(
    icon: ChatraIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    strokeWidth: Float = 2f,
    tint: Color = ChatraColors.TextPrimary,
    enabled: Boolean = true,
) {
    GlassSurface(
        GlassStyles.Control, CircleShape,
        modifier
            .size(size)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
                if (!enabled) disabled()
            }
            .pressable(onClick, enabled),
        shadows = listOf(Shadows.Control),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, iconSize, if (enabled) tint else tint.copy(alpha = tint.alpha * .4f), strokeWidth) }
}

val Radius28 = RoundedCornerShape(28.dp)
val Radius40Top = RoundedCornerShape(40.dp)

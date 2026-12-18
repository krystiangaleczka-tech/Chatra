package app.chatra.ui.conversation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.liquidStrength
import app.chatra.core.designsystem.glass.Backdrop
import app.chatra.core.designsystem.glass.LensRegion
import app.chatra.core.designsystem.glass.LiquidGlass
import app.chatra.core.designsystem.glass.LiquidSurface
import app.chatra.core.designsystem.glass.glass
import app.chatra.core.designsystem.icon.ChatraIcon
import app.chatra.core.designsystem.icon.Icon
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Przycisk paska wiadomości wykluwający się z pola: ikona, jej rozmiar, kolor i grubość, strona pola i barwa szkła. */
@Immutable
internal class HatchSpec(
    val icon: ChatraIcon,
    val iconSize: Dp,
    val color: Color,
    val stroke: Float,
    val left: Boolean,
    val tint: Color? = null,
)

/**
 * Wykluwanie przycisków paska z pola wiadomości po wejściu do rozmowy: każdy rodzi się jako mała kropla przy
 * krawędzi pola, rośnie i odjeżdża na swoje miejsce na sprężynie, a wlokąca się za nim druga kropla tego samego
 * szkła (shader OPTICS) robi przewężenie, które się zrywa. Położenia: [field] i [buttons] w układzie rzędu.
 */
@Stable
internal class Hatch(private val left: List<Boolean>, done: Boolean) {
    private val progress = left.map { Animatable(if (done) 1f else 0f) }
    private val trailing = left.map { Animatable(if (done) 1f else 0f) }
    val done = mutableStateListOf<Boolean>().apply { repeat(left.size) { add(done) } }
    var field by mutableStateOf(Rect.Zero)
    val buttons = mutableStateListOf<Rect>().apply { repeat(left.size) { add(Rect.Zero) } }

    suspend fun run(delays: List<Long>) = coroutineScope {
        val start = withFrameMillis { it }
        progress.indices.forEach { i ->
            launch {
                // Czekanie na zegarze klatek (nie `delay`): w testach idzie razem z zegarem Compose.
                while (withFrameMillis { it } - start < Start + delays[i]) Unit
                coroutineScope {
                    launch { progress[i].animateTo(1f, Pop) }
                    trailing[i].animateTo(1f, Follow)
                }
                done[i] = true
            }
        }
    }

    /** Ustawia stan przycisku [i] bez animacji (testy). */
    internal suspend fun snap(i: Int, progress: Float, trailing: Float) {
        this.progress[i].snapTo(progress)
        this.trailing[i].snapTo(trailing)
    }

    /** Kotwica przycisku [i]: środek przy krawędzi pola, po jego stronie. */
    private fun anchor(i: Int): Float {
        val r = buttons[i].width / 2f
        return if (left[i]) field.left + r * .6f else field.right - r * .6f
    }

    /** Kropla przycisku [i] w układzie rzędu (pusta przed startem i bez znanych położeń). */
    fun drop(i: Int): LensRegion {
        val button = buttons[i]
        val p = progress[i].value
        if (button.isEmpty || field.isEmpty || p <= .001f) return LensRegion(Rect.Zero)
        val ax = anchor(i)
        val dx = button.center.x - ax
        val radius = radius(i)
        val x = ax + dx * p
        val trail = ((trailing[i].value - p) * dx).coerceIn(-radius * 2.4f, radius * 2.4f)
        return LensRegion(Rect(x - radius, button.center.y - radius, x + radius, button.center.y + radius), trail)
    }

    private fun radius(i: Int) = buttons[i].width / 2f * (.3f + .7f * (progress[i].value * 1.3f).coerceIn(0f, 1f))

    /** Położenie przycisku [i] na swoim miejscu albo w drodze; przycisk bez Liquid Glass jedzie i rośnie sam. */
    fun Modifier.slot(i: Int, drops: Boolean): Modifier = onPlaced { buttons[i] = it.boundsInParent() }.graphicsLayer {
        if (drops) {
            alpha = if (done[i]) 1f else 0f
            return@graphicsLayer
        }
        val p = progress[i].value
        val button = buttons[i]
        if (!button.isEmpty && !field.isEmpty) translationX = (anchor(i) - button.center.x) * (1f - p)
        val scale = .3f + .7f * (p * 1.3f).coerceIn(0f, 1f)
        scaleX = scale
        scaleY = scale
        alpha = (p * 2f).coerceIn(0f, 1f)
    }

    /** Kropla Liquid Glass przycisku [i] z ikoną, dopóki przycisk się wykluwa. */
    @Composable
    fun BoxScope.Drop(i: Int, spec: HatchSpec, glass: LiquidGlass, dark: Boolean, backdrop: Backdrop) {
        val surface = remember(glass, dark, spec.tint) {
            LiquidSurface(glass, GlassStyles.Control.liquidStrength(spec.tint), dark, tint = spec.tint) { drop(i) }
        }
        // Kropla zmienia się w każdej klatce; własna warstwa nie przerysowuje przy tym paska i sceny pod nim.
        Box(Modifier.matchParentSize().graphicsLayer().glass(backdrop, RectangleShape, GlassStyles.Control, liquid = surface))
        Box(
            Modifier
                .offset {
                    val region = drop(i).bounds
                    val half = spec.iconSize.toPx() / 2f
                    IntOffset((region.center.x - half).roundToInt(), (buttons[i].center.y - half).roundToInt())
                }
                .size(spec.iconSize)
                .graphicsLayer {
                    val p = progress[i].value
                    alpha = ((p - .3f) / .5f).coerceIn(0f, 1f)
                    val scale = radius(i) / (buttons[i].width / 2f).coerceAtLeast(1f)
                    scaleX = scale
                    scaleY = scale
                },
        ) { Icon(spec.icon, spec.iconSize, spec.color, spec.stroke) }
    }

    private companion object {
        /** Po wjeździe ekranu rozmowy (360 ms). */
        const val Start = 280L
        val Pop = spring<Float>(dampingRatio = .7f, stiffness = 260f)
        val Follow = spring<Float>(dampingRatio = .85f, stiffness = 150f)
    }
}

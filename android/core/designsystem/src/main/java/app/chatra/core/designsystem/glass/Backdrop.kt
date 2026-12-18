package app.chatra.core.designsystem.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntSize

/**
 * Scena, którą próbkuje szkło. Źródło nagrywa swoją zawartość do [layer], a panele szklane
 * rysują rozmyty fragment tej warstwy pod sobą. Panel nigdy nie należy do własnego źródła,
 * więc nie ma rekurencji (specyfikacja 4: kolejność renderowania szkła).
 */
@Stable
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    /**
     * Położenie sceny. Zwykła zmienna, nie stan: czytana w rysowaniu panelu przerysowywałaby wszystkie panele
     * w każdej klatce przejścia między ekranami (ekran jedzie razem ze sceną). Gdy scena się przesuwa,
     * [moveTo] przestawia tylko przesunięcia warstw w panelach ([followers]).
     */
    internal var positionInRoot = Offset.Unspecified
        private set
    /** Scena ma już położenie; jedyny stan położenia, jaki obserwuje rysowanie panelu (zmienia się raz). */
    internal var placed by mutableStateOf(false)
        private set
    internal var recorded by mutableStateOf(false)
    /** Panele próbkujące scenę: wywoływane po jej przesunięciu. */
    internal val followers = LinkedHashSet<() -> Unit>()

    internal fun moveTo(position: Offset) {
        if (positionInRoot == position) return
        positionInRoot = position
        if (!placed) placed = true
        if (followers.isNotEmpty()) followers.toTypedArray().forEach { it() }
    }
    /** Scena stoi w miejscu (tło): szkło bierze zmrożoną kopię ze wspólnych [frosts] zamiast liczyć własną. */
    internal var still = false
    /** Zmrożone kopie całej sceny według σ (px), liczone raz i współdzielone przez wszystkie panele. */
    internal val frosts = HashMap<Float, Frost>()
}

/** Rozmyta kopia całej sceny w skali [scale]; HWUI trzyma jej wynik, dopóki scena się nie zmieni. */
internal class Frost(val layer: GraphicsLayer, val scale: Float) {
    var size = IntSize.Zero
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/**
 * Oznacza zawartość jako scenę dla szkła położonego nad nią. [cache]: scena jest statyczna (tło), więc HWUI
 * rasteryzuje ją raz do tekstury, a ekran i każdy panel szkła próbkują tę teksturę zamiast odtwarzać nagranie
 * (np. kilka pełnoekranowych gradientów) przy każdym rysowaniu panelu.
 */
/**
 * [still]: scena nie przesuwa się ani nie zmienia przy przewijaniu. Szkło Liquid Glass rozmywa ją wtedy raz dla
 * wszystkich paneli, a panele w ruchu (dymki, nagłówek listy) tylko przesuwają wycinek tej kopii.
 */
fun Modifier.backdropSource(backdrop: Backdrop, cache: Boolean = false, still: Boolean = false): Modifier = this then BackdropSourceElement(backdrop, cache, still)

private data class BackdropSourceElement(val backdrop: Backdrop, val cache: Boolean, val still: Boolean) : ModifierNodeElement<BackdropSourceNode>() {
    override fun create() = BackdropSourceNode(backdrop, cache).also { backdrop.still = still }
    override fun update(node: BackdropSourceNode) {
        node.backdrop = backdrop
        node.cache = cache
        backdrop.still = still
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "backdropSource"
    }
}

private class BackdropSourceNode(var backdrop: Backdrop, var cache: Boolean) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {

    override fun onDetach() {
        val graphics = currentValueOf(LocalGraphicsContext)
        backdrop.frosts.values.forEach { graphics.releaseGraphicsLayer(it.layer) }
        backdrop.frosts.clear()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        backdrop.moveTo(coordinates.positionInRoot())
    }

    override fun ContentDrawScope.draw() {
        val layer = backdrop.layer
        layer.compositingStrategy = if (cache) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        layer.record { this@draw.drawContent() }
        drawLayer(layer)
        if (!backdrop.recorded) backdrop.recorded = true
    }
}

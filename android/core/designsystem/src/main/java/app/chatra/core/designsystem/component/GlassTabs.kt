package app.chatra.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import app.chatra.core.designsystem.theme.LocalAppearanceTokens
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.roundToInt

/** Pozycja w jednostkach zakładek. Dock zachowuje ją podczas przejścia między ekranami. */
@Stable
class TabLens internal constructor(selected: Int) {
    internal val position = Animatable(selected.toFloat())
    internal var drag by mutableStateOf<Float?>(null)
}

@Composable
fun rememberTabLens(selected: Int): TabLens? {
    if (!liquidGlassEnabled()) return null
    val lens = remember { TabLens(selected) }
    // Po puszczeniu palca sprężyna startuje z ostatniej pozycji przeciągnięcia.
    LaunchedEffect(lens, selected) {
        snapshotFlow { lens.drag }.collectLatest { drag ->
            if (drag != null) lens.position.snapTo(drag)
            else lens.position.animateTo(selected.toFloat(), spring(dampingRatio = .72f, stiffness = 420f))
        }
    }
    return lens
}

internal fun tabAt(x: Float, width: Int, count: Int, rtl: Boolean): Float {
    val index = (x / width.coerceAtLeast(1) * count - .5f).coerceIn(0f, count - 1f)
    return if (rtl) count - 1f - index else index
}

/** Soczewka próbkuje tę samą scenę co pasek. Etykiety i cele dotykowe pozostają nieruchome. */
@Composable
fun GlassTabs(
    lens: TabLens?,
    count: Int,
    gap: Dp,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    if (lens == null || count < 2) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), content = content)
        return
    }
    val select by rememberUpdatedState(onSelect)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val position = lens.position
    val lift = animateFloatAsState(if (lens.drag == null) 0f else 1f, spring(.72f, 520f), label = "TabLift")
    val surface = LocalAppearanceTokens.current.surface
    Box(modifier.pointerInput(lens, count, rtl) {
        try {
            detectHorizontalDragGestures(
                onDragStart = { lens.drag = tabAt(it.x, size.width, count, rtl) },
                onDragCancel = { lens.drag = null },
                onDragEnd = {
                    lens.drag?.let { select(it.roundToInt()) }
                    lens.drag = null
                },
            ) { change, _ -> lens.drag = tabAt(change.position.x, size.width, count, rtl) }
        } finally {
            lens.drag = null
        }
    }) {
        GlassSurface(
            GlassStyles.Control, CircleShape,
            Modifier.matchParentSize().layout { measurable, constraints ->
                val step = (constraints.maxWidth + gap.roundToPx()).toFloat() / count
                val width = (step - gap.roundToPx()).roundToInt().coerceAtLeast(1)
                val thumb = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    thumb.placeRelative((step * position.value).roundToInt(), 0)
                }
            }.graphicsLayer {
                val distance = abs(position.value - position.value.roundToInt())
                scaleX = 1f + .15f * distance + .04f * lift.value
                scaleY = 1f - .12f * distance + .08f * lift.value
            },
            shadows = listOf(Shadows.SegmentThumb),
        ) {
            Box(Modifier.fillMaxSize().drawBehind {
                drawRoundRect(
                    surface.copy(alpha = (.65f - .62f * lift.value).coerceIn(0f, 1f)),
                    cornerRadius = CornerRadius(size.minDimension / 2f),
                )
            })
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

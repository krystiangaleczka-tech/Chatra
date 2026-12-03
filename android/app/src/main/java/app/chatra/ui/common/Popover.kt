package app.chatra.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import kotlin.math.roundToInt

/** Pozycja menu kontekstowego; [destructive] rysuje etykietę kolorem błędu. */
data class PopoverItem(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** Gdzie menu wyrasta z kotwicy: pod przyciskiem od jego prawej (iOS „…”) albo lewej krawędzi. */
enum class PopoverPlacement { BelowEnd, BelowStart }

class PopoverRequest(val anchor: Rect, val items: List<PopoverItem>, val title: String? = null, val placement: PopoverPlacement = PopoverPlacement.BelowEnd)

/**
 * Menu wyskakujące z przycisku zamiast okna na środku ekranu. Host leży w tym samym oknie co ekrany,
 * więc szkło menu próbkuje treść pod spodem (Popup w osobnym oknie by tego nie umiał).
 */
class PopoverState {
    var request by mutableStateOf<PopoverRequest?>(null)
        private set

    fun show(anchor: Rect, items: List<PopoverItem>, title: String? = null, placement: PopoverPlacement = PopoverPlacement.BelowEnd) {
        request = PopoverRequest(anchor, items, title, placement)
    }

    fun dismiss() { request = null }
}

val LocalPopover = staticCompositionLocalOf { PopoverState() }

/** Zapamiętuje położenie elementu w układzie okna; potrzebne, by menu wyrosło z tego miejsca. */
fun Modifier.popoverAnchor(onBounds: (Rect) -> Unit): Modifier = onGloballyPositioned { onBounds(it.boundsInRoot()) }

private val MenuWidth = 252.dp
private val ItemHeight = 48.dp
private val TitleHeight = 36.dp
private val Margin = 12.dp
private val Gap = 6.dp

@Composable
fun PopoverHost(state: PopoverState) {
    var shown by remember { mutableStateOf<PopoverRequest?>(null) }
    val visible = remember { MutableTransitionState(false) }
    LaunchedEffect(state.request) {
        state.request?.let { shown = it }
        visible.targetState = state.request != null
    }
    BackHandler(enabled = state.request != null) { state.dismiss() }
    val request = shown ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (state.request != null) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.dismiss() } })
        }
        val density = LocalDensity.current
        val width = minOf(MenuWidth, maxWidth - Margin * 2)
        val height = ItemHeight * request.items.size + (if (request.title != null) TitleHeight else 0.dp)
        val position = with(density) {
            val w = width.toPx(); val h = height.toPx(); val m = Margin.toPx(); val g = Gap.toPx()
            val screenW = maxWidth.toPx(); val screenH = maxHeight.toPx()
            val anchor = request.anchor
            val x = (if (request.placement == PopoverPlacement.BelowEnd) anchor.right - w else anchor.left).coerceIn(m, (screenW - w - m).coerceAtLeast(m))
            val below = anchor.bottom + g + h <= screenH - m
            val y = (if (below) anchor.bottom + g else anchor.top - g - h).coerceIn(m, (screenH - h - m).coerceAtLeast(m))
            val pivotX = ((anchor.center.x - x) / w).coerceIn(0f, 1f)
            Triple(IntOffset(x.roundToInt(), y.roundToInt()), TransformOrigin(pivotX, if (below) 0f else 1f), below)
        }
        AnimatedVisibility(
            visibleState = visible,
            modifier = Modifier.offset { position.first },
            enter = fadeIn(tween(110)) + scaleIn(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.55f, transformOrigin = position.second),
            exit = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.8f, transformOrigin = position.second),
        ) {
            GlassSurface(
                GlassStyles.Card, RoundedCornerShape(20.dp),
                Modifier.width(width).semantics { paneTitle = request.title ?: "Menu"; dismiss { state.dismiss(); true } },
                shadows = listOf(Shadows.Card),
            ) {
                Column {
                    request.title?.let {
                        BasicText(it, Modifier.fillMaxWidth().height(TitleHeight).padding(start = 16.dp, end = 16.dp, top = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = chatraText(13f, 600, color = ChatraColors.TextSecondary))
                    }
                    request.items.forEachIndexed { index, item ->
                        if (index > 0 || request.title != null) Box(Modifier.fillMaxWidth().height(0.5.dp).background(ChatraColors.Ink07))
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = ItemHeight - 1.dp)
                                .semantics { role = Role.Button }
                                .pressable({ state.dismiss(); item.onClick() })
                                .padding(horizontal = 16.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            BasicText(item.label, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = chatraText(16f, color = if (item.destructive) ChatraColors.Error else ChatraColors.TextPrimary))
                        }
                    }
                }
            }
        }
    }
}

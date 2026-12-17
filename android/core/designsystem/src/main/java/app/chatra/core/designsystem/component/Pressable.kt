package app.chatra.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import app.chatra.core.designsystem.theme.LocalAppearanceTokens

/**
 * Kliknięcie bez rippla Material (plansze nie mają efektu falowania). Stan naciśnięcia
 * pokazują komponenty same, jeśli projekt go przewiduje.
 */
fun Modifier.pressable(onClick: () -> Unit, enabled: Boolean = true): Modifier = composed {
    clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick)
}

@Composable
fun liquidGlassEnabled() = LocalAppearanceTokens.current.liquidGlass && !LocalReduceTransparency.current

/** Reaguj na to samo naciśnięcie co clickable, również przy anulowaniu przez przewijanie. */
@Composable
fun Modifier.glassPressable(shape: Shape, onClick: () -> Unit, enabled: Boolean = true): Modifier {
    if (!liquidGlassEnabled() || !enabled) return pressable(onClick, enabled)
    val source = remember { MutableInteractionSource() }
    var contact by remember { mutableStateOf(Offset.Unspecified) }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(source) {
        source.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    contact = event.pressPosition
                    pressed = true
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
            }
        }
    }
    val lift = animateFloatAsState(
        if (pressed) 1f else 0f, spring(dampingRatio = .65f, stiffness = 580f), label = "GlassPress",
    )
    return clickable(source, indication = null, onClick = onClick)
        .graphicsLayer {
            scaleX = 1f + .035f * lift.value
            scaleY = 1f - .045f * lift.value
        }
        .drawWithContent {
            drawContent()
            val strength = lift.value.coerceIn(0f, 1f)
            if (strength > 0f && size.minDimension > 0f) {
                val outline = shape.createOutline(size, layoutDirection, this)
                clipPath(Path().apply { addOutline(outline) }) {
                    drawRect(Brush.radialGradient(
                        listOf(Color.White.copy(alpha = .30f * strength), Color.Transparent),
                        center = if (contact.isSpecified) contact else center,
                        radius = size.minDimension * 1.22f,
                    ))
                }
            }
        }
}

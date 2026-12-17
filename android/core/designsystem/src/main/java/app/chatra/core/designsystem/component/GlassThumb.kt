package app.chatra.core.designsystem.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

/** Na jednobarwnym torze wystarczy odsłonić tor pod gałką. Bez dodatkowej warstwy rozmycia. */
fun DrawScope.drawGlassThumb(center: Offset, radius: Float, color: Color, lift: Float) {
    val t = lift.coerceIn(0f, 1f)
    val light = center - Offset(radius * .45f, radius * .55f)
    scale(1f + .28f * t, 1f + .10f * t, center) {
        drawCircle(Color(0x29121B38), radius, center + Offset(0f, 1.dp.toPx()))
        drawCircle(color.copy(alpha = 1f - .72f * t), radius, center)
        drawCircle(
            Brush.radialGradient(
                0f to Color.White.copy(alpha = .46f),
                .46f to Color.Transparent,
                .88f to Color(0x1824396B),
                1f to Color.White.copy(alpha = .32f),
                center = light, radius = radius * 1.65f,
            ),
            radius, center,
        )
        val stroke = 1.dp.toPx()
        drawCircle(
            Brush.linearGradient(
                listOf(Color.White, Color.White.copy(.24f), Color.White.copy(.88f)),
                start = light, end = center * 2f - light,
            ),
            radius - stroke / 2f, center, style = Stroke(stroke),
        )
    }
}

package app.chatra.core.designsystem.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Mocniej rozpraszamy tło pod tekstem, zachowujemy więcej szczegółów pod małymi kontrolkami. */
enum class GlassLens(val blur: Dp, val depth: Dp, val tint: Float) {
    Clear(5.dp, 10.dp, .64f),
    Dock(7.dp, 14.dp, .72f),
    Bubble(9.dp, 7.dp, .80f),
    Panel(13.dp, 12.dp, .78f),
    Sheet(19.dp, 16.dp, .91f),
}

/**
 * Współrzędne w pikselach pomniejszonej warstwy. Margines rozmycia nie jest częścią soczewki.
 * Promienie są już rozwiązane przez Compose, również dla ogonka dymka i układu RTL.
 */
internal data class LensGeometry(val bounds: RoundRect, val depth: Float)

internal fun lensGeometry(rect: RoundRect, depthPx: Float, margin: Float, scale: Float): LensGeometry? {
    val depth = minOf(depthPx, rect.width / 2f, rect.height / 2f)
    if (depth <= 0f) return null
    return LensGeometry(
        RoundRect(
            (rect.left + margin) * scale, (rect.top + margin) * scale,
            (rect.right + margin) * scale, (rect.bottom + margin) * scale,
            rect.topLeftCornerRadius * scale, rect.topRightCornerRadius * scale,
            rect.bottomRightCornerRadius * scale, rect.bottomLeftCornerRadius * scale,
        ),
        depth * scale,
    )
}

/** Jedna kompilacja na panel. Pozycja panelu na ekranie nie jest parametrem shadera. */
@RequiresApi(33)
internal class LiquidLens {
    private val shader = RuntimeShader(LensShader)

    fun applyTo(background: RenderEffect, geometry: LensGeometry): RenderEffect {
        val rect = geometry.bounds
        shader.setFloatUniform("center", rect.center.x, rect.center.y)
        shader.setFloatUniform("extent", rect.width / 2f, rect.height / 2f)
        shader.setFloatUniform(
            "radii", rect.topLeftCornerRadius.x, rect.topRightCornerRadius.x,
            rect.bottomRightCornerRadius.x, rect.bottomLeftCornerRadius.x,
        )
        shader.setFloatUniform("depth", geometry.depth)
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "scene"), background)
    }
}

// Profil zaokrąglonego brzegu. Analityczna normalna pozwala pominąć dodatkowe próbki
// do wyznaczania pochodnych. Wnętrze panelu wymaga tylko jednego odczytu sceny.
private const val LensShader = """
    uniform shader scene;
    uniform float2 center;
    uniform float2 extent;
    uniform float4 radii;
    uniform float depth;

    half4 main(float2 p) {
        float2 local = p - center;
        float radius = local.y < 0.0
            ? (local.x < 0.0 ? radii.x : radii.y)
            : (local.x < 0.0 ? radii.w : radii.z);
        float2 q = abs(local) - extent + radius;
        float2 corner = max(q, 0.0);
        float len = length(corner);
        float inset = radius - len - min(max(q.x, q.y), 0.0);
        if (inset >= depth || inset < -1.0) return scene.eval(p);

        float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
        float2 normal = sign(local) * (len > 0.001 ? corner / len : axis);
        float edge = clamp(1.0 - inset / depth, 0.0, 1.0);
        // Prawo Snelliusa dla zaokrąglonego szkła (n = 1.48). Przesunięcie zanika
        // gładko na styku z płaskim środkiem. Każdy kanał ma inną drogę optyczną.
        float incident = edge * edge;
        float transmitted = incident / 1.48;
        float bend = incident * sqrt(1.0 - transmitted * transmitted)
                   - transmitted * sqrt(1.0 - incident * incident);
        float2 offset = normal * (depth * 1.85 * bend);
        half4 sampleG = scene.eval(p - offset);
        half3 rgb = half3(scene.eval(p - offset * 1.075).r, sampleG.g,
                          scene.eval(p - offset * 0.925).b);

        // Odbicie Fresnela oraz dwa bliki o różnej sile, zależne od kierunku normalnej.
        float facing = dot(normal, float2(-0.54, -0.842));
        float glare = pow(abs(facing), 6.0) * (facing > 0.0 ? 1.0 : 0.62);
        float fresnel = edge * edge * edge * edge * edge;
        float shine = fresnel * (0.32 + 0.60 * glare) + edge * edge * glare * 0.18;
        rgb *= 1.0 - 0.12 * (edge - fresnel);
        return half4(mix(min(rgb, half3(sampleG.a)), half3(sampleG.a), min(shine, 1.0)), sampleG.a);
    }
"""

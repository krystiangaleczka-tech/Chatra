/*
   Fragmenty oznaczone niżej jako „AndroidLiquidGlass” (SDF zaokrąglonego prostokąta z osobnymi promieniami
   narożników, jego gradient i odczyt promieni z CornerBasedShape) pochodzą z projektu
   https://github.com/Kyant0/AndroidLiquidGlass (commit 28df770) i zostały zmienione: nazwy, układ
   współrzędnych, łączenie z rozmyciem Chatry. Oryginalna informacja o prawach autorskich:

   Copyright 2025 Kyant

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.

   Pełny tekst licencji: core/designsystem/LIQUID_GLASS_APACHE_LICENSE.txt.

   Model światła (prawo Snella na krawędzi soczewki, rozszczepienie na kanały RGB przez różne współczynniki
   załamania, połysk Fresnela przy krawędzi, odblask zależny od kąta krawędzi) napisano od nowa na wzór
   https://github.com/DnV1eX/LiquidGlassKit. Ten projekt nie ma licencji, więc nie skopiowano z niego kodu,
   tylko zasadę działania. Zestaw suwaków (krycie, załamanie, rozmycie, rozszczepienie) wzorowany na
   https://github.com/rdev/liquid-glass-react (MIT).
 */

package app.chatra.core.designsystem.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.pow

/**
 * Ustawienia testowego szkła „Liquid Glass” (suwaki 0–1). Gdy [LocalLiquidGlass] ma wartość, szklane panele
 * dostają załamanie światła na krawędziach, rozszczepienie barw i odblask, a krycie i rozmycie skalują się
 * suwakami. [simple] zostawia rozmycie, krycie i odblask, bez załamania i rozszczepienia.
 */
@Immutable
data class LiquidGlass(
    val opacity: Float = .36f,
    val refraction: Float = .86f,
    val blur: Float = .64f,
    val dispersion: Float = .57f,
    val simple: Boolean = false,
) {
    /**
     * Mnożnik σ rozmycia panelu: 0 % ostro, 100 % = dotychczasowe zmrożenie. Krzywa blur^3,3 daje przy 64 %
     * ok. 0,23 σ (≈ 6 dp przy panelach 28 dp): wzór pod szkłem zostaje czytelny w ok. 1/3 kontrastu, jak
     * mieszanka obrazu ostrego i zmrożonego w szkle launchera Luma przy tym samym ustawieniu.
     */
    internal val blurScale: Float get() = blur.coerceIn(0f, 1f).toDouble().pow(3.3).toFloat()

    /** Mnożnik krycia gradientu powierzchni: 36 % ≈ 0,45 dotychczasowego (górna krawędź kontrolki ≈ 0,33). */
    internal val fillScale: Float get() = 1.25f * opacity.coerceIn(0f, 1f)

    internal val lens: Boolean get() = !simple && refraction > 0f
}

/** Null: Liquid Glass wyłączone (zwykłe szkło Chatry). */
val LocalLiquidGlass = staticCompositionLocalOf<LiquidGlass?> { null }

/** Załamanie i odblask wymagają RuntimeShader (Android 13). */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
fun liquidGlassSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Promienie narożników w px: lewy górny, prawy górny, prawy dolny, lewy dolny. */
internal data class CornerRadii(val topLeft: Float, val topRight: Float, val bottomRight: Float, val bottomLeft: Float) {
    fun scaled(k: Float) = CornerRadii(topLeft * k, topRight * k, bottomRight * k, bottomLeft * k)
}

/** AndroidLiquidGlass: promienie z CornerBasedShape (z uwzględnieniem RTL), najwyżej połowa krótszego boku. */
internal fun cornerRadii(shape: Shape, size: Size, direction: LayoutDirection, density: Density): CornerRadii? {
    if (shape !is CornerBasedShape) return null
    val max = size.minDimension / 2f
    val ltr = direction == LayoutDirection.Ltr
    fun px(start: Boolean, top: Boolean): Float {
        val corner = when {
            top && start -> shape.topStart
            top -> shape.topEnd
            start -> shape.bottomStart
            else -> shape.bottomEnd
        }
        return corner.toPx(size, density).coerceIn(0f, max)
    }
    return CornerRadii(topLeft = px(ltr, true), topRight = px(!ltr, true), bottomRight = px(!ltr, false), bottomLeft = px(ltr, false))
}

/** Parametry soczewki w px pełnej rozdzielczości; skalowane do warstwy rozmycia przy tworzeniu efektu. */
internal data class LensKey(
    val width: Float,
    val height: Float,
    val radii: CornerRadii,
    /** Szerokość pasa krawędzi, w którym światło się załamuje. */
    val thickness: Float,
    /** Wysokość szkła: mnożnik przesunięcia z prawa Snella. */
    val depth: Float,
    /** Względna różnica załamania kanałów R i B wobec G. */
    val dispersion: Float,
)

// AndroidLiquidGlass: SDF zaokrąglonego prostokąta i jego gradient (zmienione: osłona przed normalize(0)).
private const val SDF = """
float radiusAt(float2 p, float4 r) {
    if (p.x >= 0.0) return p.y <= 0.0 ? r.y : r.z;
    return p.y <= 0.0 ? r.x : r.w;
}

float sdRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 c = abs(p) - (halfSize - float2(radius));
    return length(max(c, 0.0)) - radius + min(max(c.x, c.y), 0.0);
}

float2 gradSdRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 c = abs(p) - (halfSize - float2(radius));
    if (c.x > 0.0 || c.y > 0.0) return sign(p) * normalize(max(c, 0.0));
    float gx = step(c.y, c.x);
    return sign(p) * float2(gx, 1.0 - gx);
}
"""

/**
 * Soczewka nad rozmytą sceną. Wewnątrz pasa krawędzi szkło jest wypukłe: kąt padania rośnie ku brzegowi,
 * promień załamuje się wg prawa Snella (n = 1,5), więc obraz pobierany jest głębiej, w stronę środka panelu.
 * Kanały R i B mają nieco inne współczynniki, co daje tęczowe obwódki na kontrastowych krawędziach.
 */
private const val LENS = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float4 radii;
uniform float thickness;
uniform float lift;
uniform float dispersion;
""" + SDF + """
const float IOR = 1.5;

float bend(float inside) {
    float r = 1.0 - inside / thickness;
    float incident = asin(r * r);
    float transmitted = asin(sin(incident) / IOR);
    return -tan(transmitted - incident);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - origin - halfSize;
    float radius = radiusAt(p, radii);
    float inside = -sdRoundedRect(p, halfSize, radius);
    if (inside <= 0.0 || inside >= thickness) return content.eval(coord);
    float2 normal = gradSdRoundedRect(p, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));
    float2 shift = -normal * (bend(inside) * lift);
    half4 green = content.eval(coord + shift);
    if (dispersion <= 0.0) return green;
    half red = content.eval(coord + shift * (1.0 - dispersion)).r;
    half blue = content.eval(coord + shift * (1.0 + dispersion)).b;
    return half4(red, green.g, blue, green.a);
}
"""

/**
 * Odblask krawędzi (rysowany trybem Plus): połysk Fresnela narasta ku brzegowi, a krawędź zwrócona do
 * światła (lewy górny róg) świeci mocno, przeciwległa słabiej, jak światło przechodzące przez szkło.
 */
private const val HIGHLIGHT = """
uniform float2 size;
uniform float4 radii;
uniform float rim;
uniform float fresnel;
uniform float glare;
uniform float2 light;
""" + SDF + """
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float radius = radiusAt(p, radii);
    float inside = -sdRoundedRect(p, halfSize, radius);
    if (inside <= 0.0 || inside >= rim) return half4(0.0);
    float2 normal = gradSdRoundedRect(p, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));
    float edge = 1.0 - inside / rim;
    float facing = dot(normal, light);
    float streak = pow(max(facing, 0.0), 4.0) + 0.5 * pow(max(-facing, 0.0), 6.0);
    float a = clamp(fresnel * edge * edge * edge + glare * streak * pow(edge, 5.0), 0.0, 1.0);
    return half4(a, a, a, a);
}
"""

/**
 * Jeden skompilowany shader na rodzaj dla całej aplikacji (kompilacja SkSL trwa kilka ms). Uniformy ustawia
 * się tuż przed utworzeniem efektu lub pędzla; RenderEffect i natywny shader zapamiętują ich kopię,
 * więc kolejne panele mogą użyć tego samego obiektu. Wywołania tylko z wątku UI (rysowanie Compose).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object LiquidShaders {
    private val lens by lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(LENS) }
    private val highlight by lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(HIGHLIGHT) }

    /** Soczewka dla warstwy rozmycia: panel zaczyna się w ([origin], [origin]) warstwy, wszystko × [k]. */
    fun lens(key: LensKey, origin: Float, k: Float): RenderEffect {
        val r = key.radii.scaled(k)
        lens.setFloatUniform("origin", origin * k, origin * k)
        lens.setFloatUniform("size", key.width * k, key.height * k)
        lens.setFloatUniform("radii", r.topLeft, r.topRight, r.bottomRight, r.bottomLeft)
        lens.setFloatUniform("thickness", key.thickness * k)
        lens.setFloatUniform("lift", key.depth * k)
        lens.setFloatUniform("dispersion", key.dispersion)
        return RenderEffect.createRuntimeShaderEffect(lens, "content")
    }

    fun highlight(size: Size, radii: CornerRadii, rim: Float): Shader {
        highlight.setFloatUniform("size", size.width, size.height)
        highlight.setFloatUniform("radii", radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft)
        highlight.setFloatUniform("rim", rim)
        highlight.setFloatUniform("fresnel", .22f)
        highlight.setFloatUniform("glare", .85f)
        // Światło z lewej u góry, jak w szkle launchera Luma: znormalizowany wektor (-0,74; -1).
        highlight.setFloatUniform("light", -.5948f, -.8038f)
        return highlight
    }
}

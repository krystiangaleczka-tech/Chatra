/*
   Szkło karty według liquid-glass-react (https://github.com/rdev/liquid-glass-react, commit ac48eab,
   src/index.tsx): ustawienia przykładu „User Info Card”, tryb „polar” z jego mapą przesunięć, warstwy
   „Over Light” i dwa obramowania. Przeniesione z filtrów CSS i SVG na RenderEffect i AGSL.

   Copyright 2025 MAX ROVENSKY

   Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
   associated documentation files (the “Software”), to deal in the Software without restriction, including
   without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
   copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the
   following conditions:

   The above copyright notice and this permission notice shall be included in all copies or substantial
   portions of the Software.

   THE SOFTWARE IS PROVIDED “AS IS”, WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT
   LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO
   EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
   IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR
   THE USE OR OTHER DEALINGS IN THE SOFTWARE.

   Tekst licencji: core/designsystem/LIQUID_GLASS_REACT_MIT_LICENSE.txt.
 */

package app.chatra.core.designsystem.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import app.chatra.core.designsystem.R
import kotlin.math.max
import kotlin.math.min

/**
 * Położenie palca względem kontenera jak `mouseOffset` biblioteki: −50…50 (% szerokości i wysokości
 * od środka). Zostaje po puszczeniu, jak położenie myszy w przeglądarce. Czytane przy rysowaniu obramowania.
 */
@Stable
class CardPointer {
    var offset by mutableStateOf(Offset.Zero)
        internal set
}

/**
 * `text-shadow` treści karty biblioteki bez Over Light: `0 2px 12px rgba(0,0,0,.4)`. Rozmycie CSS 12 px to
 * σ 6 px; cień tekstu Androida bierze promień r, z którego Skia liczy σ = 0,57735 · r + 0,5.
 */
fun cardTextShadow(density: Float): Shadow {
    val sigma = 6f * density
    return Shadow(Color.Black.copy(alpha = .4f), Offset(0f, 2f * density), (sigma - .5f) / .57735f)
}

/** Cień tekstów leżących na karcie; null (bez cienia) poza nią. */
val LocalCardTextShadow = staticCompositionLocalOf<Shadow?> { null }

/** Styl tekstu z cieniem karty, gdy tekst leży na karcie z [LocalCardTextShadow]. */
@Composable
fun TextStyle.onCard(): TextStyle = LocalCardTextShadow.current?.let { copy(shadow = it) } ?: this

/** `mouseContainer`: śledzi palec na całym kontenerze, nie zabierając zdarzeń liście ani przyciskom. */
fun Modifier.trackCardPointer(pointer: CardPointer): Modifier = pointerInput(pointer) {
    awaitPointerEventScope {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed } ?: continue
            val w = size.width.coerceAtLeast(1).toFloat()
            val h = size.height.coerceAtLeast(1).toFloat()
            pointer.offset = Offset((change.position.x - w / 2f) / w * 100f, (change.position.y - h / 2f) / h * 100f)
        }
    }
}

/**
 * Parametry `<LiquidGlass>` dla karty: [displacementScale] siła przesunięcia przy krawędzi (px CSS → dp),
 * [blurAmount] rozmycie (`blur((overLight ? 12 : 4) + blurAmount · 32 px)`), [saturation] w %,
 * [aberrationIntensity] rozszczepienie kanałów, [overLight] przyciemnienie szkła. [shade]: dodatek Chatry, czarna
 * warstwa o tej alfie nad szkłem (pod obramowaniem i treścią), dla czytelności tekstu w ciemnym motywie.
 */
@Immutable
data class LiquidCard(
    val displacementScale: Float = 100f,
    val blurAmount: Float = .5f,
    val saturation: Float = 140f,
    val aberrationIntensity: Float = 2f,
    val overLight: Boolean = false,
    val shade: Float = 0f,
    val pointer: CardPointer? = null,
) {
    companion object {
        /**
         * Przykład „User Info Card” (wartości startowe dema) w trybie polar, bez Over Light w obu motywach
         * (w ciemnym Over Light czerniło kartę). W ciemnym motywie karta jest przyciemniona czernią 30 % ([shade]),
         * bo jasny tekst leżał na jasnej, załamanej tapecie. Suwaki Załamanie, Rozmycie i Rozszczepienie skalują
         * wartości dema względem swoich domyślnych pozycji, więc przy ustawieniach domyślnych karta ma dokładnie
         * wartości dema.
         */
        fun of(glass: LiquidGlass, dark: Boolean, pointer: CardPointer?): LiquidCard {
            val defaults = LiquidGlass()
            return LiquidCard(
                displacementScale = 100f * glass.refraction / defaults.refraction,
                blurAmount = .5f * glass.blur / defaults.blur,
                aberrationIntensity = 2f * glass.dispersion / defaults.dispersion,
                shade = if (dark) .3f else 0f,
                pointer = pointer,
            )
        }
    }

    /** σ `backdrop-filter: blur()` w dp. */
    val blurDp: Float get() = (if (overLight) 12f else 4f) + blurAmount * 32f

    /** Skale `feDisplacementMap` kanałów R, G, B w dp (tryb inny niż „shader”: ujemne). */
    fun channelScales(): Triple<Float, Float, Float> {
        val scale = if (overLight) displacementScale * .5f else displacementScale
        return Triple(-scale, scale * (-1f - aberrationIntensity * .05f), scale * (-1f - aberrationIntensity * .1f))
    }
}

/** `preserveAspectRatio="xMidYMid slice"`: mapa pokrywa ramkę, wyśrodkowana. Zwraca początek i px na teksel. */
internal fun sliceMapping(box: Size, mapWidth: Int, mapHeight: Int): Pair<Offset, Float> {
    val scale = max(box.width / mapWidth, box.height / mapHeight)
    return Offset((box.width - mapWidth * scale) / 2f, (box.height - mapHeight * scale) / 2f) to scale
}

/** Stopnie i położenie przystanków gradientu obramowania biblioteki dla `mouseOffset` [offset]. */
internal data class CardRim(val angle: Float, val first: Float, val second: Float, val x: Float)

internal fun cardRim(offset: Offset) = CardRim(
    angle = 135f + offset.x * 1.2f,
    first = max(10f, 33f + offset.y * .3f) / 100f,
    second = min(90f, 66f + offset.y * .4f) / 100f,
    x = kotlin.math.abs(offset.x),
)

/** Jeden przebieg filtra SVG w px węzła; służy też za klucz efektu. */
internal data class CardOptics(val size: Size, val mapOrigin: Offset, val mapScale: Float, val red: Float, val green: Float, val blue: Float)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object CardShaders {
    @Volatile private var map: Bitmap? = null
    private val shader by lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(CARD) }
    private var mapShader: BitmapShader? = null

    fun polarMap(context: Context): Bitmap = map ?: BitmapFactory.decodeResource(
        context.resources, R.raw.liquid_glass_react_polar,
        BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 },
    ).also { map = it }

    fun effect(context: Context, o: CardOptics): RenderEffect {
        val s = shader
        val bitmap = polarMap(context)
        val input = mapShader ?: BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            .also { mapShader = it }
        s.setInputShader("map", input)
        s.setFloatUniform("size", o.size.width, o.size.height)
        s.setFloatUniform("mapping", o.mapOrigin.x, o.mapOrigin.y, o.mapScale)
        s.setFloatUniform("scales", o.red, o.green, o.blue)
        return RenderEffect.createRuntimeShaderEffect(s, "content")
    }
}

/**
 * GlassFilter biblioteki: `feDisplacementMap` (P(x + s·(R − ½), y + s·(B − ½))) osobno dla kanałów R, G i B,
 * każdy wycięty macierzą kolorów i złożony trybem „screen”. Maska krawędzi biblioteki ma alfę 1 w całej ramce
 * (mapa JPEG jest nieprzezroczysta), więc przesunięty obraz pokrywa całe szkło. Próbka spoza ramki to jej
 * lustrzane odbicie przy krawędzi, jak w Chromium (tło `backdrop-filter` z krawędziami lustrzanymi; sprawdzone
 * renderem filtra biblioteki w Chromium). Pominięty jest tylko końcowy `feGaussianBlur` o σ 0,3 px.
 */
private const val CARD = """
    uniform shader content;
    uniform shader map;
    uniform float2 size;
    uniform float3 mapping;
    uniform float3 scales;

    half4 at(float2 q) {
        float2 m = size - abs(size - abs(q));
        return content.eval(clamp(m, float2(0.5), size - 0.5));
    }

    half4 main(float2 p) {
        half4 d = map.eval((p - mapping.xy) / mapping.z);
        float2 v = float2(d.r, d.b) - 0.5;
        half4 r = at(p + scales.x * v);
        half4 g = at(p + scales.y * v);
        half4 b = at(p + scales.z * v);
        return half4(r.r, g.g, b.b, 1.0 - (1.0 - r.a) * (1.0 - g.a) * (1.0 - b.a));
    }
"""

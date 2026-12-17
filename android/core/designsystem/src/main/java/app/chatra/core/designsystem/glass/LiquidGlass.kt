/*
   Odczyt promieni narożników z CornerBasedShape ([cornerRadii], oznaczony niżej jako „AndroidLiquidGlass”)
   pochodzi z projektu https://github.com/Kyant0/AndroidLiquidGlass (commit 28df770) i został zmieniony.
   Oryginalna informacja o prawach autorskich:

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

   Optyka szkła (shader OPTICS, pigment, zmrożona kopia tła, refleksy i ruch pod palcem) jest przeniesiona
   z launchera Luma (repozytorium ios27-launcher-android, GlassOptics.kt i Glass.kt). Zmieniono tylko to,
   czego wymaga Chatra: obraz ostry i zmrożony pochodzą z nagranej sceny zamiast z bitmap tapety, a kontur
   ma osobny promień w każdym narożniku. Gładka suma dwóch kropli to wielomianowe smin Inigo Quileza.
 */

package app.chatra.core.designsystem.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ustawienia testowego szkła „Liquid Glass” (suwaki 0–1), jak `Look` launchera Luma: [opacity] to krycie
 * pigmentu, [refraction] załamanie na krawędzi, [blur] udział zmrożonego obrazu (w launcherze „diffusion”),
 * [dispersion] rozszczepienie barw. [simple]: zmrożone tło, pigment i cienka krawędź, bez optyki i ruchu.
 */
@Immutable
data class LiquidGlass(
    val opacity: Float = .36f,
    val refraction: Float = .86f,
    val blur: Float = .64f,
    val dispersion: Float = .57f,
    val simple: Boolean = false,
) {
    /** Udział pigmentu panelu o sile [strength]. Krycie zmienia tylko pigment (launcher: `Look.coverage`). */
    fun coverage(strength: Float, dark: Boolean): Float =
        (strength + (1f - strength) * opacity.coerceIn(0f, 1f) * (if (dark) .87f else .76f)).coerceIn(0f, 1f)
}

/** Null: Liquid Glass wyłączone (zwykłe szkło Chatry). */
val LocalLiquidGlass = staticCompositionLocalOf<LiquidGlass?> { null }

/** Optyka szkła wymaga RuntimeShader (Android 13). */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
fun liquidGlassSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Nacisk na szkło, czytany przy rysowaniu (zmiana przerysowuje tylko panel): [lift] 0–1 i punkt
 * dotyku [focus] w px panelu; nieokreślony punkt to środek szkła.
 */
@Stable
interface GlassMotion {
    val lift: Float
    val focus: Offset
}

/** Fragment węzła, który jest szkłem (kropla w podglądzie): okrąg w [bounds] i druga kropla przesunięta o [trail] w osi x. */
data class LensRegion(val bounds: Rect, val trail: Float = 0f)

/**
 * Szkło jednego panelu: ustawienia, siła pigmentu ([strength], jak `strength` w `glass()` launchera), tryb
 * ciemny, opcjonalny nacisk pod palcem i opcjonalny fragment węzła zamiast całego kształtu.
 * [card]: panel rysowany jak karta liquid-glass-react zamiast optyki launchera (poza trybem prostym).
 * [tint]: szkło barwione — pigment w tym kolorze zamiast białego lub ciemnego; jego alfa mnoży krycie.
 */
@Immutable
data class LiquidSurface(
    val glass: LiquidGlass,
    val strength: Float,
    val dark: Boolean,
    val motion: GlassMotion? = null,
    val card: LiquidCard? = null,
    val tint: Color? = null,
    val region: ((Size) -> LensRegion)? = null,
)

/** Siła pigmentu szkła barwionego: kolor ma się czytać jak przycisk akcji, a refleksy i załamanie zostają. */
const val TintedGlassStrength = .72f

/**
 * σ zmrożonej kopii sceny jak w launcherze: obraz zmniejszony 9 × i dwa przebiegi filtra pudełkowego
 * o promieniu 1/30 krótszego boku miniatury (1–8 px). Ekran 1080 px: σ ≈ 33 px.
 */
internal fun frostSigma(width: Int, height: Int): Float {
    val side = min(width, height)
    if (side <= 0) return 0f
    val small = maxOf(2, side / 9)
    val radius = (small / 30).coerceIn(1, 8)
    val count = 2 * radius + 1
    return sqrt(2f * (count * count - 1) / 12f) * side / small
}

/** Promienie narożników w px: lewy górny, prawy górny, prawy dolny, lewy dolny. */
internal data class CornerRadii(val topLeft: Float, val topRight: Float, val bottomRight: Float, val bottomLeft: Float) {
    companion object {
        fun all(r: Float) = CornerRadii(r, r, r, r)
    }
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

/**
 * Parametry jednego przebiegu optyki, w px warstwy optyki. Warstwa ma po lewej ostrą kopię sceny ([sharp]),
 * a obok zmrożoną, zmniejszoną do [frostScale], od punktu [frostOrigin] do [frostEnd]. Służy też za klucz
 * efektu: nowy RenderEffect powstaje tylko po zmianie któregoś pola.
 */
internal data class Optics(
    val box: Rect,
    val radii: CornerRadii,
    val shoulder: Float,
    val depth: Float,
    val density: Float,
    val opacity: Float,
    val dark: Boolean,
    val haze: Float,
    val prism: Float,
    val focus: Offset,
    val lift: Float,
    val trail: Float,
    val sharp: Rect,
    val frostOrigin: Offset,
    val frostScale: Float,
    val frostEnd: Offset,
    val tint: Color? = null,
)

/**
 * Shader OPTICS launchera Luma. Krawędź działa jak zakrzywiona granica powietrze–szkło (n = 1,48): obraz za
 * panelem jest przesuwany do środka, kanały R i B rozchodzą się, pigment barwi, a krawędź, Fresnel i plama
 * światła rozjaśniają. Bez kaustyki launchera (odcięta jasna linia kilka dp pod krawędzią) i bez jego
 * przyciemnienia brzegu (w jasnym motywie wyglądało jak cień wewnętrzny, do 20 % przy dolnej krawędzi).
 * Treść panelu (tekst, ikony) rysuje się zwyczajnie nad tym przebiegiem.
 */
private const val OPTICS = """
uniform shader content;
uniform float4 box;
uniform float4 radii;
uniform float4 edge;
uniform float4 finish;
uniform float4 finger;
uniform float4 sharp;
uniform float4 frost;
uniform float2 frostEnd;
uniform float4 tint;

// Promień narożnika w ćwiartce punktu: lewy górny, prawy górny, prawy dolny, lewy dolny.
float radiusAt(float2 local) {
    if (local.y < 0.0) return local.x < 0.0 ? radii.x : radii.y;
    return local.x < 0.0 ? radii.w : radii.z;
}

// Zaokrąglony kontur i jego zewnętrzna normalna jednostkowa, także na prostych odcinkach.
float3 contour(float2 local) {
    float r = radiusAt(local);
    float2 delta = abs(local) - (box.zw - float2(r));
    float2 corner = max(delta, float2(0.0));
    float arc = length(corner);
    float2 axis = delta.x > delta.y ? float2(1.0,0.0) : float2(0.0,1.0);
    float2 direction = arc > 0.0001 ? corner / max(arc,0.0001) : axis;
    return float3(arc + min(0.0,max(delta.x,delta.y)) - r, direction * sign(local));
}

// Ostra kopia sceny zmieszana ze zmrożoną (ta sama pozycja, zmrożona leży obok w skali frost.z).
float3 sampleAt(float2 pt, float fog) {
    float2 q = clamp(pt, sharp.xy, sharp.zw);
    float3 clearColor = content.eval(q).rgb;
    float2 f = clamp(frost.xy + q * frost.z, frost.xy + float2(0.5), frostEnd);
    float3 softColor = content.eval(f).rgb;
    return mix(clearColor,softColor,fog);
}

// Gładka suma dwóch konturów (wielomianowe smin Inigo Quileza). Normalna to ta sama mieszanka normalnych,
// więc światło i załamanie biegną po jednym ciągłym obrysie zamiast po dwóch.
float4 coalesce(float3 a, float3 b, float k) {
    float h = k > 0.0 ? clamp(0.5 + 0.5*(b.x-a.x)/k, 0.0, 1.0) : step(a.x, b.x);
    float2 n = mix(b.yz, a.yz, h);
    return float4(mix(b.x, a.x, h) - k*h*(1.0-h), n / max(length(n), 0.0001), h);
}

half4 main(float2 pixel) {
    float2 p = pixel - box.xy;
    float3 hit = contour(p);
    float2 middle = box.xy;
    if (abs(finger.w) > 0.001) {
        // Druga, wlokąca się kropla tego samego szkła. Wygładzanie zaczyna się dopiero, gdy proste odcinki
        // przestają się pokrywać, więc rozciągnięta pigułka zachowuje obrys.
        float run = 2.0*max(0.0, box.z-radii.x);
        float spacing = 0.5*min(box.z,box.w) *
                        smoothstep(run, run+max(radii.x,0.001), abs(finger.w));
        float4 joined = coalesce(hit, contour(p - float2(finger.w,0.0)), spacing);
        hit = joined.xyz;
        middle = box.xy + float2(finger.w*(1.0-joined.w), 0.0);
    }
    float mask = 1.0 - smoothstep(-0.65,0.65,hit.x);
    if (mask < 0.001) return half4(0.0);
    float inset = max(0.0,-hit.x);
    float lip = 1.0 - smoothstep(0.0,edge.y,inset);
    float2 n = hit.yz;
    float lift = finger.z;

    // Droga styczna przez zakrzywiony brzeg w porównaniu z powietrzem, dla n = 1,48.
    float sine = lip * 0.89;
    float offset = edge.z * sine * (inversesqrt(1.0-sine*sine) - inversesqrt(2.1904-sine*sine));
    float2 local = pixel - n * offset - (pixel - middle + (middle-finger.xy)*lift*0.42) *
                   ((0.016 + 0.044*lift) * edge.z / max(edge.y,0.01));
    float fog = finish.z * (1.0 - 0.42*lip);
    float3 rgb = sampleAt(local,fog);
    if (offset > 0.03 && finish.w > 0.0) {
        float2 split = n * min(2.7*edge.w, offset * 0.18) * finish.w;
        rgb.r = sampleAt(local+split, fog).r;
        rgb.b = sampleAt(local-split, fog).b;
    }

    // Lekkie ożywienie barw; za białymi znakami w dzień zostaje trochę więcej ciemnego pigmentu.
    float value = dot(rgb,float3(0.213,0.715,0.072));
    rgb = mix(float3(value),rgb,1.19 + lift*0.12);
    float opacity = min(1.0, finish.x + 0.16 * finish.y * smoothstep(0.46,0.94,value) * (1.0-finish.x));
    float3 dye = mix(float3(0.976,0.984,1.0),float3(0.078,0.079,0.122),finish.y);
    // Szkło barwione (dodatek Chatry): pigment w kolorze akcji, krycie podane wprost.
    if (tint.w > 0.0) {
        dye = tint.rgb;
        opacity = finish.x;
    }
    rgb = mix(rgb,dye,opacity);

    float2 lamp = float2(-0.74,-1.0) + 1.15*lift*(finger.xy-box.xy)/box.zw;
    lamp = lamp / max(0.01,length(lamp));
    float incidence = dot(n,lamp);
    float spot = pow(max(incidence,0.0),5.0) + 0.68 * pow(max(-incidence,0.0),8.0);
    float fresnel = 0.042 + 0.958 * pow(1.0 - sqrt(1.0-sine*sine), 5.0);
    float rim = 1.0 - smoothstep(0.42,1.24,inset/edge.w);
    float reflection = (0.13+spot*0.86)*rim + lip*(fresnel + spot*0.25);
    float2 cursor = (pixel-finger.xy) / min(106.0*edge.w,box.w + 36.0*edge.w);
    float shine = lift * 0.24 * exp(-dot(cursor,cursor)*2.1);
    reflection += shine + 0.034 * (1.0-p.y/box.w);
    rgb = mix(rgb,float3(1.0), clamp(reflection,0.0,0.95));
    return half4(clamp(rgb,0.0,1.0)*mask,mask);
}
"""

/**
 * Jeden skompilowany shader dla całej aplikacji (kompilacja SkSL trwa kilka ms). Uniformy ustawia się tuż
 * przed utworzeniem efektu; RenderEffect zapamiętuje ich kopię, więc kolejne panele mogą użyć tego samego
 * obiektu. Wywołania tylko z wątku UI (rysowanie Compose).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object LiquidShaders {
    private val optics by lazy(LazyThreadSafetyMode.NONE) { RuntimeShader(OPTICS) }

    fun optics(o: Optics): RenderEffect {
        val s = optics
        s.setFloatUniform("box", o.box.center.x, o.box.center.y, o.box.width / 2f, o.box.height / 2f)
        s.setFloatUniform("radii", o.radii.topLeft, o.radii.topRight, o.radii.bottomRight, o.radii.bottomLeft)
        s.setFloatUniform("edge", 0f, o.shoulder, o.depth, o.density)
        s.setFloatUniform("finish", o.opacity, if (o.dark) 1f else 0f, o.haze, o.prism)
        s.setFloatUniform("finger", o.focus.x, o.focus.y, o.lift, o.trail)
        s.setFloatUniform("sharp", o.sharp.left, o.sharp.top, o.sharp.right, o.sharp.bottom)
        s.setFloatUniform("frost", o.frostOrigin.x, o.frostOrigin.y, o.frostScale, 0f)
        s.setFloatUniform("frostEnd", o.frostEnd.x, o.frostEnd.y)
        val tint = o.tint
        if (tint == null) s.setFloatUniform("tint", 0f, 0f, 0f, 0f) else s.setFloatUniform("tint", tint.red, tint.green, tint.blue, 1f)
        return RenderEffect.createRuntimeShaderEffect(s, "content")
    }
}

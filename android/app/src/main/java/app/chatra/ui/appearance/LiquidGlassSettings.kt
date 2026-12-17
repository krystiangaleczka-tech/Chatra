package app.chatra.ui.appearance

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.background.Backgrounds
import app.chatra.core.designsystem.background.CssBackground
import app.chatra.core.designsystem.background.drawCssBackground
import app.chatra.core.designsystem.background.drawSilk
import app.chatra.core.designsystem.background.rememberSilk
import app.chatra.core.designsystem.component.ChatraSwitch
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.LocalReduceTransparency
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.glass.GlassMotion
import app.chatra.core.designsystem.glass.LensRegion
import app.chatra.core.designsystem.glass.LiquidGlass
import app.chatra.core.designsystem.glass.LiquidSurface
import app.chatra.core.designsystem.glass.backdropSource
import app.chatra.core.designsystem.glass.glass
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.designsystem.glass.rememberBackdrop
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.LocalAppearanceTokens
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.model.LiquidGlassPrefs
import app.chatra.ui.common.GlassGroup
import app.chatra.ui.common.GlassRow
import app.chatra.ui.common.drawTopLine
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Karta testowego „Liquid Glass”: przełącznik, a pod nim ustawienia materiału jak `MaterialSettings` launchera
 * Luma — podgląd z kroplą szkła, krycie, a w pełnym szkle także załamanie, rozmycie, rozszczepienie i powrót
 * do ustawień; na końcu „Proste szkło”. Suwak zmienia podgląd na bieżąco, a całą aplikację dopiero po
 * puszczeniu (jeden zapis zamiast zapisu i przebudowy wszystkich paneli w każdej klatce przeciągania).
 */
@Composable
internal fun LiquidGlassCard(prefs: LiquidGlassPrefs, onChange: ((LiquidGlassPrefs) -> LiquidGlassPrefs) -> Unit) {
    val supported = liquidGlassSupported()
    val matte = LocalReduceTransparency.current || LocalAppearanceTokens.current.matte
    var draft by remember(prefs) { mutableStateOf(prefs) }
    GlassGroup {
        GlassRow(
            "Liquid Glass (test)", ChatraIcons.Drop, Color(0xFF2F7BEA),
            summary = if (supported) "Załamanie i rozszczepienie światła na krawędziach szklanych paneli" else "Wymaga Androida 13 lub nowszego",
            first = true, enabled = supported,
            trailing = { ChatraSwitch(prefs.enabled && supported, { on -> if (supported) onChange { it.copy(enabled = on) } }, "Liquid Glass (test)") },
        )
        if (supported && prefs.enabled) {
            Column(Modifier.fillMaxWidth().drawTopLine(ChatraColors.Ink06).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (matte) BasicText(
                    "Włączone „Ogranicz przezroczystość” lub kontrast: panele zostają matowe, więc szkła nie widać.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = chatraText(13f, lineHeight = 17f, color = ChatraColors.ErrorText),
                )
                SampleLens(draft.toGlass(), LocalAppearanceTokens.current.dark)
                BasicText(
                    "Przesuń soczewkę po wzorze. Dotknij tła, by przełączyć na szachownicę lub tapetę.",
                    style = chatraText(13f, lineHeight = 17f, color = ChatraColors.TextSecondary),
                )
            }
            GlassSlider("Krycie szkła", draft.opacity, true, { draft = draft.copy(opacity = it) }) { v -> onChange { it.copy(opacity = v) } }
            if (!draft.simple) {
                GlassSlider("Załamanie światła", draft.refraction, true, { draft = draft.copy(refraction = it) }) { v -> onChange { it.copy(refraction = v) } }
                GlassSlider("Rozmycie szkła", draft.blur, true, { draft = draft.copy(blur = it) }) { v -> onChange { it.copy(blur = v) } }
                GlassSlider("Rozszczepienie barw", draft.dispersion, draft.refraction > 0f, { draft = draft.copy(dispersion = it) }) { v -> onChange { it.copy(dispersion = v) } }
                Box(Modifier.fillMaxWidth().drawTopLine(ChatraColors.Ink06).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    val pill = RoundedCornerShape(22.dp)
                    Box(
                        Modifier.heightIn(min = 44.dp).clip(pill).background(Color(0xFF1B1F2A))
                            .semantics { role = Role.Button }.pressable({ onChange { it.resetSliders() } })
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) { BasicText("Przywróć ustawienia szkła", style = chatraText(15f, 600, color = Color.White)) }
                }
            }
            GlassRow(
                "Proste szkło", ChatraIcons.Sliders, Color(0xFF5B6275), summary = "Bez załamania światła i ruchomych refleksów",
                trailing = { ChatraSwitch(draft.simple, { on -> onChange { it.copy(simple = on) } }, "Proste szkło") },
            )
        }
    }
}

private fun LiquidGlassPrefs.toGlass() = LiquidGlass(opacity, refraction, blur, dispersion, simple)

/**
 * Podgląd jak `SampleLens` launchera Luma: pasek 100 dp z lokalną teksturą 760 × 208 (szachownica albo
 * obrócona tapeta Chatry z liniami kalibracyjnymi pod kątem −21°) i okrągła kropla szkła o sile .015.
 * Przeciąganie w poziomie przesuwa kroplę (z wlokącą się drugą kroplą), po puszczeniu wraca na środek;
 * stuknięcie zmienia teksturę.
 */
@Composable
private fun SampleLens(glass: LiquidGlass, dark: Boolean) {
    val tokens = LocalAppearanceTokens.current
    val wallpaper = if (tokens.dark || tokens.contrast || tokens.composition != "Glass") CssBackground(tokens.background, emptyList()) else Backgrounds.Main
    val silk = rememberSilk(tokens.dark && !tokens.contrast)
    val backdrop = rememberBackdrop()
    var grid by rememberSaveable { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(.5f) }
    var pressed by remember { mutableStateOf(false) }
    val settling = animateFloatAsState(position, if (pressed) snap() else spring(.67f, 295f), label = "Próba szkła")
    val following = animateFloatAsState(position, spring(.84f, 135f), label = "Ślad soczewki")
    val pressure = animateFloatAsState(
        if (pressed && !glass.simple) 1f else 0f,
        if (glass.simple) snap() else spring(.68f, 520f),
        label = "Nacisk na szkło",
    )
    val surface = remember(glass, dark) {
        val motion = object : GlassMotion {
            override val lift: Float get() = pressure.value
            override val focus: Offset get() = Offset.Unspecified
        }
        LiquidSurface(glass, .015f, dark, motion) { size ->
            val diameter = min(size.height * .79f, size.width * .31f)
            val run = size.width - diameter - size.height * .28f
            val x = size.height * .14f + run * settling.value.coerceIn(0f, 1f)
            val y = (size.height - diameter) / 2f
            val delta = if (glass.simple) 0f else (following.value - settling.value) * run
            // Odstęp scalania to ćwierć średnicy: krople dzielą jeden mostek do ok. 1,13 średnicy.
            LensRegion(Rect(x, y, x + diameter, y + diameter), delta.coerceIn(-diameter * 1.3f, diameter * 1.3f))
        }
    }
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth().height(100.dp).clip(shape)
            .semantics {
                contentDescription = "Podgląd szkła"
                stateDescription = if (grid) "Szachownica" else "Tapeta z liniami"
            }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Zmień tło podglądu") { grid = !grid }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { pressed = true },
                    onDragCancel = { pressed = false; position = .5f },
                    onDragEnd = { pressed = false; position = .5f },
                ) { change, _ ->
                    change.consume()
                    position = ((change.position.x / size.width - .17f) / .66f).coerceIn(0f, 1f)
                }
            },
    ) {
        Canvas(Modifier.matchParentSize().backdropSource(backdrop)) { drawSample(grid, wallpaper, silk) }
        Box(Modifier.matchParentSize().glass(backdrop, shape, GlassStyles.Control, liquid = surface))
    }
}

/** Tekstura podglądu launchera (760 × 208) rozciągnięta na pasek, jak obraz z ContentScale.FillBounds. */
private fun DrawScope.drawSample(grid: Boolean, wallpaper: CssBackground, silk: ImageBitmap?) {
    scale(size.width / 760f, size.height / 208f, pivot = Offset.Zero) {
        if (grid) {
            for (row in 0..6) for (col in 0..23) {
                drawRect(if ((row + col) % 2 == 0) Color(0xFF273354) else Color(0xFFF0F3FF), Offset(32f * col, 32f * row), Size(32f, 32f))
            }
        } else {
            translate(760f, 0f) {
                rotate(90f, pivot = Offset.Zero) {
                    if (silk != null) drawSilk(silk, Size(208f, 760f)) else drawCssBackground(wallpaper, Size(208f, 760f))
                }
            }
            // Linie kalibracyjne należą do tła podglądu, nie do soczewki.
            rotate(-21f, pivot = Offset(380f, 104f)) {
                for (i in -8..8) {
                    val major = i % 3 == 0
                    val x = 380f + i * 46f
                    drawLine(
                        if (major) Color(0xD3394776) else Color(0xD9FFFFFF),
                        Offset(x, -180f), Offset(x, 390f),
                        strokeWidth = if (major) 13f else 4f,
                    )
                }
            }
        }
    }
}

/** Suwak 0–100 % z pigułką; przeciąganie zmienia podgląd ([onDrag]), puszczenie lub stuknięcie zapisuje ([onCommit]). */
@Composable
private fun GlassSlider(label: String, value: Float, enabled: Boolean, onDrag: (Float) -> Unit, onCommit: (Float) -> Unit) {
    val percent = (value * 100).roundToInt()
    val drag by rememberUpdatedState(onDrag)
    val commit by rememberUpdatedState(onCommit)
    val accent = ChatraColors.Accent
    val track = ChatraColors.ink(.12f)
    val edge = ChatraColors.ink(.14f)
    Column(
        Modifier.fillMaxWidth().drawTopLine(ChatraColors.Ink06).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)
            .then(if (enabled) Modifier else Modifier.alpha(.45f)),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(label, Modifier.weight(1f), style = chatraText(16f))
            BasicText("$percent%", style = chatraText(15f, 600, color = ChatraColors.TextSecondary))
        }
        Canvas(
            Modifier.fillMaxWidth().height(36.dp)
                .semantics {
                    contentDescription = label
                    stateDescription = "$percent%"
                    progressBarRangeInfo = ProgressBarRangeInfo(percent.toFloat(), 0f..100f, 19)
                    if (enabled) setProgress { target -> commit((target / 100f).coerceIn(0f, 1f)); true } else disabled()
                }
                .then(if (!enabled) Modifier else Modifier
                    .pointerInput(Unit) {
                        val pad = 14.dp.toPx()
                        detectTapGestures { pos -> commit(((pos.x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)) }
                    }
                    .pointerInput(Unit) {
                        val pad = 14.dp.toPx()
                        var last = 0f
                        fun at(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
                        detectHorizontalDragGestures(
                            onDragStart = { last = at(it.x); drag(last) },
                            onDragEnd = { commit(last) },
                            onDragCancel = { commit(last) },
                        ) { change, _ -> change.consume(); last = at(change.position.x); drag(last) }
                    }),
        ) {
            val pad = 14.dp.toPx()
            val y = size.height / 2f
            val h = 6.dp.toPx()
            val x = pad + (size.width - 2 * pad) * value.coerceIn(0f, 1f)
            drawRoundRect(track, Offset(pad, y - h / 2), Size(size.width - 2 * pad, h), CornerRadius(h / 2))
            drawRoundRect(accent, Offset(pad, y - h / 2), Size(x - pad, h), CornerRadius(h / 2))
            val thumb = Size(28.dp.toPx(), 20.dp.toPx())
            val topLeft = Offset(x - thumb.width / 2, y - thumb.height / 2)
            drawRoundRect(Color.Black.copy(alpha = .12f), topLeft + Offset(0f, 1.5.dp.toPx()), thumb, CornerRadius(thumb.height / 2))
            drawRoundRect(Color.White, topLeft, thumb, CornerRadius(thumb.height / 2))
            drawRoundRect(edge, topLeft, thumb, CornerRadius(thumb.height / 2), style = Stroke(1.dp.toPx()))
        }
    }
}

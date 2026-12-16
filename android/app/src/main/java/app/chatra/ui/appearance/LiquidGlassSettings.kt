package app.chatra.ui.appearance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.component.ChatraSwitch
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.LocalReduceTransparency
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.glass.LiquidGlass
import app.chatra.core.designsystem.glass.LocalLiquidGlass
import app.chatra.core.designsystem.glass.backdropSource
import app.chatra.core.designsystem.glass.liquidGlassSupported
import app.chatra.core.designsystem.glass.rememberBackdrop
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.LocalAppearanceTokens
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.designsystem.theme.cssBorder
import app.chatra.core.model.LiquidGlassPrefs
import app.chatra.ui.common.GlassGroup
import app.chatra.ui.common.GlassRow
import app.chatra.ui.common.drawTopLine
import kotlin.math.roundToInt

/**
 * Karta testowego „Liquid Glass”: przełącznik, podgląd z przesuwaną soczewką nad wzorem i suwaki.
 * Suwak zmienia podgląd na bieżąco, a całą aplikację dopiero po puszczeniu (jeden zapis zamiast
 * zapisu i przebudowy wszystkich paneli w każdej klatce przeciągania).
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
                LiquidGlassPreview(draft.toGlass())
                BasicText(
                    "Przesuń soczewkę po wzorze. Dotknij tła, by przełączyć na szachownicę lub tapetę.",
                    style = chatraText(13f, lineHeight = 17f, color = ChatraColors.TextSecondary),
                )
            }
            GlassSlider("Krycie szkła", draft.opacity, true, { draft = draft.copy(opacity = it) }) { v -> onChange { it.copy(opacity = v) } }
            GlassSlider("Załamanie światła", draft.refraction, !draft.simple, { draft = draft.copy(refraction = it) }) { v -> onChange { it.copy(refraction = v) } }
            GlassSlider("Rozmycie szkła", draft.blur, true, { draft = draft.copy(blur = it) }) { v -> onChange { it.copy(blur = v) } }
            GlassSlider("Rozszczepienie barw", draft.dispersion, !draft.simple, { draft = draft.copy(dispersion = it) }) { v -> onChange { it.copy(dispersion = v) } }
            Box(Modifier.fillMaxWidth().drawTopLine(ChatraColors.Ink06).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                val pill = RoundedCornerShape(22.dp)
                Box(
                    Modifier.heightIn(min = 44.dp).clip(pill).background(Color(0xFF1B1F2A))
                        .semantics { role = Role.Button }.pressable({ onChange { it.resetSliders() } })
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) { BasicText("Przywróć ustawienia szkła", style = chatraText(15f, 600, color = Color.White)) }
            }
            GlassRow(
                "Proste szkło", ChatraIcons.Sliders, Color(0xFF5B6275), summary = "Bez załamania światła i rozszczepienia barw",
                trailing = { ChatraSwitch(draft.simple, { on -> onChange { it.copy(simple = on) } }, "Proste szkło") },
            )
        }
    }
}

private fun LiquidGlassPrefs.toGlass() = LiquidGlass(opacity, refraction, blur, dispersion, simple)

private val Patterns = listOf("paski", "szachownica", "tapeta")

/** Wzór pod soczewką: paski, szachownica albo kolorowa tapeta; soczewkę można przeciągać. */
@Composable
private fun LiquidGlassPreview(glass: LiquidGlass) {
    val backdrop = rememberBackdrop()
    var pattern by rememberSaveable { mutableIntStateOf(0) }
    var lens by remember { mutableStateOf(Offset.Unspecified) }
    val shape = RoundedCornerShape(22.dp)
    val lensWidth = 168.dp
    val lensHeight = 84.dp
    BoxWithConstraints(Modifier.fillMaxWidth().height(184.dp).clip(shape).border(cssBorder(), ChatraColors.ink(.1f), shape)) {
        val density = LocalDensity.current
        val maxX = with(density) { (maxWidth - lensWidth).toPx() }.coerceAtLeast(0f)
        val maxY = with(density) { (maxHeight - lensHeight).toPx() }.coerceAtLeast(0f)
        val position = if (lens.isSpecified) Offset(lens.x.coerceIn(0f, maxX), lens.y.coerceIn(0f, maxY)) else Offset(maxX / 2f, maxY / 2f)
        val current by rememberUpdatedState(position)
        Canvas(
            Modifier.fillMaxSize().backdropSource(backdrop)
                .semantics {
                    role = Role.Button
                    contentDescription = "Wzór pod szkłem: ${Patterns[pattern]}"
                    onClick("Zmień wzór") { pattern = (pattern + 1) % Patterns.size; true }
                }
                .pointerInput(Unit) { detectTapGestures { pattern = (pattern + 1) % Patterns.size } },
        ) {
            when (pattern) {
                0 -> drawStripes()
                1 -> drawChecker()
                else -> drawWallpaper()
            }
        }
        CompositionLocalProvider(LocalLiquidGlass provides glass) {
            GlassSurface(
                GlassStyles.Control, RoundedCornerShape(42.dp),
                Modifier.offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }.size(lensWidth, lensHeight)
                    .semantics { contentDescription = "Soczewka szkła. Przeciągnij, by przesunąć." }
                    .pointerInput(maxX, maxY) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            val next = current + drag
                            lens = Offset(next.x.coerceIn(0f, maxX), next.y.coerceIn(0f, maxY))
                        }
                    },
                shadows = listOf(Shadows.Control),
                backdrop = backdrop,
            )
        }
    }
}

private fun DrawScope.drawStripes() {
    val stripe = 14.dp.toPx()
    drawRect(Color.White)
    var x = 0f
    while (x < size.width) {
        drawRect(Color(0xFF1B1F2A), Offset(x, 0f), Size(stripe, size.height))
        x += stripe * 2
    }
}

private fun DrawScope.drawChecker() {
    val cell = 20.dp.toPx()
    drawRect(Color.White)
    var row = 0
    var y = 0f
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(Color(0xFF2F7BEA), Offset(x, y), Size(cell, cell))
            x += cell * 2
        }
        y += cell
        row++
    }
}

private fun DrawScope.drawWallpaper() {
    drawRect(Brush.linearGradient(listOf(Color(0xFF9CC3FF), Color(0xFFFFC2AE)), Offset.Zero, Offset(size.width, size.height)))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFE0457B), Color.Transparent), Offset(size.width * .2f, size.height * .3f), size.minDimension * .5f), size.minDimension * .5f, Offset(size.width * .2f, size.height * .3f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF5B3FD9), Color.Transparent), Offset(size.width * .75f, size.height * .75f), size.minDimension * .55f), size.minDimension * .55f, Offset(size.width * .75f, size.height * .75f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD25A), Color.Transparent), Offset(size.width * .85f, size.height * .15f), size.minDimension * .35f), size.minDimension * .35f, Offset(size.width * .85f, size.height * .15f))
    val line = 3.dp.toPx()
    for (i in 1..5) {
        val y = size.height * i / 6f
        drawLine(Color.White.copy(alpha = .7f), Offset(size.width * .08f, y), Offset(size.width * (.5f + .08f * i), y), line)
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

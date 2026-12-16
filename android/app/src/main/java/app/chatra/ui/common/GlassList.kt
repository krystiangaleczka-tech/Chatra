package app.chatra.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chatra.core.designsystem.component.GlassStyles
import app.chatra.core.designsystem.component.GlassSurface
import app.chatra.core.designsystem.component.SectionLabel
import app.chatra.core.designsystem.component.Shadows
import app.chatra.core.designsystem.component.pressable
import app.chatra.core.designsystem.icon.ChatraIcon
import app.chatra.core.designsystem.icon.ChatraIcons
import app.chatra.core.designsystem.icon.Icon
import app.chatra.core.designsystem.theme.ChatraColors
import app.chatra.core.designsystem.theme.chatraText
import app.chatra.core.designsystem.theme.cssBorder

/** Szklana karta grupy opcji; ten sam materiał co karty Ustawień. */
@Composable
fun GlassGroup(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val card = GlassStyles.Card.copy(from = ChatraColors.white(.82f), to = ChatraColors.white(.58f), border = ChatraColors.white(.9f))
    GlassSurface(card, RoundedCornerShape(24.dp), modifier.fillMaxWidth(), shadows = listOf(Shadows.Card)) {
        Column(Modifier.padding(cssBorder())) {
            if (title != null) SectionLabel(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp))
            content()
        }
    }
}

/**
 * Wiersz opcji: kolorowy kafelek z ikoną, tytuł, opcjonalny opis i strzałka albo własna kontrolka
 * po prawej. [destructive] rysuje tytuł kolorem błędu (blokada, kosz).
 */
@Composable
fun GlassRow(
    title: String,
    icon: ChatraIcon,
    tint: Color,
    summary: String? = null,
    first: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (!first) Modifier.drawTopLine(ChatraColors.Ink06) else Modifier)
            .then(if (onClick != null) Modifier.semantics(mergeDescendants = true) { role = Role.Button; if (!enabled) disabled() }.pressable(onClick, enabled) else Modifier)
            .padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)
            .then(if (enabled) Modifier else Modifier.alpha(.45f)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(tint), contentAlignment = Alignment.Center) {
            Icon(icon, 18.dp, Color.White, 1.9f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BasicText(title, style = chatraText(16f, color = if (destructive) ChatraColors.ErrorText else ChatraColors.TextPrimary))
            if (summary != null) BasicText(summary, style = chatraText(13f, lineHeight = 17f, color = ChatraColors.TextSecondary))
        }
        when {
            trailing != null -> trailing()
            onClick != null && !destructive -> Icon(ChatraIcons.ChevronRight, 16.dp, ChatraColors.TextSecondary)
        }
    }
}

/** Kafelek szybkiej akcji pod nagłówkiem (zadzwoń, szukaj, wycisz): ikona nad krótką etykietą. */
@Composable
fun GlassQuickAction(label: String, icon: ChatraIcon, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    GlassSurface(
        GlassStyles.Control, RoundedCornerShape(20.dp),
        modifier.heightIn(min = 68.dp)
            .semantics(mergeDescendants = true) { role = Role.Button; if (!enabled) disabled() }
            .pressable(onClick, enabled),
        shadows = listOf(Shadows.Control),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 10.dp).then(if (enabled) Modifier else Modifier.alpha(.4f)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, 22.dp, ChatraColors.Accent, 2f)
            BasicText(label, style = chatraText(13f, 600, color = ChatraColors.Accent).copy(textAlign = TextAlign.Center))
        }
    }
}

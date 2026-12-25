package app.nexusvpn.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A soft coloured halo around a rounded shape. Drawn with layered strokes, so it works on every Android version. */
fun Modifier.glow(color: Color, corner: Dp, spread: Dp = 10.dp, alpha: Float = 0.35f): Modifier = drawBehind {
    val steps = 8
    val max = spread.toPx()
    for (i in 1..steps) {
        val grow = max * i / steps
        val r = corner.toPx() + grow
        drawRoundRect(
            color = color.copy(alpha = alpha * (1f - i / (steps + 1f)) / 3f),
            topLeft = Offset(-grow, -grow),
            size = Size(size.width + grow * 2, size.height + grow * 2),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = max / steps * 1.6f),
        )
    }
}

/** Deep indigo card with a thin luminous border. [highlighted] gives it the violet to cyan selection ring. */
@Composable
fun NexusCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(18.dp),
    corner: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = Nexus.palette
    val shape = RoundedCornerShape(corner)
    val borderBrush = if (highlighted) {
        Brush.horizontalGradient(listOf(Color(0xFFB13CFF), Color(0xFF3D4BFF), Color(0xFF12C8FF)))
    } else if (tint != null) {
        Brush.verticalGradient(listOf(tint.copy(alpha = 0.6f), tint.copy(alpha = 0.15f)))
    } else {
        Brush.verticalGradient(listOf(p.glassBorderTop, p.glassBorderBottom))
    }
    val fill = Brush.linearGradient(listOf(tint?.copy(alpha = 0.16f) ?: p.glassStrong, p.glass, p.glass, p.glassStrong))
    var m = modifier
    if (highlighted) m = m.glow(Color(0xFF3D5BFF), corner, 10.dp, 0.55f)
    m = m.clip(shape).background(fill, shape).border(if (highlighted) 2.dp else 1.dp, borderBrush, shape)
    if (onClick != null) m = m.clickable(role = Role.Button, onClick = onClick)
    Column(m.padding(padding), content = content)
}

/** Primary action: cyan to violet gradient pill with a halo and a gentle press animation. */
@Composable
fun NexusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
) {
    val p = Nexus.palette
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(120), label = "buttonScale")
    val shape = RoundedCornerShape(29.dp)
    val fill: Brush = if (enabled) {
        Brush.horizontalGradient(listOf(Color(0xFF0C8CFF), Color(0xFF1F16E8), Color(0xFF6A12F5)))
    } else {
        SolidColor(p.glassStrong)
    }
    var m = modifier.heightIn(min = 56.dp).graphicsLayer { scaleX = scale; scaleY = scale }
    if (enabled) m = m.glow(Color(0xFF3A2BFF), 29.dp, 10.dp, 0.6f)
    Row(
        m
            .clip(shape)
            .background(fill, shape)
            .border(1.dp, Color(0xFF8FA0FF).copy(alpha = if (enabled) 0.55f else 0.15f), shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content = if (enabled) Color.White else p.textTertiary
        if (icon != null) NexusIcon(icon, tint = content, iconSize = 22.dp, strokeWidth = 2f)
        Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Secondary action: dark indigo pill with a hairline border. */
@Composable
fun NexusGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
) {
    val p = Nexus.palette
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(120), label = "ghostScale")
    val shape = RoundedCornerShape(24.dp)
    val content = if (enabled) p.textPrimary else p.textTertiary
    Row(
        modifier
            .heightIn(min = 48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(p.glassStrong.copy(alpha = 0.6f), shape)
            .border(BorderStroke(1.dp, if (enabled) p.border else p.track), shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) NexusIcon(icon, tint = if (enabled) p.accentSoft else p.textTertiary, iconSize = 20.dp, strokeWidth = 2f)
        Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Violet pill switch with a white knob. */
@Composable
fun NexusSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    val knob by animateDpAsState(if (checked) 29.dp else 3.dp, tween(200), label = "knob")
    val start by animateColorAsState(if (checked) Color(0xFF3B12E8) else p.track, tween(200), label = "swStart")
    val end by animateColorAsState(if (checked) Color(0xFF7A2BFF) else p.track, tween(200), label = "swEnd")
    var m = modifier.size(width = 60.dp, height = 34.dp)
    if (checked) m = m.glow(Color(0xFF6A2BFF), 17.dp, 7.dp, 0.55f)
    Box(
        m
            .clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(start, end)), CircleShape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 3.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else p.textSecondary),
        )
    }
}

/** Row of choices inside one rounded container; the selected one is a glowing violet pill. */
@Composable
fun SegmentedTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<String> = emptyList(),
) {
    val p = Nexus.palette
    val outer = RoundedCornerShape(24.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(outer)
            .background(p.glass, outer)
            .border(1.dp, p.glassBorderBottom, outer)
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(20.dp)
            var m = Modifier.weight(1f).heightIn(min = 48.dp)
            if (on) m = m.glow(Color(0xFF5A2BFF), 20.dp, 6.dp, 0.6f)
            m = m.clip(shape)
            if (on) {
                m = m.background(Brush.verticalGradient(listOf(Color(0xFF4F18E8), Color(0xFF2A0FB8))), shape)
                    .border(1.dp, Color(0xFFA98BFF).copy(alpha = 0.7f), shape)
            }
            Row(
                m.selectable(selected = on, role = Role.Tab) { onSelect(i) },
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icons.getOrNull(i)?.let { NexusIcon(it, tint = p.textPrimary, iconSize = 20.dp) }
                Text(label, style = MaterialTheme.typography.labelLarge, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Round badge with a tinted halo behind an icon. */
@Composable
fun IconBadge(icon: String, color: Color, modifier: Modifier = Modifier, size: Dp = 48.dp, filled: Boolean = false) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(color.copy(alpha = 0.34f), color.copy(alpha = 0.10f))), CircleShape)
            .border(1.dp, color.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        NexusIcon(icon, tint = lerp(color, Color.White, 0.35f), iconSize = size * 0.54f, strokeWidth = 2f, filled = filled)
    }
}

@Composable
fun NexusIconButton(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Nexus.palette.textSecondary,
    filled: Boolean = false,
    description: String? = null,
) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        NexusIcon(icon, tint = tint, iconSize = 20.dp, filled = filled)
    }
}

/** Small status chip: coloured dot and label. */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    val animated by animateColorAsState(color, tween(400), label = "pillColor")
    Row(
        modifier
            .clip(CircleShape)
            .background(animated.copy(alpha = 0.14f), CircleShape)
            .border(1.dp, animated.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(animated))
        Text(text, style = MaterialTheme.typography.labelMedium, color = animated, maxLines = 1)
    }
}

/** Four-step signal meter. [level] runs from 0 (no data) to 4 (excellent). */
@Composable
fun SignalBars(level: Int, color: Color, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        val heights = listOf(7.dp, 11.dp, 15.dp, 19.dp)
        for (i in 0 until 4) {
            val c by animateColorAsState(if (i < level) color else p.track, tween(400), label = "bar$i")
            Box(Modifier.size(width = 4.dp, height = heights[i]).clip(RoundedCornerShape(2.dp)).background(c))
        }
    }
}

/** Horizontal meter that animates to [fraction] (0..1). */
@Composable
fun NexusMeter(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700), label = "meter")
    Box(modifier.height(8.dp).clip(CircleShape).background(p.track)) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(f)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.65f), color))),
        )
    }
}

@Composable
fun NexusRadio(selected: Boolean, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    val ring by animateColorAsState(if (selected) p.accentSoft else p.border, tween(200), label = "radioRing")
    val dot by animateFloatAsState(if (selected) 1f else 0f, tween(200), label = "radioDot")
    Box(modifier.size(22.dp).border(2.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(10.dp)
                .graphicsLayer { scaleX = dot; scaleY = dot; alpha = dot }
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(p.accent, p.accentEnd))),
        )
    }
}

/** Icon in a soft tinted badge, followed by a title. Used at the top of cards. */
@Composable
fun CardHeader(icon: String, title: String, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { NexusIcon(icon, tint = p.accentSoft, iconSize = 20.dp) }
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Nexus.palette.textSecondary)
        }
    }
}

@Composable
fun nexusTextFieldColors(): TextFieldColors {
    val p = Nexus.palette
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.textPrimary,
        unfocusedTextColor = p.textPrimary,
        focusedBorderColor = p.accentSoft,
        unfocusedBorderColor = p.border,
        errorBorderColor = p.danger,
        focusedLabelColor = p.accentSoft,
        unfocusedLabelColor = p.textSecondary,
        cursorColor = p.accentSoft,
    )
}

@Composable
fun nexusSwitchColors(): SwitchColors {
    val p = Nexus.palette
    return SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = p.accent,
        checkedBorderColor = p.accent,
        uncheckedThumbColor = p.textSecondary,
        uncheckedTrackColor = p.track,
        uncheckedBorderColor = p.border,
    )
}

@Composable
fun nexusCheckboxColors(): CheckboxColors {
    val p = Nexus.palette
    return CheckboxDefaults.colors(
        checkedColor = p.accent,
        uncheckedColor = p.border,
        checkmarkColor = Color.White,
    )
}

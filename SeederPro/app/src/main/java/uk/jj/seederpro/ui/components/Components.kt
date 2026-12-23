// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.ui.theme.Brand
import uk.jj.seederpro.ui.theme.extra
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(18.dp), accent: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val e = extra
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(e.cardTop, e.cardBottom)))
            .border(BorderStroke(1.dp, if (accent != null) accent.copy(alpha = 0.45f) else e.stroke), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    CenterAlignedTopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        actions = actions,
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = extra.muted, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, pulse: Boolean = false) {
    val alpha = if (pulse) {
        val t = rememberInfiniteTransition(label = "pulse")
        t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a").value
    } else 1f
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

@Composable
fun statusColor(s: SubStatus): Color = when (s) {
    SubStatus.QUEUED -> extra.muted
    SubStatus.PUBLISHING -> extra.info
    SubStatus.NEEDS_ATTENTION -> extra.warn
    SubStatus.PENDING_MODERATION -> MaterialTheme.colorScheme.secondary
    SubStatus.PUBLISHED -> extra.good
    SubStatus.FAILED -> extra.bad
}

@Composable
fun StatusPill(s: SubStatus) = Pill(s.label, statusColor(s), pulse = s == SubStatus.PUBLISHING)

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = color, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = extra.muted, maxLines = 1)
    }
}

/** Smooth animated area graph of recent upload speed. */
@Composable
fun SparkGraph(values: List<Float>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val maxV = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val animMax by animateFloatAsState(maxV, tween(600), label = "max")
    Canvas(modifier) {
        val w = size.width; val h = size.height
        for (i in 1..3) drawLine(color.copy(alpha = 0.07f), Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1.dp.toPx())
        if (values.size < 2) {
            drawLine(color.copy(alpha = 0.35f), Offset(0f, h - 1), Offset(w, h - 1), 2.dp.toPx(), StrokeCap.Round)
            return@Canvas
        }
        val n = 90
        val pts = values.takeLast(n)
        val step = w / (n - 1)
        val startX = w - step * (pts.size - 1)
        val path = Path(); val fill = Path()
        pts.forEachIndexed { i, v ->
            val x = startX + i * step; val y = h - (v / animMax) * (h * 0.88f) - 2
            if (i == 0) { path.moveTo(x, y); fill.moveTo(x, h); fill.lineTo(x, y) }
            else {
                val px = startX + (i - 1) * step; val py = h - (pts[i - 1] / animMax) * (h * 0.88f) - 2
                val cx = (px + x) / 2
                path.cubicTo(cx, py, cx, y, x, y); fill.cubicTo(cx, py, cx, y, x, y)
            }
        }
        fill.lineTo(w, h); fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0f))))
        drawPath(path, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
        val lx = w; val ly = h - (pts.last() / animMax) * (h * 0.88f) - 2
        drawCircle(color.copy(alpha = 0.25f), 7.dp.toPx(), Offset(lx - 3, ly))
        drawCircle(color, 3.dp.toPx(), Offset(lx - 3, ly))
    }
}

/** Every piece of the torrent; pieces just sent to someone glow and fade. */
@Composable
fun PieceMap(numPieces: Int, served: Map<Int, Long>, modifier: Modifier = Modifier, now: Long) {
    val base = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val count = numPieces.coerceAtLeast(1)
        val cells = min(count, 512)
        val per = count.toFloat() / cells
        val cols = 32
        val rows = (cells + cols - 1) / cols
        val gap = 2.dp.toPx()
        val cw = (size.width - gap * (cols - 1)) / cols
        val ch = min(cw, (size.height - gap * (rows - 1)) / rows.coerceAtLeast(1))
        for (c in 0 until cells) {
            val from = (c * per).toInt(); val to = ((c + 1) * per).toInt().coerceAtLeast(from + 1)
            var heat = 0f
            for (p in from until to) served[p]?.let { heat = maxOf(heat, 1f - ((now - it) / 8000f).coerceIn(0f, 1f)) }
            val x = (c % cols) * (cw + gap); val y = (c / cols) * (ch + gap)
            drawRoundRect(dim, Offset(x, y), Size(cw, ch), CornerRadius(2.dp.toPx()))
            drawRoundRect(base.copy(alpha = 0.22f + 0.78f * heat), Offset(x, y), Size(cw, ch), CornerRadius(2.dp.toPx()))
            if (heat > 0.5f) drawRoundRect(base.copy(alpha = (heat - 0.5f)), Offset(x - 1, y - 1), Size(cw + 2, ch + 2), CornerRadius(3.dp.toPx()), style = Stroke(1.dp.toPx()))
        }
    }
}

fun DrawScope.hexagon(center: Offset, r: Float): Path = Path().apply {
    for (i in 0..5) {
        val a = Math.toRadians((60.0 * i) - 90.0)
        val p = Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat())
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}

val PieceColors = listOf(Color(0xFF2EE6A6), Color(0xFF1FBF8A), Color(0xFF5AF0C0), Color(0xFF7C8CFF), Color(0xFF5B6CF0), Color(0xFF9AA6FF))

/** The mark's own colours: gold for Pro. */
val MarkColors = listOf(Color(0xFFF6CB52), Color(0xFFDDAE36), Color(0xFFFFE08A), Color(0xFFC4952A), Color(0xFFB98C22), Color(0xFFEBBD45))

/** Small gold tag beside the name. */
@Composable
fun ProTag(modifier: Modifier = Modifier) = Text("PRO", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFF141416),
    modifier = modifier.clip(RoundedCornerShape(6.dp)).background(Brush.linearGradient(listOf(Color(0xFFFFE08A), Color(0xFFDDAE36)))).padding(horizontal = 6.dp, vertical = 1.dp))

/** The Seeder Pro mark: six pieces forming a hexagon around a seed. */
@Composable
fun HexMark(modifier: Modifier = Modifier, spin: Boolean = false) {
    val rot = if (spin) rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "r").value else 0f
    Canvas(modifier.rotate(rot)) { drawHexMark(center, size.minDimension / 2f, 1f, 1f) }
}

fun DrawScope.drawHexMark(c: Offset, r: Float, assemble: Float, core: Float, ink: Color = Brand.Ink) {
    for (i in 0..5) {
        val a1 = Math.toRadians(60.0 * i - 90); val a2 = Math.toRadians(60.0 * (i + 1) - 90)
        val mid = Math.toRadians(60.0 * i - 60)
        val off = (1f - assemble) * r * 0.9f
        val dx = (cos(mid) * off).toFloat(); val dy = (sin(mid) * off).toFloat()
        val p = Path().apply {
            moveTo(c.x + dx, c.y + dy)
            lineTo(c.x + dx + r * cos(a1).toFloat(), c.y + dy + r * sin(a1).toFloat())
            lineTo(c.x + dx + r * cos(a2).toFloat(), c.y + dy + r * sin(a2).toFloat()); close()
        }
        drawPath(p, MarkColors[i].copy(alpha = assemble.coerceIn(0.15f, 1f)))
    }
    if (core > 0f) {
        drawPath(hexagon(c, r * 0.31f * core), ink)
        drawPath(hexagon(c, r * 0.155f * core), Color.White)
    }
}

@Composable
fun EmptyState(title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val t = rememberInfiniteTransition(label = "empty")
    val float by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "f")
    Column(modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(120.dp)) {
                drawCircle(Brush.radialGradient(listOf(Brand.Seed.copy(alpha = 0.18f), Color.Transparent)), size.minDimension / 2)
            }
            HexMark(Modifier.size(64.dp).padding(top = (6 + float).dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = extra.muted, textAlign = TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            FilledTonalButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
fun Banner(text: String, kind: Int = 0, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val col = when (kind) { 2 -> extra.bad; 1 -> extra.warn; else -> extra.info }
    val icon: ImageVector = when (kind) { 2 -> Icons.Rounded.ErrorOutline; 1 -> Icons.Rounded.WarningAmber; else -> Icons.Rounded.Info }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(col.copy(alpha = 0.12f))
            .border(1.dp, col.copy(alpha = 0.3f), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = col, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            Text(action, style = MaterialTheme.typography.labelLarge, color = col, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onAction).padding(8.dp))
        }
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null, checked: Boolean? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .then(if (onClick == null) Modifier else if (checked != null) Modifier.toggleable(checked, role = androidx.compose.ui.semantics.Role.Switch) { onClick() } else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 6.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
        else if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = extra.muted)
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, icon: ImageVector? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    // the whole row is the switch, so it's one thing to tap and one thing for a screen reader to say
    SettingRow(title, subtitle, icon, onClick = if (enabled) ({ onChange(!checked) }) else null, checked = checked) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
    }
}

@Composable
fun Expandable(title: String, subtitle: String? = null, initially: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(initially) }
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "rot")
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open = !open }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            Icon(Icons.Rounded.ExpandMore, null, modifier = Modifier.rotate(rot), tint = extra.muted)
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(bottom = 8.dp), content = content)
        }
    }
}

@Composable
fun BigOption(title: String, text: String, icon: ImageVector, selected: Boolean, enabled: Boolean = true, badge: String? = null, onClick: () -> Unit) {
    val border by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else extra.stroke, label = "b")
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent, label = "bg")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(bg).border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 0.14f else 0.05f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else extra.muted)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) MaterialTheme.colorScheme.onSurface else extra.muted)
                if (badge != null) { Spacer(Modifier.width(8.dp)); Pill(badge, MaterialTheme.colorScheme.primary) }
            }
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
    }
}

@Composable
fun ProgressRing(progress: Float, modifier: Modifier = Modifier, stroke: Dp = 6.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(400), label = "p")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val s = stroke.toPx()
        drawArc(track, 0f, 360f, false, style = Stroke(s), topLeft = Offset(s / 2, s / 2), size = Size(size.width - s, size.height - s))
        drawArc(color, -90f, 360f * p, false, style = Stroke(s, cap = StrokeCap.Round), topLeft = Offset(s / 2, s / 2), size = Size(size.width - s, size.height - s))
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    androidx.compose.material3.Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
    }
}

@Composable
fun Shimmer(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "sh")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(
        listOf(base, base.copy(alpha = 0.4f), base), start = Offset(x * 600f, 0f), end = Offset(x * 600f + 400f, 200f))))
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(extra.stroke))

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

@Composable
fun RowSpaced(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = content)

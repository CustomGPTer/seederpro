// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Hive
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.ui.components.HexMark
import uk.jj.seederpro.ui.theme.extra
import kotlin.math.roundToInt

/** The guided tour: a spotlight that walks new users round the main screen, one feature at a time. */
object Tour {
    data class Step(val target: String?, val icon: ImageVector, val title: String, val text: String)

    val steps = listOf(
        Step(null, Icons.Rounded.Hive, "Welcome to Seeder Pro",
            "Seeder Pro turns files on your phone into torrents, shares them, and helps you list them on torrent sites. This short tour shows you round. It takes about a minute."),
        Step("status", Icons.Rounded.Timeline, "Your seeding status",
            "This line always says what Seeder Pro is doing: Seeding, Paused by you, or Waiting (for Wi-Fi, your VPN and so on). Tap it for the activity log, which records every pause and the reason for it."),
        Step("control", Icons.Rounded.PauseCircle, "Pause and Resume",
            "One button for everything. The notification, home-screen widget and quick-settings tile always match it."),
        Step("speed", Icons.Rounded.Insights, "Live upload speed",
            "How fast your files are going out, how many people are connected, and which of the five speeds is in use, from Gentle to Ultra. When there are more torrents than your speed runs at once, they take turns, starting with those that have the fewest other copies."),
        Step("connection", Icons.Rounded.Router, "Can people reach you?",
            "Seeder Pro checks your connection and tells you in plain English whether other people can connect to your phone, and what to do if they can't."),
        Step("create", Icons.Rounded.AddCircle, "Make a torrent",
            "Pick a file, a folder, or a folder full of things to make many torrents at once. Your files are checked first for personal details, such as where a photo was taken, and can be cleaned in a private copy. New torrents don't say which app made them or when."),
        Step("tab_torrents", Icons.Rounded.Hive, "Your torrents",
            "Search, tag, sort and save views. Hold one to select several. Open a torrent to see whether it's safe to stop, set its own rules, or hand it over to your computer."),
        Step("tab_publish", Icons.Rounded.CloudUpload, "Publish your listing",
            "Write your listing once and preview it for each site. Seeder Pro publishes to the Internet Archive for you, opens other sites' upload pages ready filled in, and tells you if a listing disappears."),
        Step("tab_settings", Icons.Rounded.Settings, "Settings, security and Help",
            "Turn on the lock with a PIN or password, choose when and how hard to seed, set data limits, make an encrypted backup, and open the Help centre. You can replay this tour from there at any time."),
        Step(null, Icons.Rounded.TaskAlt, "You're ready",
            "That's the tour. Make your first torrent now, or look round at your own pace."),
    )

    /** -1 when the tour isn't showing. */
    var step by mutableIntStateOf(-1)
    val targets = mutableStateMapOf<String, Rect>()

    val running get() = step >= 0
    fun start() { step = 0 }
    fun finish() { step = -1; Store.settings { it.copy(tourDone = true) } }
}

/** Marks a part of the screen the tour can point at. */
fun Modifier.tourTarget(key: String): Modifier = onGloballyPositioned { Tour.targets[key] = it.boundsInRoot() }

@Composable
fun TourOverlay(reduceMotion: Boolean, onCreate: () -> Unit) {
    val i = Tour.step
    if (i < 0) return
    val step = Tour.steps[i]
    val density = LocalDensity.current
    val pad = with(density) { 8.dp.toPx() }
    val target = step.target?.let { Tour.targets[it] }?.takeIf { it.width > 0 && it.height > 0 }
    val primary = MaterialTheme.colorScheme.primary

    // Back ends the tour rather than leaving the app
    androidx.activity.compose.BackHandler { Tour.finish() }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            // the tour holds the screen: taps on the dimmed area do nothing
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        // with no target, the spotlight shrinks to a point in the middle and the card sits in the centre
        val edge = with(density) { 6.dp.toPx() }
        val r = target?.let { Rect((it.left - pad).coerceAtLeast(edge), (it.top - pad).coerceAtLeast(edge), (it.right + pad).coerceAtMost(w - edge), (it.bottom + pad).coerceAtMost(h - edge)) } ?: Rect(w / 2, h / 2, w / 2, h / 2)
        val spec = if (reduceMotion) snap() else spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
        val l by animateFloatAsState(r.left, spec, label = "l")
        val t by animateFloatAsState(r.top, spec, label = "t")
        val rr by animateFloatAsState(r.right, spec, label = "r")
        val b by animateFloatAsState(r.bottom, spec, label = "b")
        val dim by animateFloatAsState(if (target == null) 0.86f else 0.74f, tween(400), label = "dim")
        val pulse = if (reduceMotion) 0f else rememberInfiniteTransition(label = "pulse")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "p").value

        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            drawRect(Color(0xFF05080D).copy(alpha = dim))
            if (rr - l > 1f) {
                val radius = CornerRadius(22.dp.toPx())
                drawRoundRect(Color.Black, Offset(l, t), Size(rr - l, b - t), radius, blendMode = BlendMode.Clear)
                drawRoundRect(primary, Offset(l, t), Size(rr - l, b - t), radius, style = Stroke(2.dp.toPx()))
                if (pulse > 0f) {
                    val g = 10.dp.toPx() * pulse
                    drawRoundRect(primary.copy(alpha = 0.55f * (1f - pulse)), Offset(l - g, t - g), Size(rr - l + 2 * g, b - t + 2 * g), CornerRadius(22.dp.toPx() + g), style = Stroke(2.dp.toPx()))
                }
            }
        }

        // the card goes below the spotlight when there's room, otherwise above it, always fully on screen
        var cardH by remember { mutableIntStateOf(0) }
        val gap = with(density) { 16.dp.toPx() }
        val margin = with(density) { 36.dp.toPx() }
        val y: Float? = target?.let {
            val roomBelow = h - b - gap - margin
            val want = if (roomBelow >= cardH || roomBelow >= t - gap - margin) b + gap else t - gap - cardH
            want.coerceIn(margin, (h - cardH - margin).coerceAtLeast(margin))
        }
        Box(Modifier.fillMaxSize().padding(horizontal = 18.dp), contentAlignment = if (y == null) Alignment.Center else Alignment.TopCenter) {
            val mod = Modifier.onSizeChanged { cardH = it.height }
                .then(if (y != null) Modifier.offset { IntOffset(0, y.roundToInt()) } else Modifier)
            TourCard(i, step, mod, reduceMotion, onCreate)
        }
    }
}

@Composable
private fun TourCard(i: Int, step: Tour.Step, modifier: Modifier, reduceMotion: Boolean, onCreate: () -> Unit) {
    val last = i == Tour.steps.lastIndex
    val first = i == 0
    val e = extra
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.verticalGradient(listOf(e.cardTop, e.cardBottom)))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(26.dp))
            .padding(20.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        // progress
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tour.steps.indices.forEach { k ->
                    val on by animateFloatAsState(if (k <= i) 1f else 0f, tween(if (reduceMotion) 0 else 300), label = "seg")
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(
                        androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.primary, on)))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text("${i + 1} of ${Tour.steps.size}", style = MaterialTheme.typography.labelMedium, color = e.muted)
        }
        Spacer(Modifier.height(16.dp))
        AnimatedContent(
            i, label = "tour",
            transitionSpec = {
                if (reduceMotion) fadeIn(tween(0)).togetherWith(fadeOut(tween(0)))
                else (slideInHorizontally(tween(320)) { if (targetState > initialState) it / 4 else -it / 4 } + fadeIn(tween(320)))
                    .togetherWith(slideOutHorizontally(tween(220)) { if (targetState > initialState) -it / 4 else it / 4 } + fadeOut(tween(220)))
            },
        ) { k ->
            val s = Tour.steps[k]
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (k == 0) HexMark(Modifier.size(44.dp))
                    else Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(s.icon, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(s.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                }
                Spacer(Modifier.height(10.dp))
                Text(s.text, style = MaterialTheme.typography.bodyMedium, color = e.muted)
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            when {
                last -> TextButton(onClick = { Tour.finish() }) { Text("Done") }
                else -> TextButton(onClick = { Tour.finish() }) { Text("Skip tour", color = e.muted) }
            }
            Spacer(Modifier.weight(1f))
            if (!first && !last) TextButton(onClick = { Tour.step = i - 1 }) { Text("Back") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = { if (last) { Tour.finish(); onCreate() } else Tour.step = i + 1 },
                shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(),
            ) {
                Text(when { first -> "Show me round"; last -> "Create a torrent"; else -> "Next" }, fontWeight = FontWeight.Bold)
            }
        }
    }
}

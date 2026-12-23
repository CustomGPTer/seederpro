// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.jj.seederpro.ui.components.MarkColors
import uk.jj.seederpro.ui.components.drawHexMark
import uk.jj.seederpro.ui.components.hexagon
import uk.jj.seederpro.ui.theme.Brand
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val Gold = Color(0xFFF6CB52)

/**
 * Opening screen, 2 seconds, tap to skip:
 * torrent pieces fly in and lock into the hexagon, the seed appears, then the mark pulses outwards like a signal.
 */
@Composable
fun SplashScreen(reduceMotion: Boolean, onDone: () -> Unit) {
    val assemble = remember { Animatable(0f) }
    val core = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    val spark = remember { List(26) { Triple(Random.nextFloat() * 360f, 0.35f + Random.nextFloat() * 0.65f, Random.nextInt(6)) } }
    val ease = CubicBezierEasing(0.2f, 0.9f, 0.1f, 1f)

    LaunchedEffect(Unit) {
        if (reduceMotion) { assemble.snapTo(1f); core.snapTo(1f); word.snapTo(1f); kotlinx.coroutines.delay(700); onDone(); return@LaunchedEffect }
        launch { assemble.animateTo(1f, tween(820, easing = ease)) }
        kotlinx.coroutines.delay(620)
        launch { core.animateTo(1f, tween(380, easing = ease)) }
        kotlinx.coroutines.delay(260)
        launch { word.animateTo(1f, tween(520, easing = ease)) }
        launch { pulse.animateTo(1f, tween(900, easing = LinearEasing)) }
        kotlinx.coroutines.delay(860)
        exit.animateTo(1f, tween(260))
        onDone()
    }

    Box(
        Modifier.fillMaxSize().background(Brand.Ink)
            .clickable(remember { MutableInteractionSource() }, indication = null) { onDone() }
            .graphicsLayer { alpha = 1f - exit.value; scaleX = 1f + exit.value * 0.06f; scaleY = 1f + exit.value * 0.06f },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height * 0.44f)
            val r = size.minDimension * 0.17f
            // soft backdrop glow
            drawCircle(Brush.radialGradient(listOf(Gold.copy(alpha = 0.20f * assemble.value), Color.Transparent), c, r * 3.2f), r * 3.2f, c)
            // incoming sparks (small pieces streaming towards the centre)
            val a = assemble.value
            spark.forEach { (ang, dist, col) ->
                val d = (1f - a) * size.maxDimension * 0.6f * dist + r * 1.05f
                val rad = Math.toRadians(ang.toDouble())
                val p = Offset(c.x + (cos(rad) * d).toFloat(), c.y + (sin(rad) * d).toFloat())
                val alpha = (1f - a) * 0.9f
                if (alpha > 0.02f) rotate(ang + a * 180f, p) { drawPath(hexagon(p, 5.dp.toPx() * (0.6f + dist)), MarkColors[col].copy(alpha = alpha)) }
            }
            // signal rings
            val pv = pulse.value
            for (i in 0..1) {
                val t = (pv - i * 0.28f).coerceIn(0f, 1f)
                if (t > 0f) drawPath(hexagon(c, r * (1.05f + t * 1.9f)), Gold.copy(alpha = (1f - t) * 0.55f), style = Stroke((2.5f - t * 1.5f).dp.toPx()))
            }
            rotate((1f - a) * -90f, c) { drawHexMark(c, r * (0.6f + 0.4f * a), a, core.value) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 120.dp)
                .graphicsLayer { alpha = word.value; translationY = (1f - word.value) * 40f },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Seeder", style = TextStyle(color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp))
                Spacer(Modifier.size(10.dp)); uk.jj.seederpro.ui.components.ProTag()
            }
            Spacer(Modifier.height(6.dp))
            Text("Create. Seed. Share.", style = TextStyle(color = Color(0xFF8FA3BA), fontSize = 15.sp, letterSpacing = 2.sp))
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 34.dp).graphicsLayer { alpha = word.value * 0.7f }) {
            Text("Private by design", style = TextStyle(color = Color(0xFF5E7088), fontSize = 12.sp, letterSpacing = 1.sp))
        }
        Spacer(Modifier.size(0.dp))
    }
}

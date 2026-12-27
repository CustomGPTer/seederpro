// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.Job
import uk.jj.seederpro.engine.Maker
import uk.jj.seederpro.engine.Step
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.PrimaryButton
import uk.jj.seederpro.ui.components.drawHexMark
import uk.jj.seederpro.ui.theme.extra
import uk.jj.seederpro.engine.TorrentLinks

/** Torrents being made: one big ring for a single one, a list for several. The work carries on if this screen is left. */
@Composable
fun MakingScreen(nav: NavHostController, only: String?) {
    val jobs by Maker.jobs.collectAsState()
    val st by Store.state.collectAsState()
    val one = only?.let { id -> jobs.firstOrNull { it.id == id } }
    if (one != null) {
        val rec = one.result?.let { r -> st.torrents.firstOrNull { it.id == r } }
        Page(if (rec != null) "Ready" else "Making your torrent", nav) {
            if (rec == null) item { Ring(one, onCancel = { Maker.cancel(one.id) }, onBack = { Maker.forget(one.id); nav.popBackStack() }) }
            else item { Done(rec, one, nav) }
        }
        return
    }
    val over = jobs.count { it.over }
    Page("Making torrents", nav, actions = { if (over > 0) TextButton(onClick = { Maker.clear() }) { Text("Clear done") } }) {
        if (jobs.isEmpty()) item { EmptyState("Nothing is being made", "Torrents you create appear here while they're being made. You can leave Seeder Pro and they carry on.", action = "Create a torrent") { nav.navigate("create") { popUpTo("home") } } }
        else item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("$over of ${jobs.size} finished", style = MaterialTheme.typography.titleMedium); Text(if (over < jobs.size) "You can leave Seeder Pro. This carries on in the background." else "All finished.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                    if (over < jobs.size) TextButton(onClick = { Maker.cancelAll() }) { Text("Cancel all", color = extra.bad) }
                }
                Gap(10)
                LinearProgressIndicator(progress = { (over + (jobs.firstOrNull { !it.over && it.step != Step.WAITING }?.progress ?: 0f)) / jobs.size }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {})
            }
        }
        jobs.forEach { j ->
            item(key = j.id) {
                Card(onClick = j.result?.let { r -> { nav.navigate("torrent/$r") } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val (icon, tint) = when (j.step) { Step.DONE -> Icons.Rounded.CheckCircle to extra.good; Step.FAILED -> Icons.Rounded.ErrorOutline to extra.bad; Step.CANCELLED -> Icons.Rounded.Cancel to extra.muted; Step.WAITING -> Icons.Rounded.HourglassEmpty to extra.muted; else -> Icons.Rounded.Autorenew to extra.info }
                        Icon(icon, null, tint = tint); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(j.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(j.error ?: j.note ?: (j.step.label + if (!j.over && j.step != Step.WAITING) " ${(j.progress * 100).toInt()}%" else ""), style = MaterialTheme.typography.bodySmall, color = if (j.error != null) extra.bad else extra.muted)
                        }
                        if (!j.over) IconButton(onClick = { Maker.cancel(j.id) }) { Icon(Icons.Rounded.Close, "Cancel ${j.name}", tint = extra.muted) }
                    }
                    if (!j.over && j.step != Step.WAITING) { Gap(8); LinearProgressIndicator(progress = { j.progress }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {}) }
                }
            }
        }
    }
}

@Composable
private fun Ring(j: Job, onCancel: () -> Unit, onBack: () -> Unit) {
    val p by animateFloatAsState(j.progress, tween(300), label = "p")
    val bad = j.step == Step.FAILED || j.step == Step.CANCELLED
    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
            val ring = MaterialTheme.colorScheme.primary; val track = MaterialTheme.colorScheme.surfaceContainerHighest; val red = extra.bad
            Canvas(Modifier.fillMaxSize()) {
                drawArc(track, 0f, 360f, false, style = Stroke(8.dp.toPx()))
                drawArc(if (bad) red else ring, -90f, 360f * p, false, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                drawHexMark(Offset(size.width / 2, size.height / 2), size.minDimension * 0.27f, 0.25f + 0.75f * p, if (p > 0.98f) 1f else 0f)
            }
        }
        Gap(20)
        if (!bad) {
            Text(j.step.label, style = MaterialTheme.typography.titleLarge); Gap(4)
            Text("${(p * 100).toInt()}%", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary); Gap(8)
            Text("Big files take a while because every piece is checked. You can leave this screen, or Seeder Pro, and it carries on.", style = MaterialTheme.typography.bodySmall, color = extra.muted, textAlign = TextAlign.Center)
            Gap(20); TextButton(onClick = onCancel) { Text("Cancel") }
        } else {
            Text(if (j.step == Step.CANCELLED) "Cancelled" else "That didn't work", style = MaterialTheme.typography.titleLarge); Gap(8)
            Text(j.error ?: "Nothing was saved.", style = MaterialTheme.typography.bodyMedium, color = extra.muted, textAlign = TextAlign.Center)
            Gap(20); FilledTonalButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun Done(r: TorrentRecord, j: Job, nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, tween(700)); if (j.listing) { Maker.forget(j.id); nav.navigate("listing/${r.id}") { popUpTo("home") } } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-bittorrent")) { uri ->
        if (uri != null) runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(Store.torrentBytes(r.id)!!) } }.onSuccess { scope.launch { snack.showSnackbar("Saved") } }.onFailure { scope.launch { snack.showSnackbar("Couldn't save the file.") } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(120.dp)) { Canvas(Modifier.fillMaxSize()) { drawHexMark(Offset(size.width / 2, size.height / 2), size.minDimension * 0.42f * (0.7f + 0.3f * pop.value), pop.value, pop.value) } }
            Text("Your torrent is ready", style = MaterialTheme.typography.headlineSmall)
            Text(if (r.seedHere) "Seeding from this phone now." else "Created only. Seed it on another device.", style = MaterialTheme.typography.bodyMedium, color = extra.muted)
        }
        j.note?.let { Banner(it, 0) }
        val shared = remember(r.magnet, r.privateTorrent) { TorrentLinks.shared(r) }
        Card {
            Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${Fmt.bytes(r.totalSize)} · ${r.fileCount} file${if (r.fileCount == 1) "" else "s"} · ${r.numPieces} pieces", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Gap(12)
            val bmp = remember(shared.link) { runCatching { qr(shared.link, 520) }.getOrNull() }
            if (bmp != null) Box(Modifier.fillMaxWidth(0.62f).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(10.dp)) { Image(bmp.asImageBitmap(), "QR code of the magnet link", Modifier.fillMaxWidth().aspectRatio(1f)) }
            Gap(12)
            Text(shared.link, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (shared.trimmed) { Gap(6); Text(TorrentLinks.KEY_NOTE, style = MaterialTheme.typography.bodySmall) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(onClick = { copy(ctx, "Magnet", shared.link); scope.launch { snack.showSnackbar("Magnet link copied") } }, Modifier.weight(1f)) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Copy") }
            FilledTonalButton(onClick = { save.launch("${r.name}.torrent") }, Modifier.weight(1f)) { Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save") }
            FilledTonalButton(onClick = { shareTorrent(ctx, r) }, Modifier.weight(1f)) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Share") }
        }
        if (!r.seedHere) OutlinedButton(onClick = { if (!openInTorrentApp(ctx, r)) scope.launch { snack.showSnackbar("No torrent app is installed.") } }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Open in a torrent app") }
        PrimaryButton("Create a listing", Modifier.fillMaxWidth(), icon = Icons.Rounded.CloudUpload) { Maker.forget(j.id); nav.navigate("listing/${r.id}") { popUpTo("home") } }
        TextButton(onClick = { Maker.forget(j.id); nav.navigate("torrent/${r.id}") { popUpTo("home") } }, Modifier.fillMaxWidth()) { Text("View torrent") }
    }
}

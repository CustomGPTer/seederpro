// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*











import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.jj.seederpro.data.Licence
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Copies
import uk.jj.seederpro.engine.Creation
import uk.jj.seederpro.engine.Handovers
import uk.jj.seederpro.engine.Safety
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.publish.Sites
import uk.jj.seederpro.service.Mode
import uk.jj.seederpro.service.SeedControl
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Expandable
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.PieceMap
import uk.jj.seederpro.ui.components.Pill
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.SettingRow
import uk.jj.seederpro.ui.components.SparkGraph
import uk.jj.seederpro.ui.components.Stat
import uk.jj.seederpro.ui.components.StatusPill
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.theme.extra
import uk.jj.seederpro.engine.TorrentLinks
import java.io.File

@Composable
fun TorrentDetailScreen(nav: NavHostController, id: String) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val t = st.torrents.firstOrNull { it.id == id }
    val live by TorrentEngine.live.collectAsState()
    val problems by TorrentEngine.problems.collectAsState()
    val status by SeedControl.status.collectAsState()
    val now = rememberNow(400)
    var showQr by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var licence by remember { mutableStateOf(false) }
    var handover by remember { mutableStateOf(false) }
    val held by TorrentEngine.held.collectAsState()
    val work by Copies.work.collectAsState()
    var peers by remember { mutableStateOf(emptyList<TorrentEngine.PeerRow>()) }
    LaunchedEffect(id) { while (true) { peers = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { TorrentEngine.peers(id) }; delay(2000) } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-bittorrent")) { uri ->
        if (uri != null && t != null) runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(Store.torrentBytes(t.id)!!) } }
            .onSuccess { scope.launch { snack.showSnackbar("Saved ${t.name}.torrent") } }
            .onFailure { scope.launch { snack.showSnackbar("Could not save the file.") } }
    }

    if (t == null) { Page("Torrent", nav) { item { EmptyState("This torrent was removed", "It is no longer in Seeder Pro.") } }; return }
    val l = live[id]
    // saved total plus what has been sent since it was last saved (counted once, file data only)
    val uploaded = t.uploadedBase + (l?.unsaved ?: 0)

    Page(t.name, nav) {
        item {
            Card(Modifier.shared("card-$id")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${Fmt.bytes(t.totalSize)} · ${t.fileCount} file${if (t.fileCount == 1) "" else "s"} · ${if (t.sealed) "Encrypted copy" else if (t.storageMode == StorageMode.COPY) "Private copy" else "Original files"}", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    val (lab, col) = torrentLabel(t, l, problems[id], status, held[id])
                    Pill(lab, col, pulse = lab == "Checking files")
                }
                Gap(16)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (t.state) {
                        SeedState.SEEDING -> {
                            FilledTonalButton(onClick = { Creation.pause(id); Store.logEvent("${t.name}: paused by you", 3) }) { Icon(Icons.Rounded.Pause, null); Spacer(Modifier.width(6.dp)); Text("Pause") }
                            OutlinedButton(onClick = { if (Safety.level(t, st.settings.safeCopies) == Safety.Level.ONLY_YOU || Safety.level(t, st.settings.safeCopies) == Safety.Level.UNKNOWN) confirmStop = true else Creation.stopSeeding(ctx, id) }) { Icon(Icons.Rounded.Stop, null); Spacer(Modifier.width(6.dp)); Text("Stop") }
                        }
                        else -> FilledTonalButton(onClick = { TorrentEngine.clearProblem(id); Creation.resume(ctx, id) }) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(if (t.state == SeedState.ELSEWHERE) "Seed on this phone" else "Resume") }
                    }
                }
            }
        }
        work[id]?.let { w -> item { Card { Text(if (w.sealing) "Encrypting the private copy" else "Decrypting the private copy", style = MaterialTheme.typography.titleSmall); Gap(8); LinearProgressIndicator(progress = { w.progress }, modifier = Modifier.fillMaxWidth()) } } }
        problems[id]?.let { msg ->
            item { Banner(msg, 2, action = "Check again") { TorrentEngine.clearProblem(id); Creation.resume(ctx, id) } }
            if (msg.startsWith(TorrentEngine.MISSING)) item { FilledTonalButton(onClick = { nav.navigate("finder/$id") }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.TravelExplore, null); Spacer(Modifier.width(8.dp)); Text("Find the moved files") } }
        }
        held[id]?.let { h -> if (t.state == SeedState.SEEDING) item { Banner(if (h.startsWith("Waiting")) "Waiting its turn. ${status.power.label} speed runs ${status.power.torrents} torrents at once, and those with the fewest other copies go first." else "Outside the times you set for this torrent.", 0) } }
        if (t.state == SeedState.SEEDING && t.seedHere) when (status.mode) {
            Mode.PAUSED -> item { Banner("All seeding is paused by you, so this torrent is not being sent.", 1, action = "Resume") { SeedControl.resume(ctx) } }
            Mode.OFF -> item { Banner("Seeder Pro is off, so this torrent is not being sent.", 1, action = "Start") { SeedControl.start(ctx) } }
            Mode.WAITING -> if (status.engineHeld) item { Banner("${status.title}. This torrent carries on by itself when that changes.", 1, action = "Details") { nav.navigate("home") { popUpTo("home") } } }
            else -> {}
        }
        if (t.stopNote.isNotEmpty() && t.state == SeedState.STOPPED) item { Banner("${t.stopNote} Tap Resume to seed it again.", 0) }

        item {
            Card(padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Upload", Fmt.rate(l?.uploadRate ?: 0), color = extra.good)
                    Stat("Shared", Fmt.bytes(uploaded))
                    Stat("Ratio", Fmt.ratio(uploaded, t.totalSize))
                }
                SparkGraph(l?.history ?: emptyList(), Modifier.fillMaxWidth().height(80.dp))
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Connected", (l?.peers ?: 0).toString())
                    Stat("Full copies", t.otherCopies.let { if (it < 0) "–" else it.toString() })
                    Stat("Downloading", (l?.swarmLeechers ?: -1).let { if (it < 0) "–" else it.toString() })
                }
            }
        }

        if (t.seedHere || t.otherCopies >= 0) item { SafetyCard(t, st.settings.safeCopies) }

        item {
            Card {
                Text("Pieces", style = MaterialTheme.typography.titleMedium)
                Text("${t.numPieces} pieces of ${Fmt.bytes(t.pieceLength.toLong())}. Pieces light up as you send them.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(12)
                val rows = ((minOf(t.numPieces, 512) + 31) / 32).coerceAtLeast(1)
                PieceMap(t.numPieces, l?.servedPieces ?: emptyMap(), Modifier.fillMaxWidth().aspectRatio(32f / rows), now)
            }
        }

        item { SectionTitle("Share") }
        item {
            Card {
                Text("Magnet link", style = MaterialTheme.typography.titleSmall)
                Gap(6)
                val shared = remember(t.magnet, t.privateTorrent) { TorrentLinks.shared(t) }
                Text(shared.link, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = extra.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (shared.trimmed) { Gap(6); Text(TorrentLinks.KEY_NOTE, style = MaterialTheme.typography.bodySmall) }
                Gap(12)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { copy(ctx, "Magnet link", shared.link); scope.launch { snack.showSnackbar("Magnet link copied") } }) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Copy") }
                    FilledTonalButton(onClick = { showQr = true }) { Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("QR") }
                    FilledTonalButton(onClick = { shareMagnet(ctx, t) }) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Share") }
                }
                Gap(8)
                SettingRow("Save .torrent file", "Choose where to keep a copy", Icons.Rounded.Download, onClick = { save.launch("${t.name}.torrent") })
                SettingRow("Share .torrent file", if (shared.trimmed) "Holds your private tracker key. Only send it to that tracker's site." else null, Icons.Rounded.Share, onClick = { shareTorrent(ctx, t) })
                if (t.proof) SettingRow("Share the release proof", "The signed file list, for people to check your files", Icons.Rounded.VerifiedUser, onClick = { shareProof(ctx, t) })
                SettingRow("Open in a torrent app", "Let another app seed or download it", Icons.Rounded.OpenInNew, onClick = {
                    if (!openInTorrentApp(ctx, t)) scope.launch { snack.showSnackbar("No torrent app is installed.") }
                })
            }
        }

        item { SectionTitle("Hand over to a computer") }
        item {
            val h = t.handover; val r = h?.let { x -> st.remotes.firstOrNull { it.id == x.remoteId } }
            Card(accent = if (h?.done == true) extra.good else null) {
                if (h == null || r == null) SettingRow("Let your computer take over", if (st.remotes.isEmpty()) "Add your computer first" else "It downloads from this phone, then seeds for you", Icons.Rounded.Computer, onClick = { if (st.remotes.isEmpty()) nav.navigate("computers") else handover = true })
                else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (h.done) "${r.name} has it all" else "${r.name} has ${(h.progress * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
                            Text(h.note.ifBlank { if (h.done) (if (t.state == SeedState.ELSEWHERE) "Seeding has moved there." else "You can stop seeding here.") else if (h.stopHere) "Seeding here stops by itself when it has everything." else "Keep seeding until it has everything." }, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        }
                        TextButton(onClick = { scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Handovers.check(ctx.applicationContext, id) } } }) { Text("Check") }
                    }
                    if (!h.done) { Gap(8); LinearProgressIndicator(progress = { h.progress }, modifier = Modifier.fillMaxWidth()) }
                    TextButton(onClick = { Store.editTorrent(id) { it.copy(handover = null) } }) { Text("Forget this handover", color = extra.muted) }
                }
            }
        }

        item { SectionTitle("About this torrent") }
        item {
            Card {
                SettingRow("Licence", if (t.licence == Licence.OTHER) t.licenceText.ifBlank { "Something else" } else t.licence.label, Icons.Rounded.Copyright, onClick = { licence = true })
                TagField(t.tags) { v -> Store.editTorrent(id) { it.copy(tags = v) } }
                Gap(6)
                Text(listOfNotNull(t.format.label, if (t.privateTorrent) "private" else "public", if (t.source.isNotBlank()) "source ${t.source}" else null, if (t.webSeeds.isNotEmpty()) "${t.webSeeds.size} web link${if (t.webSeeds.size == 1) "" else "s"}" else null, if (t.proof) "signed" else null).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (t.excluded.isNotEmpty() && t.comment.isNotBlank()) Text("Comment: ${t.comment}", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }

        item { SectionTitle("Listings") }
        item {
            val subs = st.submissions.filter { it.torrentId == id }
            Card(onClick = { nav.navigate("listing/$id") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CloudUpload, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (st.listings.any { it.torrentId == id }) "Edit listing and publish" else "Create a listing", style = MaterialTheme.typography.titleSmall)
                        Text(if (subs.isEmpty()) "Title, description, category and sites" else "${subs.size} site${if (subs.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
                subs.forEach { s ->
                    Gap(10)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Sites.byId(s.siteId)?.name ?: s.siteId, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        StatusPill(s.status)
                    }
                }
            }
        }

        item { SectionTitle("Seeding") }
        item {
            Card {
                SwitchRow("Super-seeding", "Best when you're the only seeder: each piece goes to a different person first, so the torrent spreads faster.", t.superSeed) { on ->
                    Store.editTorrent(id) { it.copy(superSeed = on) }; TorrentEngine.setSuperSeed(id, on)
                }
                SettingRow("Announce again", "Tell trackers and the DHT you're here now, and ask how many people have it", Icons.Rounded.Refresh, onClick = { TorrentEngine.reannounce(id); TorrentEngine.askSeeds(id); scope.launch { snack.showSnackbar("Announced") } })
                StopRules(t, st.settings.safeCopies)
            }
        }

        item { SectionTitle("Files") }
        item {
            Card {
                if (t.storageMode == StorageMode.ORIGINAL && t.contentPath.isNotEmpty()) { Text(t.contentPath, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = extra.muted); Gap(8) }
                Text(if (t.sealed) "This private copy is encrypted while it isn't being seeded. Resume decrypts it first, which takes a while for big files."
                else if (t.storageMode == StorageMode.COPY) "This is Seeder Pro's private copy. USB, file managers and other apps can't see it. It's removed if you uninstall Seeder Pro."
                else "Seeder Pro seeds the original files. Moving, renaming, editing or deleting them stops seeding.", style = MaterialTheme.typography.bodySmall)
                Gap(6)
                Text("Info hash ${t.id}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = extra.muted)
            }
        }

        if (peers.isNotEmpty()) {
            item { SectionTitle("Connected peers (${peers.size})") }
            item {
                Card {
                    peers.sortedByDescending { it.upSpeed }.take(30).forEachIndexed { i, p ->
                        if (i > 0) Gap(8)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.client, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text("${p.ip} · has ${(p.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = extra.muted)
                            }
                            Text("↑ ${Fmt.rate(p.upSpeed.toLong())}", style = MaterialTheme.typography.labelMedium, color = extra.good)
                        }
                    }
                }
            }
        }

        item {
            Gap(8)
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Delete, null, tint = extra.bad); Spacer(Modifier.width(8.dp)); Text("Remove torrent", color = extra.bad)
            }
        }
    }

    if (showQr) AlertDialog(
        onDismissRequest = { showQr = false }, confirmButton = { TextButton(onClick = { showQr = false }) { Text("Done") } },
        title = { Text("Scan to download") },
        text = {
            val shared = remember(t.magnet, t.privateTorrent) { TorrentLinks.shared(t) }
            val bmp = remember(shared.link) { qr(shared.link) }
            Column {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp)) {
                    Image(bmp.asImageBitmap(), "QR code of the magnet link", Modifier.fillMaxWidth().aspectRatio(1f))
                }
                if (shared.trimmed) { Gap(10); Text(TorrentLinks.KEY_NOTE, style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
    if (confirmStop) AlertDialog(
        onDismissRequest = { confirmStop = false }, title = { Text(if (t.otherCopies == 0) "You have the only full copy" else "Stop seeding?") },
        text = { Text(if (t.otherCopies == 0) "If you stop now, nobody new can finish downloading it. Anyone part-way through will be stuck." else "Seeder Pro doesn't know yet whether anyone else has a full copy. If nobody does, people won't be able to finish downloading.") },
        confirmButton = { TextButton(onClick = { confirmStop = false; Creation.stopSeeding(ctx, id) }) { Text("Stop anyway", color = extra.warn) } }, dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Keep seeding") } },
    )
    if (licence) LicenceDialog(t.licence, t.licenceText, { licence = false }) { a, b -> Store.editTorrent(id) { it.copy(licence = a, licenceText = b) }; licence = false }
    if (handover) HandoverDialog(t, { handover = false }) { m -> handover = false; scope.launch { snack.showSnackbar(m) } }
    if (confirmDelete) DeleteDialog(ctx, t, onDone = { confirmDelete = false; if (it) nav.popBackStack() })
}

/** Whether the torrent would live on without this phone. */
@Composable
private fun SafetyCard(t: TorrentRecord, need: Int) {
    val lv = Safety.level(t, need)
    val (title, text, col) = when (lv) {
        Safety.Level.UNKNOWN -> Triple("Other copies: not known yet", "Trackers and people connected to you will say how many full copies there are.", extra.muted)
        Safety.Level.ONLY_YOU -> Triple("You have the only full copy", "If you stop, nobody new can finish downloading it.", extra.warn)
        Safety.Level.FEW -> Triple("${t.otherCopies} other full cop${if (t.otherCopies == 1) "y" else "ies"}", "Keep going a little longer. It counts as safe at $need.", extra.info)
        Safety.Level.SAFE -> Triple("Safe to stop", "${t.otherCopies} other people have a full copy, so it will stay available without you.", extra.good)
    }
    Card(accent = col) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(when (lv) { Safety.Level.SAFE -> Icons.Rounded.Verified; Safety.Level.ONLY_YOU -> Icons.Rounded.WarningAmber; else -> Icons.Rounded.Groups }, null, tint = col, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium); Text(text, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (t.otherCopiesAt > 0) Text("Last seen ${ago(t.otherCopiesAt)}", style = MaterialTheme.typography.labelSmall, color = extra.muted)
            }
        }
        Gap(8)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(need.coerceIn(1, 12)) { i -> Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (i < t.otherCopies) col else MaterialTheme.colorScheme.surfaceContainerHighest)) }
        }
    }
}

@Composable
private fun StopRules(t: TorrentRecord, need: Int) {
    fun edit(f: (TorrentRecord) -> TorrentRecord) { Store.editTorrent(t.id, f); Store.torrent(t.id)?.let { TorrentEngine.limits(it) } }
    SwitchRow("Stop when it's safe", "Stops by itself once $need other people have had a full copy for 10 minutes", t.stopWhenSafe) { v -> edit { it.copy(stopWhenSafe = v) } }
    Expandable("Rules for this torrent", "Goals, speed, priority and times") {
        Text("Leave empty to seed until you stop it.", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(if (t.stopRatio > 0) t.stopRatio.toString() else "", "Stop at ratio", "e.g. 2.0", Modifier.weight(1f), decimal = true) { v -> edit { it.copy(stopRatio = v.toFloatOrNull() ?: 0f) } }
            NumberField(if (t.stopAfterHours > 0) "${t.stopAfterHours}" else "", "After hours", "e.g. 72", Modifier.weight(1f)) { v -> edit { it.copy(stopAfterHours = v.toIntOrNull() ?: 0) } }
        }
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(if (t.uploadKb > 0) "${t.uploadKb}" else "", "Speed limit KB/s", "None", Modifier.weight(1f)) { v -> edit { it.copy(uploadKb = v.toIntOrNull() ?: 0) } }
            NumberField(if (t.maxPeers > 0) "${t.maxPeers}" else "", "Most people", "No limit", Modifier.weight(1f)) { v -> edit { it.copy(maxPeers = v.toIntOrNull() ?: 0) } }
        }
        Gap(8)
        PriorityChips(t.priority) { p -> edit { it.copy(priority = p) } }
        Gap(6)
        SwitchRow("Its own seeding times", if (t.ownTimes) "${Fmt.hm(t.timesStart)} to ${Fmt.hm(t.timesEnd)}" else "Seeds whenever Seeder Pro does", t.ownTimes) { v -> edit { it.copy(ownTimes = v) } }
        if (t.ownTimes) TimesEditor(t.timesStart, t.timesEnd, t.timesDays) { a, b, d -> edit { it.copy(timesStart = a, timesEnd = b, timesDays = d) } }
    }
}

@Composable
fun DeleteDialog(ctx: Context, t: TorrentRecord, onDone: (Boolean) -> Unit) {
    var alsoCopy by remember { mutableStateOf(t.storageMode == StorageMode.COPY) }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text("Remove ${t.name}?") },
        text = {
            Column {
                Text("Seeding stops and the torrent is removed from Seeder Pro. Listings already published elsewhere stay up but will have no seed from this phone.")
                if (t.storageMode == StorageMode.COPY) {
                    Gap(10)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(alsoCopy, { alsoCopy = it })
                        Text("Also delete the private copy (${Fmt.bytes(t.totalSize)}). Your original files are not affected.", style = MaterialTheme.typography.bodySmall)
                    }
                } else { Gap(10); Text("Your original files are never deleted.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
            }
        },
        confirmButton = { TextButton(onClick = { Creation.delete(ctx, t.id, alsoCopy); onDone(true) }) { Text("Remove", color = extra.bad) } },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Cancel") } },
    )
}

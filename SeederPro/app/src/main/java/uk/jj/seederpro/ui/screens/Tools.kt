// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import uk.jj.seederpro.engine.plain
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.seederpro.BuildConfig
import uk.jj.seederpro.data.Remote
import uk.jj.seederpro.data.RemoteKind
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Copies
import uk.jj.seederpro.engine.Creation
import uk.jj.seederpro.engine.Finder
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.Handovers
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.engine.Proof
import uk.jj.seederpro.engine.RemoteClient
import uk.jj.seederpro.engine.Stats
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.engine.TrackerDoctor
import uk.jj.seederpro.engine.Trackers
import uk.jj.seederpro.publish.Exporter
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.PrimaryButton
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.SettingRow
import uk.jj.seederpro.ui.components.Stat
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.theme.extra
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

// ---- statistics ----

@Composable
fun StatsScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    var days by remember { mutableIntStateOf(30) }
    var clear by remember { mutableStateOf(false) }
    val series = remember(st.stats, days) { if (days <= 90) Stats.series(st, days) else Stats.series(st, days).let { v -> v.chunked((days + 51) / 52) { it.sum() } } }
    Page("Statistics", nav) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(7 to "Week", 30 to "Month", 90 to "3 months", 365 to "Year").forEach { (d, l) -> FilterChip(days == d, { days = d }, { Text(l) }) } } }
        item {
            Card {
                Text(Fmt.bytes(Stats.sum(st, days)), style = MaterialTheme.typography.displaySmall)
                Text("shared in the last $days days", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(14)
                Bars(series, if (days <= 90) 1 else (days + 51) / 52)
                Gap(16)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Time seeding", Fmt.duration(Stats.time(st, days))); Stat("On mobile data", Fmt.bytes(Stats.mobile(st, days))); Stat("All time", Fmt.bytes(st.settings.totalUploaded))
                }
            }
        }
        item { SectionTitle("Most shared") }
        val top = Stats.top(st, minOf(days, 90)).take(10)
        if (top.isEmpty()) item { EmptyState("Nothing shared yet", "Totals appear here once people start downloading from you.") }
        else item {
            Card {
                val max = top.first().second.coerceAtLeast(1)
                top.forEach { (id, n) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Store.torrent(id)?.name ?: "A removed torrent", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp)); Text(Fmt.bytes(n), style = MaterialTheme.typography.labelLarge)
                    }
                    LinearProgressIndicator(progress = { n.toFloat() / max }, modifier = Modifier.fillMaxWidth().height(4.dp), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {})
                }
                if (days > 90) { Gap(8); Text("Totals for each torrent are kept for 90 days.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
            }
        }
        item { Card { Text("These are totals only. Seeder Pro never records who connected to you or their addresses.", style = MaterialTheme.typography.bodySmall, color = extra.muted); TextButton(onClick = { clear = true }) { Text("Clear statistics", color = extra.bad) } } }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("Clear statistics?") }, text = { Text("The daily totals are deleted. Your torrents and their ratios stay as they are.") },
        confirmButton = { TextButton(onClick = { Store.update { it.copy(stats = emptyList()) }; clear = false }) { Text("Clear", color = extra.bad) } }, dismissButton = { TextButton(onClick = { clear = false }) { Text("Cancel") } })
}

/** Bars with the day and amount of the one that's touched. */
@Composable
private fun Bars(v: List<Long>, each: Int) {
    var sel by remember(v.size) { mutableIntStateOf(-1) }
    val max = (v.maxOrNull() ?: 0L).coerceAtLeast(1)
    val on = MaterialTheme.colorScheme.primary; val off = MaterialTheme.colorScheme.surfaceContainerHighest
    val f = remember { DateTimeFormatter.ofPattern("d MMM", Locale.UK) }
    fun day(i: Int) = LocalDate.now().minusDays(((v.size - 1 - i) * each).toLong())
    Canvas(Modifier.fillMaxWidth().height(120.dp).pointerInput(v.size) { detectTapGestures { o -> sel = (o.x / size.width * v.size).toInt().coerceIn(0, v.size - 1) } }.semantics { contentDescription = "Bar chart of data shared, highest ${Fmt.bytes(max)}" }) {
        val w = size.width / v.size; val g = (w * 0.22f).coerceAtMost(3.dp.toPx())
        v.forEachIndexed { i, n ->
            val h = if (n == 0L) 2.dp.toPx() else (n.toFloat() / max * size.height).coerceAtLeast(3.dp.toPx())
            drawRoundRect(if (n == 0L) off else if (sel < 0 || sel == i) on else on.copy(alpha = 0.4f), Offset(i * w + g / 2, size.height - h), Size(w - g, h), CornerRadius(minOf(3.dp.toPx(), (w - g) / 2)))
        }
    }
    Gap(6)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(day(0).format(f), style = MaterialTheme.typography.labelSmall, color = extra.muted)
        Text(if (sel in v.indices) "${day(sel).format(f)}: ${Fmt.bytes(v[sel])}" else "Tap a bar", style = MaterialTheme.typography.labelMedium)
        Text("Today", style = MaterialTheme.typography.labelSmall, color = extra.muted)
    }
}

// ---- trackers ----

@Composable
fun TrackerDoctorScreen(nav: NavHostController) {
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    var tests by remember { mutableStateOf<Map<String, TrackerDoctor.Test>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    val all = remember(st.torrents, st.settings.customTrackers) { TrackerDoctor.all() }
    fun run() { busy = true; tests = all.associateWith { TrackerDoctor.Test(it, TrackerDoctor.State.TESTING) }; scope.launch { all.chunked(6).forEach { g -> coroutineScope { g.map { u -> async(Dispatchers.IO) { TrackerDoctor.test(u) } }.awaitAll() }.forEach { t -> tests = tests + (t.url to t) } }; busy = false } }
    val dead = tests.values.filter { it.state == TrackerDoctor.State.SILENT }.map { it.url }.toSet()
    val good = tests.values.filter { it.state == TrackerDoctor.State.WORKING }.sortedBy { it.ms }.map { it.url }
    val hurt = st.torrents.filter { t -> !t.privateTorrent && t.trackers.any { it in dead } }
    Page("Tracker doctor", nav) {
        item {
            Card {
                Text("Trackers tell people who has your torrent. They come and go, and a torrent full of dead ones is harder to find.", style = MaterialTheme.typography.bodyMedium)
                Gap(4); Text("Testing asks each tracker whether it's there. It doesn't mention any of your torrents. Your address is seen by each one, as it is when you seed.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(12); PrimaryButton(if (busy) "Testing ${tests.values.count { it.state != TrackerDoctor.State.TESTING }} of ${all.size}" else if (tests.isEmpty()) "Test ${all.size} trackers" else "Test again", Modifier.fillMaxWidth(), enabled = !busy && all.isNotEmpty()) { run() }
            }
        }
        if (!busy && tests.isNotEmpty()) item {
            Card(accent = if (dead.isEmpty()) extra.good else extra.warn) {
                Text(if (dead.isEmpty()) "Every tracker answered" else if (good.isEmpty()) "None of them answered" else "${dead.size} didn't answer", style = MaterialTheme.typography.titleMedium)
                when {
                    good.isEmpty() && dead.isNotEmpty() -> Text("Your network or VPN may be blocking trackers. Try another connection before changing anything.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    dead.isNotEmpty() -> {
                        Text("${if (hurt.isEmpty()) "None of your torrents use them." else "${hurt.size} of your torrents use them."} Fixing swaps them for ones that answered. Each torrent and its hash stay the same, so nobody who already has it is affected. Private torrents are left alone.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        Gap(10)
                        FilledTonalButton(onClick = {
                            busy = true
                            scope.launch {
                                val n = withContext(Dispatchers.IO) {
                                    val mine = st.settings.customTrackers ?: Trackers.DEFAULT
                                    if (mine.any { it in dead }) Store.settings { it.copy(customTrackers = TrackerDoctor.repaired(mine, dead, good)) }
                                    hurt.count { t -> runCatching { TrackerDoctor.apply(t.id, TrackerDoctor.repaired(t.trackers, dead, good)) }.getOrDefault(false) }
                                }
                                busy = false; Store.logEvent("Tracker doctor replaced ${dead.size} tracker${if (dead.size == 1) "" else "s"} that had stopped answering.", 0)
                                snack.showSnackbar(if (n == 0) "Your tracker list is fixed" else "Fixed $n torrent${if (n == 1) "" else "s"} and your tracker list")
                            }
                        }) { Icon(Icons.Rounded.Healing, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Fix them") }
                    }
                }
            }
        }
        if (all.isEmpty()) item { EmptyState("No trackers in use", "Your torrents rely on the DHT.") }
        all.forEach { u ->
            item(key = u) {
                val t = tests[u]
                Card(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when (t?.state) {
                            TrackerDoctor.State.TESTING -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            TrackerDoctor.State.WORKING -> Icon(Icons.Rounded.CheckCircle, "Working", tint = extra.good, modifier = Modifier.size(20.dp))
                            TrackerDoctor.State.SILENT -> Icon(Icons.Rounded.Cancel, "Not answering", tint = extra.bad, modifier = Modifier.size(20.dp))
                            TrackerDoctor.State.UNKNOWN -> Icon(Icons.Rounded.HelpOutline, "Can't be tested", tint = extra.muted, modifier = Modifier.size(20.dp))
                            null -> Icon(Icons.Rounded.Hub, null, tint = extra.muted, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column { Text(u.substringAfter("://").substringBefore("/announce"), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(when (t?.state) { TrackerDoctor.State.WORKING -> "Answered in ${t.ms} ms"; TrackerDoctor.State.SILENT, TrackerDoctor.State.UNKNOWN -> t.note; else -> u.substringBefore("://").uppercase() }, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                    }
                }
            }
        }
        item { TextButton(onClick = { nav.navigate("trackers") }, Modifier.fillMaxWidth()) { Text("Edit my tracker list") } }
    }
}

// ---- computers ----

@Composable
fun ComputersScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    var edit by remember { mutableStateOf<Remote?>(null) }
    Page("My computers", nav, actions = { TextButton(onClick = { edit = Remote(UUID.randomUUID().toString(), "", RemoteKind.QBITTORRENT, "https://") }) { Text("Add") } }) {
        item { Card { Text("Let a computer take over seeding", style = MaterialTheme.typography.titleMedium); Gap(4); Text("Seeder Pro sends the torrent to qBittorrent or Transmission on your computer. It downloads the files from this phone and seeds them from there, and your phone can stop. Only HTTPS addresses work, so your login and torrents can't be read on the network.", style = MaterialTheme.typography.bodySmall, color = extra.muted); TextButton(onClick = { nav.navigate("helptopic/computer") }) { Text("How to set it up") } } }
        if (st.remotes.isEmpty()) item { EmptyState("No computers yet", "Add the one you leave switched on.", action = "Add a computer") { edit = Remote(UUID.randomUUID().toString(), "", RemoteKind.QBITTORRENT, "https://") } }
        st.remotes.forEach { r -> item(key = r.id) { Card(onClick = { edit = r }) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Computer, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp)); Column { Text(r.name, style = MaterialTheme.typography.titleSmall); Text("${r.kind.label} · ${r.url.removePrefix("https://")}", style = MaterialTheme.typography.bodySmall, color = extra.muted) } } } } }
    }
    edit?.let { e -> ComputerDialog(e, st.remotes.any { it.id == e.id }) { edit = null } }
}

@Composable
private fun ComputerDialog(start: Remote, exists: Boolean, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf(start) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var cert by remember { mutableStateOf<String?>(null) }
    fun save(x: Remote) { Store.update { s -> s.copy(remotes = if (s.remotes.any { it.id == x.id }) s.remotes.map { if (it.id == x.id) x else it } else s.remotes + x) }; onClose() }
    fun test(x: Remote) {
        busy = true; msg = null; cert = null
        scope.launch {
            val a = withContext(Dispatchers.IO) { runCatching { RemoteClient(x).test() } }
            busy = false
            a.onSuccess { v -> save(x.copy(name = x.name.ifBlank { v.substringBefore(' ') + " on " + (Uri.parse(x.url).host ?: "my computer") })) }.onFailure { e -> if (e is RemoteClient.NewCertificate) cert = e.fingerprint else msg = e.plain("It couldn't be reached.") }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() }, title = { Text(if (cert != null) "Is this your computer?" else if (exists) "Edit computer" else "Add a computer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (cert != null) {
                    Text("This computer uses a certificate it made itself, so Android can't vouch for it. Compare this fingerprint with the one your computer shows for its certificate. If it matches, only that exact certificate is accepted from now on.", style = MaterialTheme.typography.bodySmall); Gap(10)
                    Text(cert!!.split(":").chunked(8).joinToString("\n") { it.joinToString(":") }, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    Gap(10); Text("On your home network, straight after setting it up, it's almost certainly yours.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RemoteKind.entries.forEach { k -> FilterChip(r.kind == k, { r = r.copy(kind = k) }, { Text(k.label) }) } }
                    OutlinedTextField(r.name, { r = r.copy(name = it) }, label = { Text("Name, such as Home PC") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Gap(6)
                    OutlinedTextField(r.url, { r = r.copy(url = it.trim(), certificate = if (it.trim() == r.url) r.certificate else "") }, label = { Text("Address") }, placeholder = { Text("https://192.168.1.20:8080") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = r.url.startsWith("http://"), supportingText = { if (r.url.startsWith("http://")) Text("It has to be https:// so your login can't be read") }); Gap(6)
                    OutlinedTextField(r.user, { r = r.copy(user = it) }, label = { Text("User name") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Gap(6)
                    OutlinedTextField(r.password, { r = r.copy(password = it) }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    msg?.let { Gap(8); Text(it, color = extra.bad, style = MaterialTheme.typography.bodySmall) }
                    if (exists) TextButton(onClick = { Store.update { s -> s.copy(remotes = s.remotes.filterNot { it.id == r.id }, torrents = s.torrents.map { if (it.handover?.remoteId == r.id) it.copy(handover = null) else it }) }; onClose() }) { Text("Remove this computer", color = extra.bad) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (cert != null) { r = r.copy(certificate = cert!!); test(r) } else test(r) }, enabled = !busy && r.url.startsWith("https://") && r.url.length > 10) { Text(if (busy) "Connecting…" else if (cert != null) "It matches" else "Connect") } },
        dismissButton = { TextButton(onClick = { if (cert != null) cert = null else onClose() }, enabled = !busy) { Text(if (cert != null) "Back" else "Cancel") } },
    )
}

@Composable
fun HandoverDialog(t: TorrentRecord, onClose: () -> Unit, onSent: (String) -> Unit) {
    val st by Store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var pick by remember { mutableStateOf(st.remotes.first().id) }
    var stop by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() }, title = { Text("Hand over to a computer") },
        text = {
            Column {
                Text("Your computer downloads \"${t.name}\" from this phone. Keep seeding until it has all ${Fmt.bytes(t.totalSize)}.", style = MaterialTheme.typography.bodySmall); Gap(8)
                st.remotes.forEach { r -> SettingRow(r.name, r.kind.label, onClick = { pick = r.id }, trailing = { Icon(if (pick == r.id) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, if (pick == r.id) "Chosen" else null, tint = if (pick == r.id) MaterialTheme.colorScheme.primary else extra.muted) }) }
                SwitchRow("Stop here when it's done", "Seeding moves to the computer once it has everything", stop) { stop = it }
                msg?.let { Gap(6); Text(it, color = extra.bad, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { busy = true; msg = null; scope.launch { val a = withContext(Dispatchers.IO) { runCatching { Handovers.send(t.id, pick, stop) } }; busy = false; a.onSuccess { onSent("Sent to ${st.remotes.firstOrNull { it.id == pick }?.name}") }.onFailure { msg = if (it is RemoteClient.NewCertificate) "Its certificate has changed. Open My computers and connect again." else it.plain("It couldn't be reached.") } } }) { Text(if (busy) "Sending…" else "Send") } },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
    )
}

// ---- release proof ----

fun shareProof(ctx: Context, t: TorrentRecord) {
    val (sums, sig) = Store.proof(t.id)?.let { Proof.unpack(it) } ?: return
    val u = arrayListOf(sharedFile(ctx, "SHA256SUMS", sums.toByteArray()), sharedFile(ctx, "SHA256SUMS.minisig", sig.toByteArray()))
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType("application/octet-stream").putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share the release proof").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun ProofScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    var replace by remember { mutableStateOf(false) }
    val pub = remember(st.releaseKey) { if (st.releaseKey.isEmpty()) "" else Proof.publicKey(st.releaseKey) }
    fun make() { Store.update { it.copy(releaseKey = Proof.newSeed()) } }
    Page("Release proof", nav) {
        item {
            Card {
                Text("Show that a release is really yours", style = MaterialTheme.typography.titleMedium); Gap(4)
                Text("With release proof on, Seeder Pro writes a list of every file with its checksum and signs it with a key only you have. People can check that files came from you and weren't changed. The formats are standard (SHA256SUMS and minisign), so nobody needs Seeder Pro to check.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(6); Text("Every release signed with the same key can be linked together. Leave it off for anything you want to share anonymously.", style = MaterialTheme.typography.bodySmall, color = extra.warn)
            }
        }
        if (pub.isEmpty()) item { PrimaryButton("Make my key", Modifier.fillMaxWidth(), icon = Icons.Rounded.VpnKey) { make() } }
        else item {
            Card {
                Text("Your public key", style = MaterialTheme.typography.titleSmall); Text("Short form: ${Proof.shortId(pub)}", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(8)
                Text(pub, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)); Gap(8)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { copy(ctx, "Public key", pub); scope.launch { snack.showSnackbar("Public key copied") } }) { Text("Copy") }
                    FilledTonalButton(onClick = { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, pub), "Share your public key").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Share") }
                }
                Gap(6); Text("Post it somewhere people already trust, such as your website. The private half never leaves this phone, except inside your encrypted backup.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                TextButton(onClick = { replace = true }) { Text("Make a new key", color = extra.bad) }
            }
        }
        item { Card { SettingRow("Check a release", "See whether files came from someone's key and are unchanged", Icons.Rounded.FactCheck, onClick = { nav.navigate("checkrelease") }); SettingRow("How it works", "Plain-English guide", Icons.Rounded.HelpOutline, onClick = { nav.navigate("helptopic/proof") }) } }
    }
    if (replace) AlertDialog(onDismissRequest = { replace = false }, title = { Text("Make a new key?") }, text = { Text("New releases will be signed with the new key. Proofs you've already shared still work with the old public key, but the old private key is deleted and can't be brought back unless it's in a backup.") },
        confirmButton = { TextButton(onClick = { make(); replace = false }) { Text("Make a new key", color = extra.bad) } }, dismissButton = { TextButton(onClick = { replace = false }) { Text("Keep mine") } })
}

@Composable
fun CheckReleaseScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sums by remember { mutableStateOf<String?>(null) }
    var sig by remember { mutableStateOf<String?>(null) }
    var key by remember { mutableStateOf("") }
    var part by remember { mutableFloatStateOf(-1f) }
    var files by remember { mutableStateOf<Proof.FileCheck?>(null) }
    fun text(u: Uri?) = u?.let { runCatching { ctx.contentResolver.openInputStream(it)!!.use { i -> val b = ByteArray(8 shl 20); var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n) } }.getOrNull() }
    val a = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { sums = text(it) ?: sums; files = null }
    val b = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { sig = text(it) ?: sig }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        val p = u?.let { PathResolver.treeToPath(ctx, it) } ?: return@rememberLauncherForActivityResult
        part = 0f; files = null
        scope.launch { files = withContext(Dispatchers.IO) { runCatching { Proof.compare(sums!!, File(p), { part = it }) }.getOrNull() }; part = -1f }
    }
    Page("Check a release", nav) {
        item {
            Card {
                Text("You need the signed file list that came with the release: SHA256SUMS and SHA256SUMS.minisig. You also need the publisher's public key, from somewhere you trust.", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(8)
                SettingRow("File list", if (sums == null) "Pick SHA256SUMS" else "${sums!!.lines().count { it.length > 66 }} files listed", if (sums == null) Icons.Rounded.Description else Icons.Rounded.CheckCircle, onClick = { a.launch(arrayOf("*/*")) })
                SettingRow("Signature", if (sig == null) "Pick SHA256SUMS.minisig" else "Ready", if (sig == null) Icons.Rounded.Draw else Icons.Rounded.CheckCircle, onClick = { b.launch(arrayOf("*/*")) })
                OutlinedTextField(key, { key = it }, label = { Text("Publisher's public key") }, modifier = Modifier.fillMaxWidth(), maxLines = 3, textStyle = MaterialTheme.typography.bodySmall)
            }
        }
        if (sums != null && sig != null && key.isNotBlank()) item {
            when (val r = remember(sums, sig, key) { Proof.verify(sums!!, sig!!, key) }) {
                is Proof.Check.Good -> Card(accent = extra.good) { Row { Icon(Icons.Rounded.Verified, null, tint = extra.good); Spacer(Modifier.width(12.dp)); Column { Text("The list is genuine", style = MaterialTheme.typography.titleMedium); Text("It was signed with that key and hasn't been changed.${if (r.note.isNotBlank()) " The signature says: ${r.note}" else ""}", style = MaterialTheme.typography.bodySmall, color = extra.muted) } } }
                is Proof.Check.Bad -> Card(accent = extra.bad) { Row { Icon(Icons.Rounded.GppBad, null, tint = extra.bad); Spacer(Modifier.width(12.dp)); Column { Text("Don't trust this list", style = MaterialTheme.typography.titleMedium); Text(r.why, style = MaterialTheme.typography.bodySmall, color = extra.muted) } } }
            }
        }
        if (sums != null) item {
            Card {
                Text("Now check the files", style = MaterialTheme.typography.titleSmall); Text("Pick the folder that holds the files you downloaded.", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(8)
                if (part >= 0) LinearProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth())
                else if (!PathResolver.hasAllFiles()) BannerIfNoAllFiles("Reading downloaded files needs All files access.")
                else FilledTonalButton(onClick = { folder.launch(null) }) { Text(if (files == null) "Pick the folder" else "Pick another folder") }
                files?.let { f ->
                    Gap(10); val bad = f.changed.isNotEmpty()
                    Text(if (bad) "${f.changed.size} file${if (f.changed.size == 1) " is" else "s are"} different" else if (f.missing.isEmpty()) "All ${f.ok} files match" else "${f.ok} match, ${f.missing.size} missing", style = MaterialTheme.typography.titleSmall, color = if (bad) extra.bad else if (f.missing.isEmpty()) extra.good else extra.warn)
                    (f.changed.map { "Different: $it" } + f.missing.map { "Missing: $it" }).take(20).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                }
            }
        }
    }
}

// ---- export and release page ----

@Composable
fun ExportScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    var kind by remember { mutableStateOf(Exporter.Kind.PAGE) }
    val tags = st.torrents.flatMap { it.tags }.distinct().sorted()
    var tag by remember { mutableStateOf("") }
    val list = if (tag.isEmpty()) st.torrents else st.torrents.filter { tag in it.tags }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { u ->
        if (u != null) scope.launch { val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(u, "wt")!!.use { Exporter.write(kind, it, list) } }.isSuccess }; snack.showSnackbar(if (ok) "Saved" else "Couldn't save the file.") }
    }
    Page("Export", nav) {
        item { Card { Exporter.Kind.entries.forEach { k -> SettingRow(k.label, k.about, onClick = { kind = k }, trailing = { Icon(if (kind == k) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, if (kind == k) "Chosen" else null, tint = if (kind == k) MaterialTheme.colorScheme.primary else extra.muted) }) } } }
        if (tags.isNotEmpty()) item { Card { Text("Which torrents", style = MaterialTheme.typography.titleSmall); Gap(4); @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(tag.isEmpty(), { tag = "" }, { Text("All") }); tags.forEach { g -> FilterChip(tag == g, { tag = g }, { Text(g) }) } } } }
        item { Banner("An export isn't encrypted. Anyone who opens the file can read your list. To keep everything private, use Encrypted backup instead.", 1) }
        item { PrimaryButton("Save ${list.size} torrent${if (list.size == 1) "" else "s"}", Modifier.fillMaxWidth(), enabled = list.isNotEmpty(), icon = Icons.Rounded.Save) { save.launch("My torrents.${kind.ext}") } }
    }
}

@Composable
fun ReleasePageScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val s = st.settings
    val all = Exporter.publishable(st)
    var off by remember { mutableStateOf(setOf<String>()) }
    var files by remember { mutableStateOf(true) }
    var title by remember { mutableStateOf(s.feedTitle.ifBlank { if (s.publisher.isNotBlank()) "Releases by ${s.publisher}" else "My releases" }) }
    var url by remember { mutableStateOf(s.feedUrl) }
    val picked = all.filter { it.id !in off }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u ->
        if (u != null) scope.launch {
            Store.settings { it.copy(feedTitle = title.trim(), feedUrl = url.trim()) }
            val ok = withContext(Dispatchers.IO) { runCatching {
                val rel = picked.map { t -> Exporter.Release(t, st.listings.firstOrNull { it.torrentId == t.id }, if (files) Store.torrentBytes(t.id) else null, if (t.proof) Store.proof(t.id)?.let { Proof.unpack(it) } else null) }
                ctx.contentResolver.openOutputStream(u, "wt")!!.use { Exporter.releasePage(it, title.trim(), s.publisher, url, rel, if (st.releaseKey.isEmpty()) "" else Proof.publicKey(st.releaseKey)) }
            }.isSuccess }
            snack.showSnackbar(if (ok) "Saved. Unzip it onto your web space." else "Couldn't save the file.")
        }
    }
    Page("Release page", nav) {
        item { Card { Text("A web page of your releases, with magnet links and an RSS feed that torrent apps can follow. Seeder Pro makes the files. You put them on any web space you have, such as a free static site. Nothing is uploaded for you.", style = MaterialTheme.typography.bodySmall, color = extra.muted) } }
        item {
            Card {
                OutlinedTextField(title, { title = it }, label = { Text("Page title") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Gap(6)
                OutlinedTextField(url, { url = it }, label = { Text("Where it will live (optional)") }, placeholder = { Text("https://example.com/releases/") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), supportingText = { Text("Lets the feed link straight to your .torrent files") })
                SwitchRow("Include the .torrent files", "As well as magnet links", files) { files = it }
            }
        }
        if (all.isEmpty()) item { EmptyState("Nothing to list yet", "Private torrents are never put on a release page.") }
        else item {
            Card {
                Text("Releases", style = MaterialTheme.typography.titleSmall)
                all.take(200).forEach { t -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Checkbox(t.id !in off, { off = if (t.id in off) off - t.id else off + t.id }); Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                if (all.size > 200) Text("…and ${all.size - 200} more, all included", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        item { PrimaryButton("Save the page as a zip", Modifier.fillMaxWidth(), enabled = picked.isNotEmpty() && title.isNotBlank(), icon = Icons.Rounded.Save) { save.launch("Release page.zip") } }
    }
}

// ---- diagnostics ----

@Composable
fun DiagnosticsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    var size by remember { mutableStateOf(-1L) }
    var copies by remember { mutableStateOf(-1L) }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val held by TorrentEngine.held.collectAsState()
    val problems by TorrentEngine.problems.collectAsState()
    val ses by TorrentEngine.sessionLive.collectAsState()
    val lockOn by AppLock.password.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { size = Store.librarySize(); copies = Copies.used(ctx) } }
    fun report() = buildString {
        append("Seeder Pro ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.firstOrNull()}\n")
        append("Library ${Fmt.bytes(size)}, ${st.torrents.size} torrents, ${st.submissions.size} submissions\nPrivate copies ${Fmt.bytes(copies)}\n")
        append("Speed ${st.settings.power.label}, waiting ${held.size}, problems ${problems.size}\nEngine ${if (ses.running) "running" else "off"}, DHT ${ses.dhtNodes}, peers ${ses.peersTotal}\nLock ${if (lockOn) "on" else "off"}, battery ${if (ignoringBattery(ctx)) "unrestricted" else "restricted"}\n")
    }
    Page("Diagnostics", nav) {
        item {
            Card(accent = if (result == "") extra.good else if (result != null) extra.bad else null) {
                Text("Library health", style = MaterialTheme.typography.titleMedium)
                Text(when (result) { null -> "Checks every page of the encrypted library for damage."; "" -> "No problems found."; else -> "Damage was found: $result. Restore your latest backup." }, style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(10)
                FilledTonalButton(enabled = !busy, onClick = { busy = true; scope.launch { result = withContext(Dispatchers.IO) { Store.checkLibrary().orEmpty() }; busy = false } }) { Text(if (busy) "Checking…" else "Check the library") }
            }
        }
        item {
            Card {
                Line("Library size", if (size < 0) "…" else Fmt.bytes(size)); Line("Private copies", if (copies < 0) "…" else Fmt.bytes(copies)); Line("Torrents", "${st.torrents.size}"); Line("Waiting their turn", "${held.size}"); Line("Need attention", "${problems.size}")
                Line("Engine", if (ses.running) "Running, ${ses.dhtNodes} DHT nodes" else "Off"); Line("Encryption", "AES-256, key held by this phone${if (lockOn) " and your ${AppLock.word}" else ""}"); Line("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
        }
        item { Card { Text("If you ask for help, this report says how Seeder Pro is running. It holds no names, addresses or hashes.", style = MaterialTheme.typography.bodySmall, color = extra.muted); TextButton(onClick = { copy(ctx, "Report", report()); scope.launch { snack.showSnackbar("Report copied") } }) { Text("Copy report") } } }
    }
}

@Composable
private fun Line(a: String, b: String) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Text(a, style = MaterialTheme.typography.bodyMedium, color = extra.muted, modifier = Modifier.weight(0.45f)); Text(b, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.55f)) }

// ---- moved files ----

@Composable
fun FinderScreen(nav: NavHostController, id: String) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val t = Store.torrent(id) ?: run { Page("Find moved files", nav) { item { EmptyState("Torrent not found", "It may have been removed.") } }; return }
    var found by remember { mutableStateOf<List<Finder.Match>?>(null) }
    var seen by remember { mutableIntStateOf(0) }
    val open = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { open.set(false) } }
    fun use(f: File) = scope.launch {
        val r = withContext(Dispatchers.IO) { runCatching { Creation.relink(ctx.applicationContext, id, f) } }
        if (r.isSuccess) { snack.showSnackbar("Found. Every piece is checked first, then seeding carries on."); nav.popBackStack() } else snack.showSnackbar(r.exceptionOrNull()?.plain("That didn't match.") ?: "That didn't match.")
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> u?.let { PathResolver.treeToPath(ctx, it) }?.let { p -> use(File(p).let { d -> if (d.name == t.name) d else File(d, t.name) }) } }
    LaunchedEffect(Unit) { if (PathResolver.hasAllFiles()) found = withContext(Dispatchers.IO) { runCatching { Finder.find(Finder.roots(ctx), t, { seen = it }, { !open.get() }) }.getOrDefault(emptyList()) } }
    Page("Find moved files", nav) {
        item { Card { Text(t.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("It was at ${File(t.contentPath).parent}", style = MaterialTheme.typography.bodySmall, color = extra.muted) } }
        if (!PathResolver.hasAllFiles()) item { BannerIfNoAllFiles("Looking for files needs All files access.") }
        else if (found == null) item { Card { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp); Spacer(Modifier.width(14.dp)); Text("Looking through your phone${if (seen > 0) ". $seen files so far" else ""}…") } } }
        else if (found!!.isEmpty()) item { EmptyState("Not found", "Nothing with that name is on this phone. It may have been renamed or deleted. If you renamed it, change it back to \"${t.name}\".") }
        found?.forEach { m ->
            item(key = m.file.path) { Card(accent = if (m.exact) extra.good else extra.warn) { Text(m.file.parent.orEmpty(), style = MaterialTheme.typography.titleSmall); Text(if (m.exact) "Same name and size" else "Same name, but the size is different, so some files may be missing or changed", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(8); FilledTonalButton(onClick = { use(m.file) }) { Text("Use this") } } }
        }
        item { OutlinedButton(onClick = { pick.launch(null) }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Pick the folder myself") } }
    }
}

// ---- about ----

private const val SOURCE = "https://github.com/CustomGPTer/seederpro"

@Composable
fun LicencesScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    Page("Source code and licences", nav) {
        item {
            Card {
                Text("Seeder Pro is free software", style = MaterialTheme.typography.titleMedium); Gap(4)
                Text("Copyright © 2026 Jonathan Jackson. You may use, share and change it under the GNU General Public License, version 3. It comes with no warranty. Anyone can read the code to see exactly what it does, and check that the app they installed was built from it.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                SettingRow("Source code", "github.com/CustomGPTer/seederpro", Icons.Rounded.Code, onClick = { openUrl(ctx, SOURCE) })
                SettingRow("GNU GPL, version 3", "gnu.org", Icons.Rounded.Gavel, onClick = { openUrl(ctx, "https://www.gnu.org/licenses/gpl-3.0.html") })
            }
        }
        item { Card { Text("Based on", style = MaterialTheme.typography.titleSmall); Gap(4); Text("Based on DHT Crawler Pro by Jonathan Jackson – torusapps.com\nThe library encryption, lock and backup.", style = MaterialTheme.typography.bodySmall); Gap(4); Text("Swarm Pro by Jonathan Jackson – torusapps.com\nThe password strength meter.", style = MaterialTheme.typography.bodySmall) } }
        item { SectionTitle("Libraries") }
        item {
            Card {
                listOf("libtorrent" to "BSD 3-Clause. Arvid Norberg and contributors", "libtorrent4j" to "MIT. Alden Torres", "SQLCipher" to "BSD-style. Zetetic LLC", "zxcvbn4j" to "MIT. nulab, based on zxcvbn by Dropbox", "ZXing" to "Apache 2.0. ZXing authors",
                    "AndroidX and Jetpack Compose" to "Apache 2.0. The Android Open Source Project", "Kotlin, coroutines and serialization" to "Apache 2.0. JetBrains", "OpenSSL and Boost" to "Apache 2.0 and Boost Software License. Inside libtorrent and SQLCipher",
                    "EFF large wordlist" to "CC BY 3.0. Electronic Frontier Foundation").forEach { (a, b) -> Text(a, style = MaterialTheme.typography.bodyMedium); Text(b, style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(8) }
            }
        }
    }
}

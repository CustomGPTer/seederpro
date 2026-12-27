// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.InputChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import uk.jj.seederpro.data.SavedFilter
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Creation
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.Maker
import uk.jj.seederpro.engine.Safety
import uk.jj.seederpro.engine.Stats
import uk.jj.seederpro.engine.Step
import uk.jj.seederpro.engine.Live
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.service.Mode
import uk.jj.seederpro.service.Rules
import uk.jj.seederpro.service.SeedControl
import uk.jj.seederpro.service.SeedStatus
import uk.jj.seederpro.ui.Tour
import uk.jj.seederpro.ui.tourTarget
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.HexMark
import uk.jj.seederpro.ui.components.Pill
import uk.jj.seederpro.ui.components.ProTag
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.SparkGraph
import uk.jj.seederpro.ui.components.Stat
import uk.jj.seederpro.ui.components.statusColor
import uk.jj.seederpro.ui.theme.extra
import uk.jj.seederpro.engine.TorrentLinks

@Composable
fun HomeScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val st by Store.state.collectAsState()
    val ses by TorrentEngine.sessionLive.collectAsState()
    val live by TorrentEngine.live.collectAsState()
    val problems by TorrentEngine.problems.collectAsState()
    val status by SeedControl.status.collectAsState()
    val making by Maker.jobs.collectAsState()
    val held by TorrentEngine.held.collectAsState()
    var hideVpn by rememberSaveable { mutableStateOf(false) }
    val now = rememberNow(1000)
    val running = status.mode != Mode.OFF
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // the guided tour starts from the top of the page
    LaunchedEffect(Tour.step == 0) { if (Tour.step == 0) list.scrollToItem(0) }
    var net by androidx.compose.runtime.remember { mutableStateOf<Rules.Conditions?>(null) }
    LaunchedEffect(Unit) { while (true) { net = runCatching { Rules.read(ctx) }.getOrNull(); kotlinx.coroutines.delay(3000) } }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(), state = list,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HexMark(Modifier.size(34.dp), spin = status.mode == Mode.SEEDING && ses.uploadRate > 0 && !st.settings.reduceMotion)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).tourTarget("status").clip(RoundedCornerShape(10.dp)).clickable { nav.navigate("activity") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Seeder", style = MaterialTheme.typography.headlineMedium); Spacer(Modifier.width(8.dp)); ProTag() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(status.title, style = MaterialTheme.typography.bodySmall, color = modeColor(status.mode), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Icon(Icons.Rounded.ChevronRight, "Seeding activity", tint = extra.muted, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                ControlButton(status, Modifier.tourTarget("control")) { SeedControl.toggle(ctx) }
            }
        }

        if (status.mode == Mode.PAUSED || status.mode == Mode.WAITING || (status.anywayUntil > now && status.mode == Mode.SEEDING)) item(key = "status-card") {
            StatusCard(status, now, onResume = { SeedControl.resume(ctx) }, onAnyway = { SeedControl.seedAnyway(ctx) },
                onBackToRules = { SeedControl.cancelAnyway(); Store.logEvent("Back to your rules (chosen by you)", 0) },
                onSettings = { nav.navigate("settings") }, onActivity = { nav.navigate("activity") })
        }

        if (making.isNotEmpty()) item(key = "making") {
            val over = making.count { it.over }; val bad = making.count { it.step == Step.FAILED }
            Card(onClick = { nav.navigate("making") }, accent = if (bad > 0) extra.bad else extra.info) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (over < making.size) "Making ${making.size} torrent${if (making.size == 1) "" else "s"}" else if (bad > 0) "$bad couldn't be made" else "${making.size} torrent${if (making.size == 1) "" else "s"} made", style = MaterialTheme.typography.titleMedium)
                        Text(if (over < making.size) "$over finished. It carries on if you leave." else "Tap to see them", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    if (over < making.size) androidx.compose.material3.CircularProgressIndicator(progress = { (over + (making.firstOrNull { !it.over && it.step != Step.WAITING }?.progress ?: 0f)) / making.size }, modifier = Modifier.size(34.dp), strokeWidth = 4.dp) else Icon(Icons.Rounded.ChevronRight, null, tint = extra.muted)
                }
            }
        }
        if (st.settings.vpnReminder && !hideVpn && net != null && net?.vpn == false && !st.settings.vpnOnly && st.torrents.any { it.seedHere && it.state == SeedState.SEEDING }) item(key = "vpn") {
            Card(accent = extra.warn) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.VpnLock, null, tint = extra.warn); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text("No VPN is on", style = MaterialTheme.typography.titleSmall); Text("People you share with can see your internet address. A VPN shows them its own instead.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                    androidx.compose.material3.IconButton(onClick = { hideVpn = true }) { Icon(Icons.Rounded.Close, "Hide until next time", tint = extra.muted) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text("VPN settings") }
                    TextButton(onClick = { Store.settings { it.copy(vpnReminder = false) } }) { Text("Don't remind me", color = extra.muted) }
                }
            }
        }
        val safe = st.torrents.filter { it.state == SeedState.SEEDING && Safety.level(it, st.settings.safeCopies) == Safety.Level.SAFE }
        if (safe.isNotEmpty()) item(key = "safe") {
            Card(accent = extra.good, onClick = { if (safe.size == 1) nav.navigate("torrent/${safe[0].id}") else { TorrentsView.show = 5; nav.navigate("torrents") } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Verified, null, tint = extra.good); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(if (safe.size == 1) "Safe to stop" else "${safe.size} torrents are safe to stop", style = MaterialTheme.typography.titleSmall); Text(if (safe.size == 1) "${safe[0].name} has ${safe[0].otherCopies} other full copies." else "Enough other people have a full copy of each.", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    Icon(Icons.Rounded.ChevronRight, null, tint = extra.muted)
                }
            }
        }

        if (!ignoringBattery(ctx) && st.torrents.any { it.seedHere }) item {
            Banner("Android may stop seeding in the background to save battery. Allow Seeder Pro to run unrestricted.", 1, action = "Allow") { askIgnoreBattery(ctx) }
        }
        problems.entries.take(2).forEach { (id, msg) ->
            item(key = "p$id") { Banner("${Store.torrent(id)?.name ?: "A torrent"}: $msg", 2, action = "View") { nav.navigate("torrent/$id") } }
        }

        item {
            Card(Modifier.tourTarget("speed"), padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
                    Text("Upload speed", style = MaterialTheme.typography.labelMedium, color = extra.muted)
                    val shown by animateFloatAsState(ses.uploadRate.toFloat(), tween(700), label = "up")
                    Text(Fmt.rate(shown.toLong()), style = MaterialTheme.typography.displaySmall.copy(fontSize = 38.sp))
                }
                SparkGraph(ses.history, Modifier.fillMaxWidth().height(96.dp).padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp).clip(RoundedCornerShape(10.dp)).clickable { nav.navigate("settings") }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Speed, null, tint = extra.muted, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                    Text("${status.power.label.takeIf { running } ?: st.settings.power.label} speed" + (if (running && status.power != st.settings.power) ", ${st.settings.power.label} when it can" else "") + (if (held.isNotEmpty()) " · ${held.size} waiting their turn" else ""), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Connected", if (running) ses.peersTotal.toString() else "–")
                    Stat("Shared in total", Fmt.bytes(st.settings.totalUploaded + ses.unsavedTotal))
                    Stat("DHT nodes", if (running) ses.dhtNodes.toString() else "–")
                }
            }
        }

        item { ConnectCard(running, ses, net, st.settings.portMapping, st.settings.vpnOnly, Modifier.tourTarget("connection")) { nav.navigate("connection") } }

        val subs = st.submissions
        if (subs.isNotEmpty()) item {
            Card(onClick = { nav.navigate("publish") }) {
                Text("Publishing", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                val total = subs.size.coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
                    SubStatus.entries.forEach { s ->
                        val n = subs.count { it.status == s }
                        if (n > 0) Box(Modifier.weight(n.toFloat() / total).fillMaxSize().background(statusColor(s)))
                    }
                }
                Spacer(Modifier.height(12.dp))
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(SubStatus.PUBLISHED, SubStatus.PENDING_MODERATION, SubStatus.NEEDS_ATTENTION, SubStatus.FAILED).forEach { s ->
                        val n = subs.count { it.status == s }
                        if (n > 0) Pill("$n ${s.label.lowercase()}", statusColor(s))
                    }
                }
            }
        }

        if (st.stats.isNotEmpty()) item {
            Card(onClick = { nav.navigate("stats") }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Stat("Today", Fmt.bytes(Stats.sum(st, 1))); Stat("This week", Fmt.bytes(Stats.sum(st, 7))); Stat("Time this week", Fmt.duration(Stats.time(st, 7))) }
            }
        }

        item { SectionTitle("Your torrents", trailing = { if (st.torrents.size > 3) Text("See all", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clickable { nav.navigate("torrents") }) }) }
        if (st.torrents.isEmpty()) item {
            EmptyState("Make your first torrent", "Pick a file or folder. Seeder Pro makes the .torrent and magnet link, then shares it from your phone.", action = "Create a torrent") { nav.navigate("create") }
        }
        items(st.torrents.take(3), key = { it.id }) { t -> TorrentCard(t, live[t.id], problems[t.id]) { nav.navigate("torrent/${t.id}") } }
    }
}

@Composable
fun modeColor(m: Mode): Color = when (m) {
    Mode.OFF -> extra.muted; Mode.PAUSED, Mode.WAITING, Mode.LOCKED -> extra.warn; Mode.READY -> extra.info; Mode.SEEDING -> extra.good
}

/** One clear button: it always says what tapping it will do. */
@Composable
private fun ControlButton(status: SeedStatus, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val (label, icon, filled) = when (status.mode) {
        Mode.OFF -> Triple("Start", Icons.Rounded.PlayArrow, true)
        Mode.PAUSED -> Triple("Resume", Icons.Rounded.PlayArrow, true)
        else -> Triple("Pause", Icons.Rounded.Pause, false)
    }
    val bg = if (filled) Brush.linearGradient(listOf(Color(0xFF2EE6A6), Color(0xFF16B98A)))
    else Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.surfaceContainerHigh))
    val fg = if (filled) Color(0xFF0A0E14) else MaterialTheme.colorScheme.onSurface
    Row(
        modifier.height(46.dp).clip(CircleShape).background(bg).clickable(onClickLabel = label, onClick = onClick)
            .padding(start = 14.dp, end = 18.dp).animateContentSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = fg)
    }
}

/** Says plainly why Seeder is paused or waiting, and what you can do about it. */
@Composable
private fun StatusCard(st: SeedStatus, now: Long, onResume: () -> Unit, onAnyway: () -> Unit, onBackToRules: () -> Unit, onSettings: () -> Unit, onActivity: () -> Unit) {
    val anyway = st.mode == Mode.SEEDING && st.anywayUntil > now
    val col = if (anyway) extra.info else extra.warn
    val icon: ImageVector = when {
        anyway -> Icons.Rounded.PlayArrow
        st.mode == Mode.PAUSED -> Icons.Rounded.PauseCircle
        st.rule == "vpn" -> Icons.Rounded.VpnLock
        st.rule == "wifi" -> Icons.Rounded.Wifi
        else -> Icons.Rounded.HourglassTop
    }
    val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
    Card(accent = col) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(col.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = col) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).animateContentSize()) {
                Text(if (anyway) "Seeding anyway" else st.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                val body = when {
                    anyway -> "Your seeding rules are set aside until ${hm.format(java.util.Date(st.anywayUntil))}. The VPN rule always stays on."
                    st.mode == Mode.PAUSED -> "Since ${hm.format(java.util.Date(st.since))}. Nothing is being sent until you tap Resume."
                    else -> listOfNotNull(st.detail, Rules.why(st.rule)).joinToString(" ")
                }
                Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                anyway -> OutlinedButton(onClick = onBackToRules) { Text("Back to my rules") }
                st.mode == Mode.PAUSED -> FilledTonalButton(onClick = onResume) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Resume") }
                else -> {
                    if (st.canSeedAnyway) FilledTonalButton(onClick = onAnyway) { Text("Seed anyway for 1 hour") }
                    if (st.rule != "online") OutlinedButton(onClick = onSettings) { Text("Settings") }
                }
            }
            OutlinedButton(onClick = onActivity) { Text("Activity") }
        }
    }
}

@Composable
private fun ConnectCard(running: Boolean, ses: uk.jj.seederpro.engine.SessionLive, net: Rules.Conditions?, mappingOn: Boolean, vpnOnly: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val port = if (ses.listenPort > 0) ses.listenPort else TorrentEngine.port(Store.state.value.settings)
    val n = ses.incomingSeen
    val (title, text, col, icon) = when {
        !running -> Quad("Connection check", "Turn seeding on to see whether other people can reach your phone.", extra.muted, Icons.Rounded.Router)
        !ses.listenOk -> Quad("Can't accept connections", "Seeder Pro couldn't open port $port. Pick a new port in Settings > Network, then pause and resume.", extra.bad, Icons.Rounded.Router)
        n > 0 -> Quad("People can reach you", "$n connection${if (n == 1) "" else "s"} came straight in to your phone, so your torrents can spread well.", extra.good, Icons.Rounded.CheckCircle)
        net?.vpn == true -> Quad("Your VPN stops people connecting in", "Seeder Pro still connects out to people, so seeding works, but more slowly. If your VPN offers port forwarding, enter its port in Settings > Network > Listening port." +
            (if (vpnOnly) " Seeder Pro is locked to your VPN." else ""), extra.warn, Icons.Rounded.VpnLock)
        net?.wifi == true && ses.portMapped -> Quad("Your router opened a port", "Port $port is open. Nobody has connected in yet, which is normal for the first few minutes.", extra.info, Icons.Rounded.Router)
        net?.wifi == true && (!mappingOn || ses.portMapFailed) -> Quad("Your router didn't open a port", "Seeder Pro still connects out to people. To let them connect in, turn on UPnP on your router, or forward port $port to this phone." +
            (if (!mappingOn) " \"Open a port on my router\" is off in Settings." else ""), extra.warn, Icons.Rounded.Router)
        net?.wifi == true -> Quad("Checking your router…", "Seeder Pro is asking your router to open port $port so people can connect in.", extra.info, Icons.Rounded.Router)
        else -> Quad("Others may struggle to reach you", "Mobile networks share one address between many phones, so people can't connect in. Seeder Pro still connects out to them. Wi-Fi reaches far more people.", extra.warn, Icons.Rounded.SignalCellularAlt)
    }
    Card(modifier, onClick = onClick, accent = col.copy(alpha = 0.6f)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(col.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = col) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).animateContentSize()) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(text, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            Icon(Icons.Rounded.ChevronRight, "Full connection check", tint = extra.muted)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TorrentCard(t: TorrentRecord, l: Live?, problem: String?, compact: Boolean = false, picked: Boolean? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val status by SeedControl.status.collectAsState()
    val held by TorrentEngine.held.collectAsState()
    val (label, col) = torrentLabel(t, l, problem, status, held[t.id])
    if (compact) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (picked == true) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer).combinedClickable(onLongClickLabel = "Select", onLongClick = onLong, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (picked != null) { Icon(if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (picked) "Selected" else "Not selected", tint = if (picked) MaterialTheme.colorScheme.primary else extra.muted, modifier = Modifier.size(20.dp)) }
            else Box(Modifier.size(9.dp).clip(CircleShape).background(col))
            Spacer(Modifier.width(12.dp))
            Text(t.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
            Text(if (l != null && l.uploadRate > 0) "↑ ${Fmt.rate(l.uploadRate)}" else label, style = MaterialTheme.typography.labelMedium, color = if (l != null && l.uploadRate > 0) extra.good else extra.muted)
        }
        return
    }
    Card(Modifier.shared("card-${t.id}").then(if (onLong != null) Modifier.pointerInput(t.id) { detectTapGestures(onLongPress = { onLong() }, onTap = { onClick() }) } else Modifier), onClick = if (onLong != null) null else onClick, accent = if (picked == true) MaterialTheme.colorScheme.primary else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (picked == true) Icons.Rounded.CheckCircle else if (t.fileCount > 1) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile, if (picked == true) "Selected" else null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${Fmt.bytes(t.totalSize)} · ${t.fileCount} file${if (t.fileCount == 1) "" else "s"} · ratio ${Fmt.ratio(t.uploadedBase + (l?.unsaved ?: 0), t.totalSize)}",
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Pill(label, col, pulse = label == "Checking files")
                if (l != null && l.uploadRate > 0) Text("↑ ${Fmt.rate(l.uploadRate)}", style = MaterialTheme.typography.labelMedium, color = extra.good, modifier = Modifier.padding(top = 4.dp))
                else if (l != null && l.peers > 0) Text("${l.peers} peers", style = MaterialTheme.typography.labelMedium, color = extra.muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (t.tags.isNotEmpty() || t.otherCopies >= 0) Text(listOfNotNull(if (t.otherCopies >= 0) (if (t.otherCopies == 0) "only full copy" else "${t.otherCopies} other full cop${if (t.otherCopies == 1) "y" else "ies"}") else null, t.tags.joinToString("  ") { "#$it" }.ifEmpty { null }).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = if (t.otherCopies == 0) extra.warn else extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, start = 58.dp))
        if (l != null && l.history.any { it > 0 }) SparkGraph(l.history, Modifier.fillMaxWidth().height(36.dp).padding(top = 10.dp))
    }
}

/** The same words for a torrent everywhere: its own state first, then whether all seeding is paused or waiting. */
@Composable
fun torrentLabel(t: TorrentRecord, l: Live?, problem: String?, status: SeedStatus, held: String? = null): Pair<String, Color> = when {
    problem != null -> "Needs attention" to extra.bad
    t.state == SeedState.ELSEWHERE -> "Seeding elsewhere" to MaterialTheme.colorScheme.secondary
    t.state == SeedState.STOPPED -> "Stopped" to extra.muted
    t.state == SeedState.PAUSED -> "Paused" to extra.warn
    status.mode == Mode.OFF -> "Off" to extra.muted
    status.mode == Mode.PAUSED -> "Paused (all)" to extra.warn
    status.mode == Mode.LOCKED -> "Locked" to extra.warn
    status.mode == Mode.WAITING && status.engineHeld -> "Waiting" to extra.warn
    l?.checking == true -> "Checking files" to extra.info
    held != null -> (if (held.startsWith("Waiting")) "In the queue" else "Resting") to extra.info
    else -> "Seeding" to extra.good
}

/** What the Torrents tab is showing. Kept while the app runs, so coming back finds it as it was. */
object TorrentsView {
    var show by mutableStateOf(0)
    var tag by mutableStateOf("")
    var sort by mutableStateOf(0)
    var query by mutableStateOf("")
    var picked by mutableStateOf(setOf<String>())
    val SHOWS = listOf("All", "Seeding", "Paused", "Elsewhere", "Problems", "Safe to stop", "Only copy")
    val SORTS = listOf("Newest first", "Name", "Biggest first", "Most shared", "Best ratio", "Fewest copies first")
    fun clear() { show = 0; tag = ""; query = ""; picked = emptySet() }

    fun apply(all: List<TorrentRecord>, problems: Set<String>, need: Int): List<TorrentRecord> {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        val list = all.filter { t ->
            when (show) {
                1 -> t.state == SeedState.SEEDING && t.seedHere
                2 -> t.state == SeedState.PAUSED || t.state == SeedState.STOPPED
                3 -> t.state == SeedState.ELSEWHERE
                4 -> t.id in problems
                5 -> t.state == SeedState.SEEDING && Safety.level(t, need) == Safety.Level.SAFE
                6 -> t.otherCopies == 0
                else -> true
            } && (tag.isEmpty() || tag in t.tags) && (words.isEmpty() || "${t.name} ${t.tags.joinToString(" ")} ${t.comment} ${t.id}".lowercase().let { x -> words.all { it in x } })
        }
        return when (sort) { 1 -> list.sortedBy { it.name.lowercase() }; 2 -> list.sortedByDescending { it.totalSize }; 3 -> list.sortedByDescending { it.uploadedBase }; 4 -> list.sortedByDescending { it.uploadedBase.toDouble() / it.totalSize.coerceAtLeast(1) }; 5 -> list.sortedBy { if (it.otherCopies < 0) Int.MAX_VALUE else it.otherCopies }; else -> list.sortedByDescending { it.createdAt } }
    }
}

@Composable
fun TorrentsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = uk.jj.seederpro.ui.LocalSnack.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val st by Store.state.collectAsState()
    val live by TorrentEngine.live.collectAsState()
    val problems by TorrentEngine.problems.collectAsState()
    val v = TorrentsView
    var typing by androidx.compose.runtime.remember { mutableStateOf(false) }
    var menu by androidx.compose.runtime.remember { mutableStateOf(false) }
    var naming by androidx.compose.runtime.remember { mutableStateOf(false) }
    var tagging by androidx.compose.runtime.remember { mutableStateOf(false) }
    var deleting by androidx.compose.runtime.remember { mutableStateOf(false) }
    val tags = st.torrents.flatMap { it.tags }.distinct().sortedBy { it.lowercase() }
    if (v.tag.isNotEmpty() && v.tag !in tags) v.tag = ""
    val list = v.apply(st.torrents, problems.keys, st.settings.safeCopies)
    val selecting = v.picked.isNotEmpty()
    fun remember() { val q = v.query.trim(); if (st.settings.rememberSearches && q.length > 1) Store.update { it.copy(searches = (listOf(q) + it.searches.filterNot { o -> o.equals(q, true) }).take(20)) } }
    androidx.activity.compose.BackHandler(selecting) { v.picked = emptySet() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (selecting) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.IconButton(onClick = { v.picked = emptySet() }) { Icon(Icons.Rounded.Close, "Stop selecting") }
            Text("${v.picked.size} selected", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { v.picked = if (v.picked.size == list.size) emptySet() else list.map { it.id }.toSet() }) { Text(if (v.picked.size == list.size) "None" else "All") }
        } else Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Torrents", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Box {
                androidx.compose.material3.IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.Sort, "Sort and view") }
                androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                    v.SORTS.forEachIndexed { i, l -> DropdownMenuItem({ Text(l) }, { v.sort = i; menu = false }, trailingIcon = { if (v.sort == i) Icon(Icons.Rounded.Check, "Chosen") }) }
                    androidx.compose.material3.HorizontalDivider()
                    DropdownMenuItem({ Text("Compact list") }, { Store.settings { it.copy(compactList = !it.compactList) }; menu = false }, trailingIcon = { if (st.settings.compactList) Icon(Icons.Rounded.Check, "On") })
                    DropdownMenuItem({ Text("Save this view") }, { naming = true; menu = false })
                    DropdownMenuItem({ Text("Statistics") }, { menu = false; nav.navigate("stats") }); DropdownMenuItem({ Text("Export") }, { menu = false; nav.navigate("export") })
                }
            }
        }
        if (selecting) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val ids = v.picked.toList()
            fun done(m: String) { v.picked = emptySet(); scope.launch { snack.showSnackbar(m) } }
            AssistChip({ ids.forEach { Creation.resume(ctx, it) }; done("Resumed ${ids.size}") }, { Text("Resume") }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)) })
            AssistChip({ ids.filter { Store.torrent(it)?.state == SeedState.SEEDING }.forEach { Creation.pause(it) }; done("Paused") }, { Text("Pause") }, leadingIcon = { Icon(Icons.Rounded.Pause, null, Modifier.size(18.dp)) })
            AssistChip({ ids.filter { Store.torrent(it)?.state == SeedState.SEEDING }.forEach { Creation.stopSeeding(ctx, it) }; done("Stopped") }, { Text("Stop") }, leadingIcon = { Icon(Icons.Rounded.Stop, null, Modifier.size(18.dp)) })
            AssistChip({ tagging = true }, { Text("Tag") }, leadingIcon = { Icon(Icons.Rounded.Sell, null, Modifier.size(18.dp)) })
            AssistChip({ val l = ids.mapNotNull { Store.torrent(it) }.map { TorrentLinks.shared(it) }; copy(ctx, "Magnet links", l.joinToString("\n") { it.link }); done("${l.size} magnet links copied" + if (l.any { it.trimmed }) ", without your private tracker keys" else "") }, { Text("Copy links") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)) })
            AssistChip({ deleting = true }, { Text("Remove") }, leadingIcon = { Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp), tint = extra.bad) })
        } else {
            androidx.compose.material3.OutlinedTextField(v.query, { v.query = it }, placeholder = { Text("Search names and tags") }, singleLine = true, shape = CircleShape, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp).onFocusChanged { typing = it.isFocused },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { if (v.query.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { v.query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search, autoCorrectEnabled = false), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { remember(); focus.clearFocus() }))
            if (typing && v.query.isEmpty() && st.searches.isNotEmpty()) LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(st.searches) { q -> AssistChip({ v.query = q; focus.clearFocus() }, { Text(q) }, leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(16.dp)) }) }
            }
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cols = @Composable { FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), selectedLabelColor = MaterialTheme.colorScheme.primary) }
                items(st.filters, key = { it.id }) { f -> InputChip(v.query == f.query && v.show == f.show && v.tag == f.tag && v.sort == f.sort, { v.query = f.query; v.show = f.show; v.tag = f.tag; v.sort = f.sort }, { Text(f.name) }, leadingIcon = { Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp)) }, trailingIcon = { Icon(Icons.Rounded.Close, "Remove ${f.name}", Modifier.size(16.dp).clickable { Store.update { s -> s.copy(filters = s.filters.filterNot { it.id == f.id }) } }) }) }
                items(v.SHOWS.indices.toList()) { i -> FilterChip(selected = v.show == i, onClick = { v.show = i }, label = { Text(v.SHOWS[i]) }, colors = cols()) }
                items(tags) { g -> FilterChip(selected = v.tag == g, onClick = { v.tag = if (v.tag == g) "" else g }, label = { Text("#$g") }, colors = cols()) }
            }
        }
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(if (st.settings.compactList) 6.dp else 12.dp)) {
            if (list.isEmpty()) item {
                if (st.torrents.isEmpty()) EmptyState("Nothing here yet", "Torrents you create appear here with their live upload speed and peers.", action = "Create a torrent") { nav.navigate("create") }
                else EmptyState("No torrents match", "Try another search or filter.", action = "Show all") { v.clear() }
            }
            items(list, key = { it.id }) { t ->
                fun flip() { v.picked = if (t.id in v.picked) v.picked - t.id else v.picked + t.id }
                Box(Modifier.animateItem()) { TorrentCard(t, live[t.id], problems[t.id], st.settings.compactList, if (selecting) t.id in v.picked else null, onLong = { flip() }) { if (selecting) flip() else { remember(); nav.navigate("torrent/${t.id}") } } }
            }
            if (st.torrents.isNotEmpty()) item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = extra.muted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${list.size} torrent${if (list.size == 1) "" else "s"}, ${Fmt.bytes(list.sumOf { it.totalSize })}. Hold one to select several.", style = MaterialTheme.typography.labelMedium, color = extra.muted, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
    if (naming) NameDialog("Save this view", listOfNotNull(v.query.ifBlank { null }, v.tag.ifBlank { null }?.let { "#$it" }, v.SHOWS[v.show].takeIf { v.show > 0 }).joinToString(" ").ifEmpty { v.SORTS[v.sort] }, { naming = false }) { n -> Store.update { it.copy(filters = it.filters + SavedFilter(java.util.UUID.randomUUID().toString(), n, v.query, v.show, v.tag, v.sort)) }; naming = false }
    if (tagging) NameDialog("Add a tag", "", { tagging = false }, "Tag") { g -> val ids = v.picked; val new = g.split(',').map { it.trim() }.filter { it.isNotEmpty() }; Store.update { s -> s.copy(torrents = s.torrents.map { if (it.id in ids) it.copy(tags = (it.tags + new).distinct()) else it }) }; tagging = false; v.picked = emptySet() }
    if (deleting) {
        var copies by androidx.compose.runtime.remember { mutableStateOf(true) }
        val ids = v.picked.toList(); val some = ids.any { Store.torrent(it)?.storageMode == StorageMode.COPY }
        val only = ids.count { Store.torrent(it)?.let { t -> t.otherCopies == 0 && t.state == SeedState.SEEDING } == true }
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Remove ${ids.size} torrent${if (ids.size == 1) "" else "s"}?") },
            text = { Column { Text("They stop seeding and leave your list. Your original files aren't touched." + if (only > 0) " You have the only full copy of $only of them." else ""); if (some) Row(verticalAlignment = Alignment.CenterVertically) { androidx.compose.material3.Checkbox(copies, { copies = it }); Text("Also delete their private copies") } } },
            confirmButton = { TextButton(onClick = { deleting = false; v.picked = emptySet(); scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ids.forEach { Creation.delete(ctx.applicationContext, it, copies) } } } }) { Text("Remove", color = extra.bad) } }, dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
    }
}

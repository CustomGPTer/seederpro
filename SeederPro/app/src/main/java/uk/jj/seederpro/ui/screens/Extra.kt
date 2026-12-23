// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.service.Mode
import uk.jj.seederpro.service.Rules
import uk.jj.seederpro.service.SeedControl
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.Pill
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.theme.extra
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Every pause, resume and short drop-out, with the reason, so it's never a mystery why seeding stopped. */
@Composable
fun ActivityScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val st by Store.state.collectAsState()
    val status by SeedControl.status.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val time = remember { SimpleDateFormat("HH:mm", Locale.UK) }
    val dayFmt = remember { SimpleDateFormat("EEEE d MMMM", Locale.UK) }
    Page("Seeding activity", nav, actions = {
        if (st.events.isNotEmpty()) IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear the activity log") }
    }) {
        item {
            Card(accent = modeColor(status.mode)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(when (status.mode) { Mode.OFF -> "Off"; Mode.PAUSED -> "Paused"; Mode.WAITING -> "Waiting"; Mode.LOCKED -> "Locked"; Mode.READY -> "On"; Mode.SEEDING -> "Seeding" }, modeColor(status.mode))
                    Spacer(Modifier.width(10.dp))
                    Text(status.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                }
                status.detail?.let { Gap(6); Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                Gap(10)
                Text("Seeder Pro only pauses on its own when one of your rules says so (Wi-Fi only, charging, battery, seeding times, data limits, the heat guard or VPN only) and it has lasted ${Rules.GRACE_MS / 1000} seconds. Shorter drop-outs are ignored and listed here.",
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (status.mode == Mode.PAUSED || status.mode == Mode.OFF) {
                    Gap(10)
                    FilledTonalButton(onClick = { if (status.mode == Mode.OFF) SeedControl.start(ctx) else SeedControl.resume(ctx) }) { Text(if (status.mode == Mode.OFF) "Start seeding" else "Resume") }
                }
            }
        }
        if (st.events.isEmpty()) item { EmptyState("Nothing yet", "Pauses, resumes and connection drop-outs will be listed here with the reason for each.") }
        var lastDay = ""
        st.events.forEach { e ->
            val d = dayLabel(e.at, dayFmt)
            if (d != lastDay) { lastDay = d; item(key = "d$d${e.at}") { SectionTitle(d) } }
            item(key = "e${e.at}${e.text.hashCode()}") {
                val (icon, col) = when (e.kind) {
                    1 -> Icons.Rounded.HourglassTop to extra.warn
                    2 -> Icons.Rounded.PlayCircle to extra.good
                    3 -> Icons.Rounded.PauseCircle to extra.warn
                    else -> Icons.Rounded.Info to extra.info
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(col.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = col, modifier = Modifier.size(18.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Text(e.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(top = 6.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(time.format(Date(e.at)), style = MaterialTheme.typography.labelMedium, color = extra.muted, modifier = Modifier.padding(top = 7.dp))
                }
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear the activity log?") },
        text = { Text("This removes the list of past pauses and resumes. Seeding isn't affected.") },
        confirmButton = { TextButton(onClick = { Store.update { it.copy(events = emptyList()) }; confirmClear = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

private fun dayLabel(at: Long, f: SimpleDateFormat): String {
    val c = Calendar.getInstance(); val today = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
    c.timeInMillis = at; val d = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
    return when (today - d) { 0 -> "Today"; 1 -> "Yesterday"; else -> f.format(Date(at)) }
}

/** A plain-English check of everything that decides whether other people can reach this phone. */
@Composable
fun ConnectionScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val ses by TorrentEngine.sessionLive.collectAsState()
    val status by SeedControl.status.collectAsState()
    val now = rememberNow(2000)
    val net = remember(now) { runCatching { Rules.read(ctx) }.getOrNull() }
    val s = st.settings
    val running = status.mode != Mode.OFF
    val port = if (ses.listenPort > 0) ses.listenPort else TorrentEngine.port(s)
    var portDialog by remember { mutableStateOf(false) }

    Page("Connection check", nav) {
        if (!running) item {
            Card {
                Text("Seeder Pro is off", style = MaterialTheme.typography.titleMedium)
                Text("Turn seeding on to run the check. Nothing is sent until you have something to seed.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(10)
                FilledTonalButton(onClick = { SeedControl.start(ctx) }) { Text("Start seeding") }
            }
        }
        item { SectionTitle("Your connection") }
        item {
            Card {
                val kind = when { net == null -> "Unknown"; net.vpn && net.wifi -> "VPN over Wi-Fi"; net.vpn && net.cellular -> "VPN over mobile data"; net.vpn -> "VPN"; net.wifi -> "Wi-Fi"; net.cellular -> "Mobile data"; else -> "Not connected" }
                CheckRow(if (net?.online == true) Ok.GOOD else Ok.BAD, "Network: $kind", if (net?.online == true) "Connected to the internet." else "No internet connection at the moment. Seeding carries on by itself when it's back.")
                if (s.vpnOnly) CheckRow(if (net?.vpn == true) Ok.GOOD else Ok.BAD, "Locked to your VPN",
                    if (net?.vpn == true) "Seed only when a VPN is on: every connection goes through the VPN. If it drops, nothing can go out another way."
                    else "Seed only when a VPN is on: your VPN is off, so Seeder Pro is waiting. Turn your VPN on to carry on.")
                else CheckRow(Ok.INFO, "Not locked to a VPN", if (net?.vpn == true) "Your VPN is on, but if it drops, seeding carries on without it. Turn on \"Seed only when a VPN is on\" in Settings > Privacy to stop that." else "People you share with can see your internet address. See Help centre > Privacy and safety for what that means.")
                CheckRow(if (!running) Ok.INFO else if (ses.listenOk) Ok.GOOD else Ok.BAD, "Listening on port $port",
                    if (!running) "Seeder Pro listens for connections while it's on." else if (ses.listenOk) "Ready for incoming connections." else "Seeder Pro couldn't open this port. Pick another below, then pause and resume.")
            }
        }
        item { SectionTitle("Can people connect in?") }
        item {
            Card {
                CheckRow(if (ses.incomingSeen > 0) Ok.GOOD else Ok.WARN, if (ses.incomingSeen > 0) "Yes: ${ses.incomingSeen} came in" else "No one has connected in yet",
                    if (ses.incomingSeen > 0) "People can reach your phone directly. That's the best result." else "That's normal for the first few minutes, and with mobile data or a VPN it may never happen. Seeder Pro still connects out to people.")
                val routerText = when {
                    net?.wifi != true || net.vpn -> "Only works on home Wi-Fi without a VPN."
                    !s.portMapping -> "\"Open a port on my router\" is off in Settings > Network."
                    ses.portMapped -> "Your router opened port $port for Seeder Pro."
                    ses.portMapFailed -> "Your router didn't answer. Turn on UPnP in your router's settings, or forward port $port to this phone by hand."
                    else -> "Asking your router…"
                }
                CheckRow(when { ses.portMapped -> Ok.GOOD; net?.wifi == true && !net.vpn && s.portMapping && !ses.portMapFailed -> Ok.INFO; else -> Ok.WARN }, "Router port opening", routerText)
                if (net?.vpn == true) CheckRow(Ok.INFO, "VPN port forwarding", "Most VPNs block incoming connections. Some (for example Proton VPN on paid plans) give you a forwarded port. If yours does, set it as Seeder Pro's listening port below.")
            }
        }
        item { SectionTitle("Finding people") }
        item {
            Card {
                CheckRow(if (ses.dhtNodes >= 20) Ok.GOOD else if (running) Ok.WARN else Ok.INFO, "DHT: ${if (running) "${ses.dhtNodes} nodes" else "off"}",
                    "The DHT is the shared address book that lets people find you without a tracker. A few dozen nodes or more is healthy; it grows over the first minutes.")
                CheckRow(Ok.INFO, "Address people see", ses.externalIp?.let { "$it, as reported by other torrent apps. With a VPN this should be your VPN's address, not your home one." } ?: "Not known yet. Other torrent apps report it once they've seen you.")
                Gap(6)
                OutlinedButton(onClick = { TorrentEngine.reannounceAll(); scope.launch { snack.showSnackbar("Told trackers and the DHT you're here") } }, enabled = running) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Announce again")
                }
            }
        }
        item {
            Card {
                Text("Listening port", style = MaterialTheme.typography.titleMedium)
                Text("Seeder Pro picked port $port at random, because common torrent ports are often slowed or blocked. Change it if your VPN or router forwards a particular port to you.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(10)
                FilledTonalButton(onClick = { portDialog = true }) { Text("Change port") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { nav.navigate("helptopic/connections") }) { Icon(Icons.Rounded.HelpOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Connections and VPNs explained") }
            }
        }
    }
    if (portDialog) PortDialog(port) { portDialog = false }
}

private enum class Ok { GOOD, WARN, BAD, INFO }

@Composable
private fun CheckRow(ok: Ok, title: String, text: String) {
    val (icon, col) = when (ok) {
        Ok.GOOD -> Icons.Rounded.CheckCircle to extra.good
        Ok.WARN -> Icons.Rounded.WarningAmber to extra.warn
        Ok.BAD -> Icons.Rounded.Cancel to extra.bad
        Ok.INFO -> Icons.Rounded.Info to extra.info
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = col, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
    }
}

/** Lets you set the listening port, for example one your VPN forwards to you, or pick a new random one. */
@Composable
fun PortDialog(current: Int, onDone: () -> Unit) {
    var v by remember { mutableStateOf(current.toString()) }
    val n = v.toIntOrNull()
    val ok = n != null && n in 1024..65535
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Listening port") },
        text = {
            Column {
                Text("A number from 1024 to 65535. If your VPN or router forwards a port to this phone, enter that number. The change applies straight away.", style = MaterialTheme.typography.bodySmall)
                Gap(10)
                OutlinedTextField(v, { t -> v = t.filter { it.isDigit() }.take(5) }, singleLine = true, isError = v.isNotEmpty() && !ok,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    supportingText = { if (v.isNotEmpty() && !ok) Text("Use a number from 1024 to 65535") })
                TextButton(onClick = { v = (20000..59999).random().toString() }) { Text("Pick a random port") }
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { Store.settings { it.copy(listenPort = n!!) }; Store.logEvent("Listening port changed to $n", 0); onDone() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

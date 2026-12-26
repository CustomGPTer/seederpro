// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import uk.jj.seederpro.engine.plain
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.seederpro.data.Backup
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.WatchFolder
import uk.jj.seederpro.engine.Copies
import uk.jj.seederpro.engine.Creation
import uk.jj.seederpro.engine.FolderWatchWorker
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.engine.label
import uk.jj.seederpro.publish.Sites
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.BigOption
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Expandable
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.HexMark
import uk.jj.seederpro.ui.components.PrimaryButton
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.SettingRow
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.theme.extra
import java.io.File
import java.util.UUID

@Composable
fun OnboardingScreen() {
    val ctx = LocalContext.current
    var page by remember { mutableIntStateOf(0) }
    var understood by remember { mutableStateOf(false) }
    var seedHere by remember { mutableStateOf(true) }
    var allFiles by remember { mutableStateOf(PathResolver.hasAllFiles()) }
    var battery by remember { mutableStateOf(ignoringBattery(ctx)) }
    var alerts by remember { mutableStateOf(notificationsOn(ctx)) }
    val notif = rememberNotificationAsk { alerts = it }
    LifecycleResumeEffect(Unit) { allFiles = PathResolver.hasAllFiles(); battery = ignoringBattery(ctx); alerts = notificationsOn(ctx); onPauseOrDispose {} }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(22.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { i -> Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (i <= page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)) }
        }
        AnimatedContent(page, transitionSpec = { (slideInHorizontally(tween(340)) { it / 3 } + fadeIn()).togetherWith(slideOutHorizontally(tween(260)) { -it / 3 } + fadeOut()) }, label = "ob", modifier = Modifier.weight(1f)) { p ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (p) {
                    0 -> {
                        HexMark(Modifier.size(88.dp).align(Alignment.CenterHorizontally))
                        Gap(8)
                        Text("Share anything as a torrent", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        Text("Pick files or folders. Seeder Pro makes the torrents, seeds them from your phone, tells you when it's safe to stop, and helps you list them on torrent sites.", style = MaterialTheme.typography.bodyLarge, color = extra.muted, textAlign = TextAlign.Center)
                        Gap(8)
                        Feature(Icons.Rounded.Hive, "Made on your phone", "Valid torrents built by libtorrent, the engine behind most torrent apps.")
                        Feature(Icons.Rounded.CloudUpload, "Honest publishing", "Seeder Pro shows exactly which sites it can publish to and how. Nothing is faked.")
                        Feature(Icons.Rounded.Shield, "Private by design", "No ads, analytics or tracking. An encrypted library, anonymous torrents, and a check for personal details before you share.")
                    }
                    1 -> {
                        Icon(Icons.Rounded.Visibility, null, tint = extra.warn, modifier = Modifier.size(56.dp).align(Alignment.CenterHorizontally))
                        Text("What other people can see", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        Card {
                            Text("Sharing with BitTorrent is public. Anyone in the swarm can see:", style = MaterialTheme.typography.bodyMedium)
                            Gap(8)
                            listOf("Your IP address (roughly where you are and who your internet provider is)", "Which torrents you are sharing", "That you use a libtorrent-based app (Seeder Pro doesn't name itself to them)").forEach {
                                Row(Modifier.padding(vertical = 3.dp)) { Text("•  ", color = extra.warn); Text(it, style = MaterialTheme.typography.bodyMedium) }
                            }
                            Gap(8)
                            Text("Seeder Pro does not make you anonymous. Connection encryption only hides the type of traffic from your provider. A VPN changes the address peers see. Only share things you have the right to share.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        }
                        Row(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).toggleable(understood, role = androidx.compose.ui.semantics.Role.Checkbox) { understood = it }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(understood, null); Spacer(Modifier.width(12.dp)); Text("I understand") }
                    }
                    2 -> {
                        Text("How will you use it?", style = MaterialTheme.typography.headlineMedium)
                        Text("You can change this any time, and for each torrent.", style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                        BigOption("Create and seed", "Make torrents and share them from this phone.", Icons.Rounded.CloudSync, seedHere) { seedHere = true }
                        BigOption("Create only", "Make torrents here and seed them on a computer or another device.", Icons.Rounded.Build, !seedHere) { seedHere = false }
                    }
                    else -> {
                        Text("A few permissions", style = MaterialTheme.typography.headlineMedium)
                        Text("All optional. Seeder Pro explains each one and works without them, with fewer options.", style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                        if (Build.VERSION.SDK_INT >= 33) Card {
                            SettingRow("Notifications", if (alerts) "Allowed" else "Shows seeding status with Pause and Stop buttons, and tells you when a listing needs you.", Icons.Rounded.Notifications,
                                onClick = if (alerts) null else notif, trailing = if (alerts) ({ Icon(Icons.Rounded.CheckCircle, null, tint = extra.good) }) else null)
                        }
                        Card {
                            SettingRow("All files access", if (allFiles) "Allowed" else "Lets Seeder Pro seed files where they are without copying them, and watch folders.", Icons.Rounded.FolderOpen,
                                onClick = if (allFiles) null else ({ askAllFiles(ctx) }), trailing = if (allFiles) ({ Icon(Icons.Rounded.CheckCircle, null, tint = extra.good) }) else null)
                        }
                        Card {
                            SettingRow("Run in the background", if (battery) "Allowed" else "Stops Android pausing seeding when the screen is off.", Icons.Rounded.BatteryChargingFull,
                                onClick = if (battery) null else ({ askIgnoreBattery(ctx) }), trailing = if (battery) ({ Icon(Icons.Rounded.CheckCircle, null, tint = extra.good) }) else null)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (page > 0) TextButton(onClick = { page-- }) { Text("Back") }
            Spacer(Modifier.weight(1f))
            PrimaryButton(if (page == 3) "Start" else "Continue", enabled = page != 1 || understood) {
                if (page < 3) page++ else Store.settings { it.copy(onboarded = true, defaultSeedHere = seedHere) }
            }
        }
    }
}

@Composable
private fun Feature(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, style = MaterialTheme.typography.titleSmall); Text(text, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
    }
}

@Composable
fun StorageScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val copies = st.torrents.filter { it.storageMode == StorageMode.COPY }
    val root = remember { PathResolver.appStorageRoot(ctx) }
    var used by remember { mutableStateOf(-1L) }
    var exporting by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(copies.size) { used = withContext(Dispatchers.IO) { Copies.used(ctx) } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val id = exporting ?: return@rememberLauncherForActivityResult
        val t = Store.torrent(id) ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val dest = DocumentFile.fromTreeUri(ctx, uri)!!
                    val dirs = HashMap<String, DocumentFile>().apply { put("", dest) }
                    fun dir(p: String): DocumentFile = dirs.getOrPut(p) { dir(p.substringBeforeLast('/', "")).createDirectory(p.substringAfterLast('/'))!! }
                    Copies.export(ctx, t) { path, open -> val d = dir(path.substringBeforeLast('/', "")).createFile("application/octet-stream", path.substringAfterLast('/'))!!; ctx.contentResolver.openOutputStream(d.uri)!!.use { o -> open().use { it.copyTo(o) } } }
                }.isSuccess
            }
            snack.showSnackbar(if (ok) "Exported ${t.name}. The exported files aren't encrypted." else "Export failed. Check there's enough space.")
        }
    }
    Page("Private copies", nav) {
        item {
            Card {
                Text(if (used < 0) "Measuring…" else Fmt.bytes(used), style = MaterialTheme.typography.displaySmall)
                Text("used by private copies${if (st.settings.copiesLimitMb > 0) " of your ${Fmt.bytes(st.settings.copiesLimitMb * 1_048_576L)} limit" else ""} · ${Fmt.bytes(PathResolver.freeBytes(root))} free on this phone", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(10)
                Text("Private copies sit in Seeder Pro's own storage, where USB, file managers and other apps can't see them. They're deleted if you uninstall Seeder Pro, so export anything you want to keep. They aren't part of a backup.", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (copies.isEmpty()) item { EmptyState("No private copies", "Torrents made with a private copy appear here.") }
        copies.forEach { t ->
            item(key = t.id) {
                Card {
                    Text(t.name, style = MaterialTheme.typography.titleSmall)
                    Text("${Fmt.bytes(t.totalSize)} · ${t.fileCount} file${if (t.fileCount == 1) "" else "s"}${if (t.sealed) " · encrypted" else ""}", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    Gap(10)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { exporting = t.id; export.launch(null) }) { Icon(Icons.Rounded.Upload, null); Spacer(Modifier.width(6.dp)); Text("Export") }
                        OutlinedButton(onClick = { confirm = t.id }) { Icon(Icons.Rounded.Delete, null, tint = extra.bad); Spacer(Modifier.width(6.dp)); Text("Delete copy", color = extra.bad) }
                    }
                }
            }
        }
    }
    confirm?.let { id -> Store.torrent(id)?.let { t -> DeleteDialog(ctx, t) { confirm = null } } }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun FoldersScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val s = st.settings
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let { PathResolver.treeToPath(ctx, it) } ?: return@rememberLauncherForActivityResult
        val existing = File(path).listFiles()?.associate { it.name to PathResolver.sizeOf(it) } ?: emptyMap()
        Store.update { it.copy(watchFolders = it.watchFolders + WatchFolder(UUID.randomUUID().toString(), path, known = existing), settings = it.settings.copy(monitorEnabled = true)) }
        FolderWatchWorker.schedule(ctx)
        scope.launch { snack.showSnackbar("Watching ${File(path).name}. Files already there are left alone.") }
    }
    Page("Watched folders", nav) {
        item {
            Card {
                Text("Seeder Pro checks these folders about every 15 minutes. New files and folders become torrents once they've stopped changing for a minute, so half-copied files are never used.", style = MaterialTheme.typography.bodySmall)
                Gap(6)
                SwitchRow("Watching on", null, s.monitorEnabled) { v -> Store.settings { it.copy(monitorEnabled = v) }; FolderWatchWorker.schedule(ctx) }
            }
        }
        if (!PathResolver.hasAllFiles()) item { BannerIfNoAllFiles("Android only lets apps watch folders with All files access.") }
        st.watchFolders.forEach { wf ->
            item(key = wf.id) {
                Card {
                    Text(wf.label(), style = MaterialTheme.typography.titleMedium)
                    Text(wf.path, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    Gap(8)
                    Text("When something new arrives", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!wf.autoPublish, { edit(wf.id) { it.copy(autoPublish = false) } }, { Text("Review first") })
                        FilterChip(wf.autoPublish, { edit(wf.id) { it.copy(autoPublish = true) } }, { Text("Publish automatically") })
                    }
                    if (wf.autoPublish) {
                        Text("Automatic sites are submitted straight away. Assisted sites are queued for you to finish.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        Gap(4)
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Sites.publishable.forEach { site ->
                                FilterChip(site.id in wf.siteIds, { edit(wf.id) { w -> w.copy(siteIds = if (site.id in w.siteIds) w.siteIds - site.id else w.siteIds + site.id) } }, { Text(site.name) })
                            }
                        }
                    }
                    if (st.presets.isNotEmpty()) {
                        Gap(4)
                        Text("Preset", style = MaterialTheme.typography.titleSmall)
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(wf.presetId == null, { edit(wf.id) { it.copy(presetId = null) } }, { Text("My usual settings") })
                            st.presets.forEach { p -> FilterChip(wf.presetId == p.id, { edit(wf.id) { it.copy(presetId = p.id) } }, { Text(p.name) }) }
                        }
                    }
                    Gap(4)
                    Text("Template", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        st.templates.forEach { t -> FilterChip((wf.templateId ?: st.templates.first().id) == t.id, { edit(wf.id) { it.copy(templateId = t.id) } }, { Text(t.name) }) }
                    }
                    SwitchRow("Seed on this phone", null, wf.seedHere) { v -> edit(wf.id) { it.copy(seedHere = v) } }
                    Row {
                        TextButton(onClick = { FolderWatchWorker.scanSoon(ctx); scope.launch { snack.showSnackbar("Checking now") } }) { Text("Check now") }
                        TextButton(onClick = { Store.update { it.copy(watchFolders = it.watchFolders.filterNot { w -> w.id == wf.id }) }; FolderWatchWorker.schedule(ctx) }) { Text("Stop watching", color = extra.bad) }
                    }
                    if (wf.pending.isNotEmpty()) Text("Waiting for ${wf.pending.size} item${if (wf.pending.size == 1) "" else "s"} to finish copying.", style = MaterialTheme.typography.bodySmall, color = extra.info)
                }
            }
        }
        item { PrimaryButton("Add a folder", Modifier.fillMaxWidth(), enabled = PathResolver.hasAllFiles(), icon = Icons.Rounded.CreateNewFolder) { add.launch(null) } }
    }
}

private fun edit(id: String, block: (WatchFolder) -> WatchFolder) = Store.update { s -> s.copy(watchFolders = s.watchFolders.map { if (it.id == id) block(it) else it }) }

@Composable
fun PrivacyScreen(nav: NavHostController) {
    Page("Privacy", nav) {
        item { Para(Icons.Rounded.Visibility, "What peers can see", "When you seed, everyone downloading the same torrent can see your IP address and port, and which torrents you're sharing. Seeder Pro shows up as a standard libtorrent app, like many others, rather than naming itself. Your IP address shows roughly where you are and who your internet provider is. Seeder Pro cannot hide this and does not claim to make you anonymous.") }
        item { Para(Icons.Rounded.VpnLock, "VPNs", "A VPN replaces the address peers see with the VPN's. Turn on \"Seed only when a VPN is on\" in Settings: Seeder Pro then locks every connection to the VPN, so if it drops nothing can go out over your normal connection.") }
        item { Para(Icons.Rounded.Lock, "Encrypted connections", "Seeder Pro prefers BitTorrent's built-in connection encryption. It makes the traffic harder for your provider to recognise. It does not hide who you are from peers.") }
        item { Para(Icons.Rounded.PhoneAndroid, "What stays on this phone", "Your torrents, .torrent files, listings, publishing history, site logins and settings are kept in one library encrypted with AES-256. Its key is random and sealed by your phone's secure hardware (Android Keystore). With the lock on, the key also needs your PIN or password, so nobody can open the library without it, even with the phone in their hands. Site sessions from the publishing browser are kept in Seeder Pro's private storage, which Android encrypts, and you can have them forgotten each time the app locks. Nothing is uploaded to any server run for Seeder Pro; there isn't one.") }
        item { Para(Icons.Rounded.PersonSearch, "What your files give away", "Photos can hold where they were taken, and documents can hold your name. Seeder Pro looks for these before making a torrent and can clean a private copy. It covers common photo, video, PDF and Office files. It can't find everything, such as a face in a picture or your name in a file's text.") }
        item { Para(Icons.Rounded.Fingerprint, "Anonymous torrents", "New torrents don't say which app made them or when, unless you switch that on in Settings. Release proofs do link your releases to each other, so they're off unless you choose them.") }
        item { Para(Icons.Rounded.Block, "No ads, analytics or tracking", "Seeder Pro has no adverts, no analytics, no crash reporting and no tracking code. Its publishing browser blocks common ad and tracking networks found on torrent sites.") }
        item { Para(Icons.Rounded.Public, "Connections Seeder Pro makes", "Only these: BitTorrent peers, the trackers in your torrents, the DHT, the sites you open in the publishing browser, archive.org if you use automatic publishing there, your own published pages if \"Watch my listings\" is on, computers you add yourself, and torusapps.com to see whether there's a newer version when you open Settings. The publishing browser uses Android's Safe Browsing check to warn about dangerous pages, which shares partial page fingerprints with Google.") }
        item {
            val ctx = LocalContext.current
            Card {
                SettingRow("Seeder Pro's privacy policy", "torusapps.com/seederpro/privacy", Icons.Rounded.Policy, onClick = { openUrl(ctx, SITE_APP + "privacy/") })
                SettingRow("Torus Apps privacy statement", "torusapps.com/privacy", Icons.Rounded.Shield, onClick = { openUrl(ctx, SITE_HOME + "/privacy/") })
            }
        }
        item { Para(Icons.Rounded.Gavel, "Your responsibility", "Only share files you own or have permission to share. In the UK, sharing copyrighted material without permission is unlawful under the Copyright, Designs and Patents Act 1988.") }
    }
}

@Composable
private fun Para(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    Card {
        Row {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column { Text(title, style = MaterialTheme.typography.titleMedium); Gap(4); Text(text, style = MaterialTheme.typography.bodyMedium, color = extra.muted) }
        }
    }
}

@Composable
fun BackupScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var restorePass by remember { mutableStateOf("") }
    var withSettings by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Saving your backup"
        scope.launch {
            val ok = withContext(Dispatchers.IO) { var opened = false; runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { opened = true; Backup.write(it, pass.toCharArray(), Store.state.value, Store::torrentBytes, Store::image, Store::proof) } }.onFailure { removeFailed(ctx, uri, opened) } }
            busy = null; snack.showSnackbar(if (ok.isSuccess) "Backup saved. Keep the passphrase safe: nobody can open it without it." else "Couldn't save the backup. ${ok.exceptionOrNull()?.message.orEmpty()}")
            if (ok.isSuccess) { pass = ""; pass2 = "" }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Opening the backup"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Backup.merge(ctx.contentResolver.openInputStream(uri)!!.use { Backup.read(it, restorePass.toCharArray()) }, withSettings) } }
            busy = null; snack.showSnackbar(r.fold({ "Restored. ${if (it == 0) "No new torrents" else "$it torrent${if (it == 1) "" else "s"} added"}." }, { it.plain("That backup couldn't be opened.") }))
            if (r.isSuccess) restorePass = ""
        }
    }
    Page("Encrypted backup", nav) {
        busy?.let { b -> item { Card { Row(verticalAlignment = Alignment.CenterVertically) { androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp); Spacer(Modifier.width(14.dp)); Text("$b…") } } } }
        item {
            Card {
                Text("Make a backup", style = MaterialTheme.typography.titleMedium)
                Text("Saves your .torrent files, listings and their images, templates, presets, publishing history, statistics, release key and settings. It's locked with a passphrase of its own, separate from the app's lock. Site and computer passwords are never included, and neither are the files you share.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(10)
                SecretField(pass, { pass = it }, "Passphrase", false)
                if (pass.isNotEmpty()) StrengthLine(pass, backup = true)
                Gap(6)
                SecretField(pass2, { pass2 = it }, "Type it again", false)
                Gap(10)
                PrimaryButton("Save backup", Modifier.fillMaxWidth(), enabled = busy == null && pass.length >= 8 && pass == pass2) { save.launch("SeederPro_${java.time.LocalDate.now()}.spbackup") }
                if (pass.isNotEmpty() && pass.length < 8) Text("Use at least 8 characters.", style = MaterialTheme.typography.bodySmall, color = extra.warn)
                else if (pass2.isNotEmpty() && pass != pass2) Text("The two don't match yet.", style = MaterialTheme.typography.bodySmall, color = extra.warn)
            }
        }
        item {
            Card {
                Text("Restore", style = MaterialTheme.typography.titleMedium)
                Text("Adds what's in the backup to what's already here. Nothing is deleted. Restored torrents check their files before seeding. Ones that used a private copy come back without their files.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(10)
                SecretField(restorePass, { restorePass = it }, "Backup passphrase", false)
                SwitchRow("Restore settings too", "Your lock isn't changed", withSettings) { withSettings = it }
                Gap(6)
                OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = busy == null && restorePass.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Choose backup file") }
            }
        }
    }
}

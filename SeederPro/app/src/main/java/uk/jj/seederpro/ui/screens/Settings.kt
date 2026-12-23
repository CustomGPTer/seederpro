// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import uk.jj.seederpro.BuildConfig
import uk.jj.seederpro.data.BatterySaver
import uk.jj.seederpro.data.Power
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.Trackers
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.HexMark
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.SettingRow
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.theme.extra

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val st by Store.state.collectAsState()
    val s = st.settings
    val lockOn by uk.jj.seederpro.security.AppLock.password.collectAsState()
    var limitDialog by remember { mutableStateOf<Int?>(null) }
    var portDialog by remember { mutableStateOf(false) }
    var ultra by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(false) }
    var alerts by remember { mutableStateOf(notificationsOn(ctx)) }
    var bat by remember { mutableStateOf(ignoringBattery(ctx)) }
    val notifPerm = rememberNotificationAsk { alerts = it }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { alerts = notificationsOn(ctx); bat = ignoringBattery(ctx); onPauseOrDispose {} }
    rememberNow(2000)
    var newer by remember { mutableStateOf<String?>(null) }
    var vpn by remember { mutableStateOf<Boolean?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        newer = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uk.jj.seederpro.engine.UpdateCheck.check(BuildConfig.VERSION_CODE) }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { vpn = runCatching { uk.jj.seederpro.service.Rules.read(ctx).vpn }.getOrNull(); kotlinx.coroutines.delay(4000) } }
    fun set(f: (uk.jj.seederpro.data.Settings) -> uk.jj.seederpro.data.Settings) = Store.settings(f)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { SectionTitle("Privacy") }
            item {
                Card {
                    SettingRow(if (vpn == true) "VPN is on" else "No VPN found", if (vpn == true) "People you share with see your VPN's address, not yours" else "People you share with can see your internet address", if (vpn == true) Icons.Rounded.VpnLock else Icons.Rounded.VpnKeyOff, trailing = { androidx.compose.material3.Icon(if (vpn == true) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber, null, tint = if (vpn == true) extra.good else extra.warn) })
                    SwitchRow("Remind me when there's no VPN", "A note on the home screen that you can dismiss", s.vpnReminder, Icons.Rounded.NotificationsActive) { v -> set { it.copy(vpnReminder = v) } }
                    SwitchRow("Seed only when a VPN is on", "Locks every connection to your VPN. If it drops, nothing can go out another way and seeding waits for it.", s.vpnOnly, Icons.Rounded.Lock) { v -> set { it.copy(vpnOnly = v) }; Store.logEvent(if (v) "\"Seed only when a VPN is on\" switched on" else "\"Seed only when a VPN is on\" switched off", 0) }
                    SwitchRow("Keep names out of notifications", "Notifications say how many, not which", s.hideDetails, Icons.Rounded.VisibilityOff) { v -> set { it.copy(hideDetails = v) } }
                    SettingRow("What other people can see", "Plain-English privacy guide", Icons.Rounded.Visibility, onClick = { nav.navigate("privacy") })
                }
            }

            item { SectionTitle("Security") }
            item {
                Card(accent = if (lockOn) extra.good else null) {
                    SettingRow(if (lockOn) "Locked with a ${uk.jj.seederpro.security.AppLock.word}" else "Turn on the lock", if (lockOn) "Auto-lock, fingerprint, erase after 10 and lock now" else "PIN or password, with fingerprint or face. Your library is always encrypted either way.", Icons.Rounded.Fingerprint, onClick = { nav.navigate("security") })
                }
            }

            item { SectionTitle("Seeding") }
            item {
                Card {
                    Text("Speed", style = MaterialTheme.typography.titleSmall)
                    Text("How hard Seeder Pro works: how many people can connect, and how many torrents run at once.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    Gap(8)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Power.entries.forEach { p -> FilterChip(s.power == p, { if (p == Power.ULTRA && s.power != p) ultra = true else set { it.copy(power = p) } }, { Text(p.label) }) }
                    }
                    Text("${s.power.about}. Up to ${s.power.connections} people and ${s.power.torrents} torrents.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    if (s.power == Power.ULTRA) SwitchRow("Ultra only on Wi-Fi while charging", "Drops to Extra fast at other times", s.ultraGuard, Icons.Rounded.ElectricBolt) { v -> set { it.copy(ultraGuard = v) } }
                    SwitchRow("Heat guard", "Slows down when the phone is warm and pauses when it's hot", s.heatGuard, Icons.Rounded.Thermostat) { v -> set { it.copy(heatGuard = v) } }
                }
            }
            item {
                Card {
                    Text("When to seed", style = MaterialTheme.typography.titleSmall)
                    Text("Every rule is optional. Leave them all off to seed whenever you're online.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    SwitchRow("Wi-Fi only", "Pause on mobile data", s.wifiOnly, Icons.Rounded.Wifi) { v -> set { it.copy(wifiOnly = v) } }
                    SwitchRow("Only while charging", null, s.chargingOnly, Icons.Rounded.BatteryChargingFull) { v -> set { it.copy(chargingOnly = v) } }
                    SettingRow("Minimum battery", if (s.minBattery == 0) "Off" else "Pause below ${s.minBattery}% when not charging", Icons.Rounded.BatteryStd)
                    Slider(s.minBattery.toFloat(), { v -> set { it.copy(minBattery = (v / 5).toInt() * 5) } }, valueRange = 0f..90f, steps = 17)
                    SettingRow("When Battery Saver is on", s.batterySaver.label, Icons.Rounded.BatterySaver, onClick = { val next = BatterySaver.entries[(s.batterySaver.ordinal + 1) % BatterySaver.entries.size]; set { it.copy(batterySaver = next) } })
                    SettingRow("Seeding times", if (!s.scheduleEnabled) "Any time" else if (s.scheduleStart == s.scheduleEnd) "All day on chosen days" else "${Fmt.hm(s.scheduleStart)} to ${Fmt.hm(s.scheduleEnd)}", Icons.Rounded.Schedule, onClick = { nav.navigate("schedule") })
                    SettingRow("Seeding activity", "Every pause and resume, with the reason", Icons.Rounded.Timeline, onClick = { nav.navigate("activity") })
                }
            }
            item {
                Card {
                    Text("Limits", style = MaterialTheme.typography.titleSmall)
                    SettingRow("Upload speed limit", if (s.uploadLimitKb == 0) "No limit" else "${s.uploadLimitKb} KB/s", Icons.Rounded.Speed, onClick = { limitDialog = 0 })
                    SettingRow("Speed limit on mobile data", if (s.mobileUploadLimitKb == 0) "No limit" else "${s.mobileUploadLimitKb} KB/s", Icons.Rounded.SignalCellularAlt, onClick = { limitDialog = 1 })
                    SettingRow("Daily mobile data limit", (if (s.mobileDayCapMb == 0) "No limit" else "${s.mobileDayCapMb} MB") + " · ${Fmt.bytes(s.mobileDayBytes)} used today", Icons.Rounded.Today, onClick = { limitDialog = 3 })
                    SettingRow("Monthly mobile data limit", (if (s.mobileCapMb == 0) "No limit" else "${s.mobileCapMb} MB") + " · ${Fmt.bytes(s.mobileUsedBytes)} used this month", Icons.Rounded.DataUsage, onClick = { limitDialog = 2 })
                }
            }
            item {
                Card {
                    Text("Safe to stop", style = MaterialTheme.typography.titleSmall)
                    Text("A torrent counts as safe once this many other people have a full copy.", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(6)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 2, 3, 5, 10).forEach { n -> FilterChip(s.safeCopies == n, { set { it.copy(safeCopies = n) } }, { Text("$n") }) } }
                    SwitchRow("Tell me", "When a torrent becomes safe to stop, or yours is the last full copy", s.safeAlerts, Icons.Rounded.Verified) { v -> set { it.copy(safeAlerts = v) } }
                    SwitchRow("Ask trackers for seed counts", "Every 30 minutes while seeding, so the number of full copies stays right", s.seedChecks, Icons.Rounded.Groups) { v -> set { it.copy(seedChecks = v) } }
                    if (s.seedChecks) SwitchRow("On mobile data too", null, s.seedCountOnMobile, Icons.Rounded.SignalCellularAlt) { v -> set { it.copy(seedCountOnMobile = v) } }
                }
            }

            item { SectionTitle("Network") }
            item {
                Card {
                    SettingRow("Trackers for new torrents", if (s.dhtOnly) "DHT only" else "${(s.customTrackers ?: Trackers.DEFAULT).size} trackers + DHT", Icons.Rounded.Hub, onClick = { nav.navigate("trackers") })
                    SettingRow("Tracker doctor", "Find trackers that have stopped working and swap them", Icons.Rounded.MedicalServices, onClick = { nav.navigate("trackertest") })
                    SwitchRow("Prefer encrypted connections", "Hides the type of traffic from your internet provider. This is not anonymity.", s.encryptionPreferred, Icons.Rounded.EnhancedEncryption) { v -> set { it.copy(encryptionPreferred = v) } }
                    SwitchRow("Open a port on my router", "Asks your router (UPnP / NAT-PMP) to let people connect in. Works on Wi-Fi.", s.portMapping, Icons.Rounded.Router) { v -> set { it.copy(portMapping = v) } }
                    SettingRow("Listening port", if (s.listenPort == 0) "Chosen at random when seeding first starts" else "${s.listenPort} · tap to change (for example to your VPN's forwarded port)", Icons.Rounded.SettingsEthernet, onClick = { portDialog = true })
                    SettingRow("Connection check", "Can other people reach your phone?", Icons.Rounded.NetworkCheck, onClick = { nav.navigate("connection") })
                    SettingRow("My computers", if (st.remotes.isEmpty()) "Hand torrents over to qBittorrent or Transmission" else st.remotes.joinToString { it.name }, Icons.Rounded.Computer, onClick = { nav.navigate("computers") })
                }
            }

            item { SectionTitle("New torrents") }
            item {
                Card {
                    SwitchRow("Seed on this phone", if (s.defaultSeedHere) "Create and seed" else "Create only (seed elsewhere)", s.defaultSeedHere, Icons.Rounded.PhoneAndroid) { v -> set { it.copy(defaultSeedHere = v) } }
                    SettingRow("Format", s.formatDefault.label + if (s.formatDefault == uk.jj.seederpro.data.Format.V1) ", works everywhere" else "", Icons.Rounded.Layers, onClick = { val f = uk.jj.seederpro.data.Format.entries; set { it.copy(formatDefault = f[(it.formatDefault.ordinal + 1) % f.size]) } })
                    SwitchRow("Super-seeding", "Use for new torrents when you're the only seeder", s.superSeedDefault, Icons.Rounded.Bolt) { v -> set { it.copy(superSeedDefault = v) } }
                    SwitchRow("Put the app's name and time in torrents", "Off keeps new torrents anonymous", s.stamp, Icons.Rounded.EditCalendar) { v -> set { it.copy(stamp = v) } }
                    SettingRow("Presets", if (st.presets.isEmpty()) "Save your usual choices" else "${st.presets.size} saved", Icons.Rounded.Bookmarks, onClick = { nav.navigate("presets") })
                    SettingRow("Release proof", if (st.releaseKey.isEmpty()) "Sign your releases so people can check them" else "Your key and checking other people's releases", Icons.Rounded.VerifiedUser, onClick = { nav.navigate("proof") })
                }
            }

            item { SectionTitle("Files") }
            item {
                Card {
                    SettingRow("Personal details in files", s.clean.label, Icons.Rounded.PersonSearch, onClick = { val c = uk.jj.seederpro.data.CleanMode.entries; set { it.copy(clean = c[(it.clean.ordinal + 1) % c.size]) } })
                    SettingRow("Never include", "${s.neverInclude.size} names left out of every torrent", Icons.Rounded.FilterAltOff, onClick = { nav.navigate("exclude") })
                    SettingRow("Watched folders", if (st.watchFolders.isEmpty()) "Off" else "${st.watchFolders.size} folder${if (st.watchFolders.size == 1) "" else "s"}", Icons.Rounded.FolderSpecial, onClick = { nav.navigate("folders") })
                    SettingRow("Private copies", "See, export and remove copies Seeder Pro keeps", Icons.Rounded.Storage, onClick = { nav.navigate("storage") })
                    SettingRow("Space for private copies", if (s.copiesLimitMb == 0) "No limit" else Fmt.bytes(s.copiesLimitMb * 1_048_576L), Icons.Rounded.SdStorage, onClick = { limitDialog = 4 })
                    SwitchRow("Encrypt copies that aren't seeding", "When a torrent is stopped its private copy is encrypted. Resuming decrypts it first, which takes a while for big files.", s.sealStopped, Icons.Rounded.EnhancedEncryption) { v -> set { it.copy(sealStopped = v) }; if (v) uk.jj.seederpro.engine.Copies.sealIdle(ctx) }
                }
            }

            item { SectionTitle("Publishing") }
            item {
                Card {
                    SettingRow("Sites and accounts", "Which sites work and how, and your own sites", Icons.Rounded.Public, onClick = { nav.navigate("sites") })
                    SettingRow("Listing templates", "${st.templates.size} templates", Icons.Rounded.Description, onClick = { nav.navigate("templates") })
                    SettingRow("Your publisher name", s.publisher.ifBlank { "Not set. Used on release proofs and your release page" }, Icons.Rounded.Badge, onClick = { name = true })
                    SettingRow("Release page", "A web page and RSS feed of your torrents", Icons.Rounded.RssFeed, onClick = { nav.navigate("releasepage") })
                    SwitchRow("Watch my listings", "Looks at your published pages once a day on Wi-Fi and says if one has gone", s.watchListings, Icons.Rounded.TravelExplore) { v -> set { it.copy(watchListings = v) }; uk.jj.seederpro.publish.ListingWatch.schedule(ctx) }
                }
            }

            item { SectionTitle("Torrent app") }
            item { Card { SettingRow("Open torrents with", torrentApps(ctx).firstOrNull { it.first == s.torrentApp }?.second ?: "Always ask", Icons.Rounded.OpenInNew, onClick = { apps = true }) } }

            item { SectionTitle("Appearance") }
            item {
                Card {
                    Text("Theme", style = MaterialTheme.typography.titleSmall); Gap(8)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("Dark", "Light", "Phone").forEachIndexed { i, l -> SegmentedButton(s.theme == i, { set { it.copy(theme = i) } }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(l) } }
                    }
                    Gap(6)
                    SwitchRow("Compact list", "Fits more torrents on the screen", s.compactList, Icons.Rounded.DensitySmall) { v -> set { it.copy(compactList = v) } }
                    SwitchRow("Reduce motion", "Shorter, calmer animations", s.reduceMotion, Icons.Rounded.Animation) { v -> set { it.copy(reduceMotion = v) } }
                }
            }

            item { SectionTitle("Search privacy") }
            item {
                Card {
                    SwitchRow("Remember searches", "Off by default. Turning it off deletes the ones saved.", s.rememberSearches, Icons.Rounded.History) { v -> Store.update { it.copy(settings = it.settings.copy(rememberSearches = v), searches = if (v) it.searches else emptyList()) } }
                    if (st.searches.isNotEmpty()) SettingRow("Clear search history", "${st.searches.size} saved", Icons.Rounded.DeleteSweep, onClick = { Store.update { it.copy(searches = emptyList()) } })
                }
            }

            item { SectionTitle("Library") }
            item {
                Card {
                    SettingRow("Statistics", "What you've shared by day, month and torrent", Icons.Rounded.BarChart, onClick = { nav.navigate("stats") })
                    SettingRow("Export", "A web page, spreadsheet or list of magnet links", Icons.Rounded.IosShare, onClick = { nav.navigate("export") })
                    SettingRow("Encrypted backup", "Save or restore everything, locked with a passphrase", Icons.Rounded.Backup, onClick = { nav.navigate("backup") })
                    SettingRow("Diagnostics", "Library health and size", Icons.Rounded.MonitorHeart, onClick = { nav.navigate("diagnostics") })
                }
            }

            item { SectionTitle("Running in the background") }
            item {
                Card {
                    SettingRow("Battery restrictions", if (bat) "Seeder Pro can run unrestricted" else "Android may stop seeding when the screen is off", Icons.Rounded.BatteryAlert, onClick = { askIgnoreBattery(ctx) })
                    if (Build.VERSION.SDK_INT >= 33) SettingRow("Notifications", if (alerts) "Allowed" else "Off. Seeding status and alerts can't be shown.", Icons.Rounded.Notifications, onClick = { if (alerts) openNotificationSettings(ctx) else notifPerm() })
                    SwitchRow("Start seeding after a restart", if (lockOn) "Waits until you've unlocked Seeder Pro once" else null, s.startOnBoot, Icons.Rounded.RestartAlt) { v -> set { it.copy(startOnBoot = v) } }
                    Text("Samsung phones: also set Seeder Pro to Unrestricted in Settings > Apps > Seeder Pro > Battery, and add it to Never sleeping apps.", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(6.dp))
                }
            }

            item { SectionTitle("About") }
            item {
                Card {
                    SettingRow("Help centre", "Answers, guides and troubleshooting", Icons.AutoMirrored.Rounded.HelpOutline, onClick = { nav.navigate("help") })
                    SettingRow("Guided tour", "A one-minute tour of the main screen", Icons.Rounded.Explore, onClick = {
                        set { it.copy(tourDone = false) }
                        nav.navigate("home") { popUpTo("home"); launchSingleTop = true }
                        uk.jj.seederpro.ui.Tour.start()
                    })
                    SettingRow(if (newer != null) "Update available: $newer" else "Updates", if (newer != null) "Open Seeder Pro's page to download it" else "Opens Seeder Pro's page on torusapps.com", Icons.Rounded.SystemUpdate, onClick = { openUrl(ctx, SITE_APP) })
                    SettingRow("More apps", "torusapps.com", Icons.Rounded.Apps, onClick = { openUrl(ctx, SITE_HOME) })
                    SettingRow("Privacy policy", "torusapps.com/seederpro/privacy", Icons.Rounded.Policy, onClick = { openUrl(ctx, SITE_APP + "privacy/") })
                    SettingRow("Terms of use", "torusapps.com/seederpro/terms", Icons.Rounded.Gavel, onClick = { openUrl(ctx, SITE_APP + "terms/") })
                    SettingRow("Source code and licences", "Free software under GPL-3.0", Icons.Rounded.Code, onClick = { nav.navigate("licences") })
                    Gap(8)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        HexMark(Modifier.size(28.dp)); Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Seeder Pro ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                            Text("Developed by Jonathan Jackson", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        }
                    }
                }
            }
        }
    }

    if (ultra) AlertDialog(
        onDismissRequest = { ultra = false }, title = { Text("Use Ultra speed?") },
        text = { Text("Ultra lets up to ${Power.ULTRA.connections} people connect at once. It can send many GB a day, warms the phone and uses a lot of battery. Unless you change it, it only runs on Wi-Fi while charging, and drops to Extra fast at other times.") },
        confirmButton = { TextButton(onClick = { set { it.copy(power = Power.ULTRA) }; ultra = false }) { Text("Use Ultra") } }, dismissButton = { TextButton(onClick = { ultra = false }) { Text("Cancel") } },
    )
    if (apps) AlertDialog(
        onDismissRequest = { apps = false }, title = { Text("Open torrents with") }, confirmButton = { TextButton(onClick = { apps = false }) { Text("Close") } },
        text = { Column { (listOf("" to "Always ask") + torrentApps(ctx)).forEach { (p, n) -> SettingRow(n, null, onClick = { set { it.copy(torrentApp = p) }; apps = false }, trailing = { if (s.torrentApp == p) androidx.compose.material3.Icon(Icons.Rounded.Check, "Chosen", tint = extra.good) }) } } },
    )
    if (name) NameDialog("Your publisher name", s.publisher, { name = false }) { n -> set { it.copy(publisher = n) }; name = false }
    if (portDialog) PortDialog(if (s.listenPort > 0) s.listenPort else uk.jj.seederpro.engine.TorrentEngine.port(s)) { portDialog = false }
    limitDialog?.let { which ->
        var v by remember { mutableStateOf(when (which) { 0 -> s.uploadLimitKb; 1 -> s.mobileUploadLimitKb; 2 -> s.mobileCapMb; 3 -> s.mobileDayCapMb; else -> s.copiesLimitMb / 1024 }.let { if (it == 0) "" else it.toString() }) }
        AlertDialog(
            onDismissRequest = { limitDialog = null },
            title = { Text(listOf("Upload speed limit", "Speed limit on mobile data", "Monthly mobile data limit", "Daily mobile data limit", "Space for private copies")[which]) },
            text = {
                Column {
                    Text(when (which) { 2 -> "Seeding pauses on mobile data once this much has been uploaded this month. Leave empty for no limit."; 3 -> "Seeding pauses on mobile data once this much has been uploaded today, and starts again after midnight. Leave empty for no limit."; 4 -> "Seeder Pro won't make a private copy that takes it over this. Copies you already have stay. Leave empty for no limit."; else -> "In KB/s. Leave empty for no limit." }, style = MaterialTheme.typography.bodySmall)
                    Gap(8)
                    OutlinedTextField(v, { n -> v = n.filter { it.isDigit() }.take(if (which == 4) 4 else 7) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        suffix = { Text(when (which) { 2, 3 -> "MB"; 4 -> "GB"; else -> "KB/s" }) })
                }
            },
            confirmButton = { TextButton(onClick = {
                val n = v.toIntOrNull() ?: 0
                Store.settings { when (which) { 0 -> it.copy(uploadLimitKb = n); 1 -> it.copy(mobileUploadLimitKb = n); 2 -> it.copy(mobileCapMb = n); 3 -> it.copy(mobileDayCapMb = n); else -> it.copy(copiesLimitMb = n * 1024) } }
                limitDialog = null
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { limitDialog = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun TrackersScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    val s = st.settings
    var text by remember { mutableStateOf((s.customTrackers ?: Trackers.DEFAULT).joinToString("\n")) }
    Page("Trackers", nav) {
        item {
            Card {
                SwitchRow("DHT only (no trackers)", null, s.dhtOnly) { v -> Store.settings { it.copy(dhtOnly = v) } }
                Gap(4)
                Text("Trackers are matchmaking servers. They tell people who has your torrent. With DHT only, new torrents contain no tracker addresses at all, and people find you through the DHT (a shared address book run by everyone's torrent apps). That works without any central server, but it is slower to start and some sites show 0 seeders until a tracker or the DHT catches up.",
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        item {
            Card {
                Text("Trackers added to new torrents", style = MaterialTheme.typography.titleSmall)
                Text("One address per line. These are long-running public trackers. Changes apply to torrents you make from now on.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Gap(8)
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 6, enabled = !s.dhtOnly, textStyle = MaterialTheme.typography.bodySmall)
                Gap(8)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { text = Trackers.DEFAULT.joinToString("\n"); Store.settings { it.copy(customTrackers = null) } }) { Text("Reset") }
                    TextButton(onClick = {
                        val list = text.lines().map { it.trim() }.filter { it.startsWith("udp://") || it.startsWith("http://") || it.startsWith("https://") || it.startsWith("wss://") }.distinct()
                        Store.settings { it.copy(customTrackers = list) }; text = list.joinToString("\n")
                    }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
fun ScheduleScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    val s = st.settings
    Page("Seeding times", nav) {
        item { Card { SwitchRow("Only seed at set times", "Outside these times seeding pauses and the notification says why.", s.scheduleEnabled) { v -> Store.settings { it.copy(scheduleEnabled = v) } } } }
        item { Card { TimesEditor(s.scheduleStart, s.scheduleEnd, s.scheduleDays, s.scheduleEnabled) { a, b, d -> Store.settings { it.copy(scheduleStart = a, scheduleEnd = b, scheduleDays = d) } } } }
        item { Text("A torrent can also have times of its own. Open it and look under Rules for this torrent.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
    }
}

/** From, until and days. Used for the whole app and for one torrent. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TimesEditor(start: Int, end: Int, days: Int, enabled: Boolean = true, onChange: (Int, Int, Int) -> Unit) {
    Column {
        Text("From ${Fmt.hm(start)}", style = MaterialTheme.typography.titleSmall)
        Slider(start.toFloat(), { v -> onChange((v / 15).toInt() * 15, end, days) }, valueRange = 0f..1425f, enabled = enabled)
        Text("Until ${Fmt.hm(end)}", style = MaterialTheme.typography.titleSmall)
        Slider(end.toFloat(), { v -> onChange(start, (v / 15).toInt() * 15, days) }, valueRange = 0f..1425f, enabled = enabled)
        if (start > end) Text("Runs overnight, into the next morning.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        if (start == end) Text("The same start and end time means all day on the days you choose.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        Gap(10)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { i, d -> FilterChip((days shr i) and 1 == 1, { onChange(start, end, days xor (1 shl i)) }, { Text(d, fontSize = 12.sp) }, enabled = enabled) }
        }
    }
}

@Composable
fun SmallSpacer() = Spacer(Modifier.height(4.dp))

@Composable
fun BannerIfNoAllFiles(text: String) {
    val ctx = LocalContext.current
    if (!uk.jj.seederpro.engine.PathResolver.hasAllFiles()) Banner(text, 0, action = "Allow") { askAllFiles(ctx) }
}

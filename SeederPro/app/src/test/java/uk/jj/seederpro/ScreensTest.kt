// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.navigation.compose.rememberNavController
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.seederpro.data.AppState
import uk.jj.seederpro.data.Category
import uk.jj.seederpro.data.DefaultTemplates
import uk.jj.seederpro.data.Listing
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.Settings
import uk.jj.seederpro.data.SiteAccount
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.data.Submission
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Live
import uk.jj.seederpro.engine.SessionLive
import uk.jj.seederpro.engine.TorrentEngine
import uk.jj.seederpro.service.SeedService
import uk.jj.seederpro.ui.AppRoot
import uk.jj.seederpro.ui.screens.ListingScreen
import uk.jj.seederpro.ui.screens.SplashScreen
import uk.jj.seederpro.ui.screens.TorrentDetailScreen
import uk.jj.seederpro.ui.theme.SeederTheme
import kotlin.math.sin

/** Renders the real screens with example data for the torusapps.com page. Output: build/shots/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = android.app.Application::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val out = "build/shots"
    private val now = System.currentTimeMillis()

    private fun rec(id: Char, name: String, size: Long, files: Int, pieces: Int, up: Long, mode: StorageMode, state: SeedState = SeedState.SEEDING, ageH: Int) =
        TorrentRecord(
            id = id.toString().repeat(40), name = name, createdAt = now - ageH * 3_600_000L, contentPath = "/storage/emulated/0/Share/$name",
            savePath = "/storage/emulated/0/Share", storageMode = mode, totalSize = size, fileCount = files, pieceLength = 4 shl 20,
            numPieces = pieces, magnet = "magnet:?xt=urn:btih:${id.toString().repeat(40)}&dn=" + name.replace(" ", "%20") + "&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce",
            trackers = listOf("udp://tracker.opentrackr.org:1337/announce"), state = state, uploadedBase = up, seedHere = state != SeedState.ELSEWHERE,
            tags = when (id) { 'a' -> listOf("linux"); 'c' -> listOf("audio", "nature"); else -> listOf("film") }, otherCopies = when (id) { 'a' -> 18; 'b' -> 2; 'c' -> 0; else -> 5 }, otherCopiesAt = now - 240_000,
            licence = if (id == 'c') uk.jj.seederpro.data.Licence.BY else uk.jj.seederpro.data.Licence.NONE, proof = id == 'c',
        )

    private fun wave(seed: Int, base: Float, amp: Float) = List(90) { i -> (base + amp * sin((i + seed) / 7.0).toFloat() + amp * 0.4f * sin((i * 3 + seed) / 5.0).toFloat()).coerceAtLeast(0f) }

    @Before fun data() {
        val a = rec('a', "Ubuntu 26.04 Desktop amd64", 6_120_000_000, 1, 1459, 14_800_000_000, StorageMode.ORIGINAL, ageH = 30)
        val b = rec('b', "Sintel (2010) open movie 4K", 3_950_000_000, 3, 942, 5_300_000_000, StorageMode.ORIGINAL, ageH = 52)
        val c = rec('c', "Peak District field recordings", 812_000_000, 24, 194, 690_000_000, StorageMode.COPY, ageH = 9)
        val d = rec('d', "Night of the Living Dead (1968)", 1_450_000_000, 2, 346, 2_100_000_000, StorageMode.ORIGINAL, SeedState.ELSEWHERE, ageH = 80)
        val subs = listOf(
            Submission("s1", a.id, "linuxtracker", SubStatus.PUBLISHED, "https://linuxtracker.org/index.php?page=torrent-details&id=${a.id}", "Published.", 1, now - 86_000_000, now - 80_000_000),
            Submission("s2", a.id, "archive", SubStatus.PENDING_MODERATION, "https://archive.org/details/seeder-aaaaaaaaaaaaaaaaaaaa", "Accepted. Archive.org is fetching your files from your seed. Keep seeding until it finishes.", 1, now - 7_000_000, now - 6_500_000),
            Submission("s3", b.id, "tpb", SubStatus.NEEDS_ATTENTION, null, "Log in to The Pirate Bay, then open its Upload page.", 1, now - 3_000_000, now - 2_400_000),
            Submission("s4", b.id, "1337x", SubStatus.PUBLISHING, null, "Upload form found. Seeder Pro has filled it in; check it, attach the .torrent when asked and submit.", 1, now - 600_000, now - 300_000),
            Submission("s5", c.id, "academic", SubStatus.QUEUED, null, "", 0, now - 200_000, now - 200_000),
        )
        Store.testing(
            AppState(
                settings = Settings(onboarded = true, tourDone = true, totalUploaded = 22_890_000_000, scheduleEnabled = false, mobileUsedBytes = 412_000_000, listenPort = 41873),
                events = listOf(
                    uk.jj.seederpro.data.SeedEvent(now - 600_000, "Wi-Fi OK again after 4 min 10 s. Seeding resumed.", 2),
                    uk.jj.seederpro.data.SeedEvent(now - 850_000, "Waiting for Wi-Fi. Seeding paused.", 1),
                    uk.jj.seederpro.data.SeedEvent(now - 2_400_000, "Connection dropped for 6 s. Seeding carried on.", 0),
                    uk.jj.seederpro.data.SeedEvent(now - 5_000_000, "Resumed by you", 2),
                    uk.jj.seederpro.data.SeedEvent(now - 5_600_000, "Paused by you", 3),
                    uk.jj.seederpro.data.SeedEvent(now - 90_000_000, "Started by you", 2),
                ),
                torrents = listOf(c, a, b, d), templates = DefaultTemplates.all, submissions = subs,
                listings = listOf(
                    Listing(a.id, "Ubuntu 26.04 Desktop amd64", "Ubuntu 26.04 LTS desktop installer image.\n\nSize: 5.7 GB\nFiles: 1\n\nOfficial image, checked against the published SHA-256 sums.", Category.LINUX),
                    Listing(b.id, "Sintel (2010) open movie 4K", "# Sintel (2010)\nThe **Blender Foundation's** open movie, in 4K.\n\nSize: 3.7 GB\nFiles: 3\n\n• Sintel.2010.4K.mkv (3.7 GB)\n• Sintel.en.srt (12 KB)\n• poster.jpg (1.2 MB)\n\nLicence: CC BY 3.0. Share and change it, with credit.\n\nPlease keep seeding after you finish downloading.", Category.VIDEO),
                ),
                accounts = listOf(SiteAccount("archive", apiAccess = "x", apiSecret = "y"), SiteAccount("linuxtracker", username = "jon")),
                presets = listOf(uk.jj.seederpro.data.Preset("p1", "Field recordings", uk.jj.seederpro.data.MakeOptions(licence = uk.jj.seederpro.data.Licence.BY, proof = true, tags = listOf("audio"), stopWhenSafe = true)), uk.jj.seederpro.data.Preset("p2", "Private group", uk.jj.seederpro.data.MakeOptions(privateTorrent = true, source = "GRP"))),
                stats = List(30) { i -> uk.jj.seederpro.data.StatDay(uk.jj.seederpro.engine.Stats.today() - 29 + i, up = ((sin(i / 3.0) + 1.4) * 900_000_000).toLong(), mobile = 40_000_000, seconds = 60_000L * 1000, torrents = mapOf(a.id to 600_000_000L, b.id to 300_000_000L, c.id to 90_000_000L)) },
                remotes = listOf(uk.jj.seederpro.data.Remote("r1", "Home PC", uk.jj.seederpro.data.RemoteKind.QBITTORRENT, "https://192.168.1.20:8080", "jon", "x")),
                filters = listOf(uk.jj.seederpro.data.SavedFilter("f1", "Music", tag = "audio")), searches = listOf("ubuntu"),
            )
        )
        val served = HashMap<Int, Long>().apply { for (i in 0 until 1459 step 11) put(i, now - ((i * 37) % 8000)) }
        TorrentEngine.showPreview(
            mapOf(
                a.id to Live(a.id, 1_240_000, 14, 3, 41, 18, 320_000_000, history = wave(0, 1_000_000f, 400_000f), servedPieces = served),
                b.id to Live(b.id, 486_000, 6, 1, 12, 7, 90_000_000, history = wave(9, 380_000f, 180_000f)),
                c.id to Live(c.id, 92_000, 2, 0, 2, 1, 4_000_000, history = wave(21, 70_000f, 50_000f)),
            ),
            SessionLive(running = true, uploadRate = 1_818_000, dhtNodes = 412, incomingSeen = 37, listenPort = 6881, portMapped = true,
                history = List(90) { i -> wave(0, 1_000_000f, 400_000f)[i] + wave(9, 380_000f, 180_000f)[i] + wave(21, 70_000f, 50_000f)[i] }, peersTotal = 22),
        )
        SeedService.running = true
        uk.jj.seederpro.service.SeedControl.publish(uk.jj.seederpro.service.SeedStatus(uk.jj.seederpro.service.Mode.SEEDING, "Seeding 3 torrents", "22 connected", since = now - 3_600_000))
        uk.jj.seederpro.ui.Tour.step = -1
        org.robolectric.Shadows.shadowOf(org.robolectric.RuntimeEnvironment.getApplication().getSystemService(android.os.PowerManager::class.java))
            .setIgnoringBatteryOptimizations(org.robolectric.RuntimeEnvironment.getApplication().packageName, true)
    }

    private fun detailScrolled(id: Char, name: String, pages: Int) {
        rule.mainClock.autoAdvance = false
        rule.setContent { SeederTheme(0) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { TorrentDetailScreen(rememberNavController(), id.toString().repeat(40)) } } }
        rule.mainClock.advanceTimeBy(1500)
        for (i in 1..pages) { rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(centerX, height * 0.75f), androidx.compose.ui.geometry.Offset(centerX, height * 0.12f), 900) }; rule.mainClock.advanceTimeBy(1500); rule.onRoot().captureRoboImage("$out/$name-$i.png") }
    }
    @Test fun detailScroll() = detailScrolled('c', "detail-s", 5)

    private fun shot(name: String, advanceMs: Long = 1500, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { SeederTheme(0) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { content() } } }
        rule.mainClock.advanceTimeBy(advanceMs)
        rule.onRoot().captureRoboImage("$out/$name.png")
    }

    @Test fun home() = shot("home") { AppRoot("home") }
    @Test fun torrents() = shot("torrents") { AppRoot("torrents") }
    @Test fun detail() = shot("detail") { TorrentDetailScreen(rememberNavController(), "a".repeat(40)) }
    @Test fun create() = shot("create") { AppRoot("create") }
    @Test fun listing() = shot("listing") { ListingScreen(rememberNavController(), "b".repeat(40)) }
    @Test fun publish() = shot("publish") { AppRoot("publish") }
    @Test fun sites() = shot("sites") { AppRoot("sites") }
    @Test fun settings() = shot("settings") { AppRoot("settings") }
    @Test fun onboarding() = shot("onboarding") { uk.jj.seederpro.ui.screens.OnboardingScreen() }
    @Test fun splash() = shot("splash", 1450) { SplashScreen(false) {} }
    @Test fun help() = shot("help") { AppRoot("help") }
    @Test fun helpTopic() = shot("help-topic") { AppRoot("helptopic/seeding") }
    @Test fun activity() = shot("activity") { AppRoot("activity") }
    @Test fun connection() = shot("connection") { AppRoot("connection") }
    @Test fun statistics() = shot("stats") { AppRoot("stats") }
    @Test fun presets() = shot("presets") { AppRoot("presets") }
    @Test fun trackers() = shot("trackertest") { AppRoot("trackertest") }
    @Test fun computers() = shot("computers") { AppRoot("computers") }
    @Test fun proof() = shot("proof") { AppRoot("proof") }
    @Test fun checkRelease() = shot("checkrelease") { AppRoot("checkrelease") }
    @Test fun export() = shot("export") { AppRoot("export") }
    @Test fun releasePage() = shot("releasepage") { AppRoot("releasepage") }
    @Test fun diagnostics() = shot("diagnostics") { AppRoot("diagnostics") }
    @Test fun security() = shot("security") { AppRoot("security") }
    @Test fun backup() = shot("backup") { AppRoot("backup") }
    @Test fun making() = shot("making") { AppRoot("making") }
    @Test fun licences() = shot("licences") { AppRoot("licences") }
    @Test fun exclude() = shot("exclude") { AppRoot("exclude") }
    @Test fun storage() = shot("storage") { AppRoot("storage") }
    @Test fun lock() = shot("lock") { uk.jj.seederpro.ui.screens.LockScreen() }
    @Test fun compactList() { Store.settings { it.copy(compactList = true) }; shot("torrents-compact") { AppRoot("torrents") } }
    @Test fun selecting() { uk.jj.seederpro.ui.screens.TorrentsView.picked = setOf("a".repeat(40)); try { shot("torrents-selecting") { AppRoot("torrents") } } finally { uk.jj.seederpro.ui.screens.TorrentsView.clear() } }
    @Test fun light() {
        rule.mainClock.autoAdvance = false
        rule.setContent { SeederTheme(1) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { AppRoot("home") } } }
        rule.mainClock.advanceTimeBy(1500); rule.onRoot().captureRoboImage("$out/home-light.png")
    }
    /** Long screens, scrolled, so every section gets looked at. */
    private fun scrolled(route: String, name: String, pages: Int) {
        rule.mainClock.autoAdvance = false
        rule.setContent { SeederTheme(0) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { AppRoot(route) } } }
        rule.mainClock.advanceTimeBy(1500)
        for (i in 1..pages) {
            rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(centerX, height * 0.75f), androidx.compose.ui.geometry.Offset(centerX, height * 0.12f), 900) }
            rule.mainClock.advanceTimeBy(1500); rule.onRoot().captureRoboImage("$out/$name-$i.png")
        }
    }
    @Test fun homeScrolled() = scrolled("home", "home-s", 3)
    @Test fun settingsScrolled() = scrolled("settings", "settings-s", 7)
    /** The website's pictures, without the VPN reminder. */
    @Test fun siteHome() { Store.settings { it.copy(vpnReminder = false) }; shot("site-home") { AppRoot("home") } }
    @Test fun siteDetails() = shot("site-details") {
        val r = uk.jj.seederpro.engine.Scan.Result(24, 812_000_000, listOf(uk.jj.seederpro.engine.Cleaner.Finding("Peak District/cover.jpg", setOf(uk.jj.seederpro.engine.Cleaner.Kind.PLACE, uk.jj.seederpro.engine.Cleaner.Kind.SERIAL)), uk.jj.seederpro.engine.Cleaner.Finding("Peak District/notes.docx", setOf(uk.jj.seederpro.engine.Cleaner.Kind.PERSON))), listOf("Peak District/Thumbs.db"), emptyList())
        var o by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(uk.jj.seederpro.data.MakeOptions(licence = uk.jj.seederpro.data.Licence.BY, tags = listOf("audio", "nature"), stopWhenSafe = true)) }
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
            uk.jj.seederpro.ui.components.TopBar("Details", onBack = {})
            androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                uk.jj.seederpro.ui.screens.Checks(r, 24, true, uk.jj.seederpro.data.CleanMode.ASK) {}
                uk.jj.seederpro.ui.screens.OptionsEditor(o) { o = it }
            }
        }
    }
    @Test fun siteLock() { uk.jj.seederpro.ui.screens.TorrentsView.clear(); shot("site-lock") { uk.jj.seederpro.ui.screens.LockScreen(true) } }
    @Test fun listingScroll() {
        rule.mainClock.autoAdvance = false
        rule.setContent { SeederTheme(0) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { ListingScreen(rememberNavController(), "b".repeat(40)) } } }
        rule.mainClock.advanceTimeBy(1500)
        for (i in 1..3) { rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(centerX, height * 0.75f), androidx.compose.ui.geometry.Offset(centerX, height * 0.12f), 900) }; rule.mainClock.advanceTimeBy(1500); rule.onRoot().captureRoboImage("$out/listing-s-$i.png") }
    }
    @Test fun homeWaiting() {
        uk.jj.seederpro.service.SeedControl.publish(uk.jj.seederpro.service.SeedStatus(uk.jj.seederpro.service.Mode.WAITING, "Waiting for Wi-Fi",
            "Seeding carries on by itself when this changes.", rule = "wifi", since = now - 60_000, engineHeld = true, canSeedAnyway = true))
        shot("home-waiting") { AppRoot("home") }
    }
    @Test fun homePaused() {
        uk.jj.seederpro.service.SeedControl.publish(uk.jj.seederpro.service.SeedStatus(uk.jj.seederpro.service.Mode.PAUSED, "Paused by you", "Nothing is being sent.", rule = "user", since = now - 600_000, engineHeld = true))
        shot("home-paused") { AppRoot("home") }
    }
    @Test fun tourWelcome() { uk.jj.seederpro.ui.Tour.step = 0; shot("tour-1", 2500) { AppRoot("home") } }
    @Test fun tourControl() { uk.jj.seederpro.ui.Tour.step = 2; shot("tour-3", 2500) { AppRoot("home") } }
    @Test fun tourConnection() { uk.jj.seederpro.ui.Tour.step = 4; shot("tour-5", 2500) { AppRoot("home") } }
    @Test fun tourSettings() { uk.jj.seederpro.ui.Tour.step = 8; shot("tour-9", 2500) { AppRoot("home") } }
}

// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Hive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import uk.jj.seederpro.data.Phase
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.publish.Publisher
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.security.Biometrics
import uk.jj.seederpro.security.Flags
import uk.jj.seederpro.ui.screens.*
import uk.jj.seederpro.ui.theme.SeederTheme

/** Hand-off for files shared into Seeder from other apps. */
object Pending {
    var shared: List<Uri> = emptyList()
    var torrent: Uri? = null
    /** Goes up each time something is shared in, so an open Create screen picks it up. */
    val tick = androidx.compose.runtime.mutableIntStateOf(0)
    private val _open = mutableStateOf<String?>(null)
    var open: String?
        get() = _open.value
        set(v) { _open.value = v }
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnim = compositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalSnack = compositionLocalOf { SnackbarHostState() }
/** Whether the app's own pages are in front. The lock fades in over them, and what's shared then has to wait behind it. */
val LocalFront = compositionLocalOf { true }

class MainActivity : FragmentActivity() {
    companion object { @Volatile var visible = false }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        applySecure()
        // Opened from recent apps, Android hands over the last request again, which has been dealt with.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) handle(intent)
        setContent {
            val st by Store.state.collectAsState()
            val phase by Store.phase.collectAsState()
            val locked by AppLock.locked.collectAsState()
            val lockOn by AppLock.password.collectAsState()
            LaunchedEffect(lockOn) { applySecure() }
            // Android closed Seeder Pro while it was seeding: carry on where it left off
            LaunchedEffect(phase) { if (phase == Phase.READY && !uk.jj.seederpro.service.SeedService.running && uk.jj.seederpro.security.Flags.seedingOn(this@MainActivity)) runCatching { uk.jj.seederpro.service.SeedService.start(this@MainActivity) } }
            // while the library is closed the look comes from the few settings kept outside it
            val theme = if (phase == Phase.READY) st.settings.theme else Flags.theme(this)
            val calm = if (phase == Phase.READY) st.settings.reduceMotion else Flags.reduceMotion(this)
            SeederTheme(theme) {
                var splash by rememberSaveable { mutableStateOf(true) }
                val page = when { splash -> 0; phase == Phase.FAILED -> 5; lockOn && (locked || phase != Phase.READY) -> 1; phase != Phase.READY -> 4; !st.settings.onboarded -> 2; else -> 3 }
                CompositionLocalProvider(LocalFront provides (page == 3)) { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = { (fadeIn(tween(420)) + scaleIn(initialScale = 0.98f)).togetherWith(fadeOut(tween(260))) },
                        label = "root",
                    ) { s ->
                        when (s) {
                            0 -> SplashScreen(calm) { splash = false }
                            1 -> LockScreen()
                            2 -> OnboardingScreen()
                            4 -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { uk.jj.seederpro.ui.components.HexMark(Modifier.padding(8.dp).then(Modifier.size(72.dp)), spin = true) }
                            5 -> FailedScreen(Store.failure)
                            else -> AppRoot()
                        }
                    }
                } }
            }
        }
    }

    /** With the lock on, Seeder Pro's screens are hidden from Recents and screenshots. */
    private fun applySecure() {
        if (AppLock.password.value) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    // Opening the phone's file picker or a settings page isn't leaving the app, so it isn't locked straight away.
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) { AppLock.picking(); super.startActivityForResult(intent, requestCode, options) }
    override fun startActivity(intent: Intent?, options: Bundle?) { AppLock.picking(); super.startActivity(intent, options) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        i ?: return
        when (i.action) {
            Intent.ACTION_SEND -> (if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM))?.let { Pending.shared = listOf(it); Pending.open = "create"; Pending.tick.intValue++ }
            Intent.ACTION_SEND_MULTIPLE -> (if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableArrayListExtra(Intent.EXTRA_STREAM))?.let { Pending.shared = it; Pending.open = "create"; Pending.tick.intValue++ }
            Intent.ACTION_VIEW -> i.data?.let { Pending.torrent = it; Pending.open = "create"; Pending.tick.intValue++ }
        }
        i.getStringExtra("open")?.let { Pending.open = it }
    }

    override fun onStop() { super.onStop(); visible = false; Biometrics.cancel(this); if (!isChangingConfigurations) AppLock.left(this) }

    override fun onStart() {
        super.onStart()
        visible = true
        AppLock.returned(this)
        applySecure()
        if (Store.ready) Publisher.runAutomatic()
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val tabs = listOf(
    Tab("home", "Home", Icons.Rounded.Dashboard), Tab("torrents", "Torrents", Icons.Rounded.Hive),
    Tab("publish", "Publish", Icons.Rounded.CloudUpload), Tab("settings", "Settings", Icons.Rounded.Settings),
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppRoot(start: String = "home") {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "home"
    val isTab = tabs.any { it.route == route }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val pendingOpen = Pending.open
    val front = LocalFront.current
    LaunchedEffect(pendingOpen, front) {
        if (!front) return@LaunchedEffect
        when (pendingOpen) {
            // an open Create page takes it from there; opening it again would start that page afresh and lose the file
            "create" -> if (nav.currentDestination?.route != "create") nav.navigate("create") { launchSingleTop = true }
            "publish" -> nav.navigate("publish") { launchSingleTop = true }
            "torrents" -> nav.navigate("torrents") { launchSingleTop = true }
            "making" -> nav.navigate("making") { launchSingleTop = true }
        }
        if (pendingOpen != null) Pending.open = null
    }

    val st by Store.state.collectAsState()
    // new users get the guided tour once, a moment after they first reach the home screen
    LaunchedEffect(route, st.settings.onboarded, st.settings.tourDone) {
        if (route == "home" && st.settings.onboarded && !st.settings.tourDone && !Tour.running) { kotlinx.coroutines.delay(900); if (nav.currentDestination?.route == "home") Tour.start() }
    }

    CompositionLocalProvider(LocalSnack provides snack) {
      Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snack) },
            floatingActionButton = {
                AnimatedVisibility(route == "home" || (route == "torrents" && uk.jj.seederpro.ui.screens.TorrentsView.picked.isEmpty()), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                    ExtendedFloatingActionButton(
                        modifier = Modifier.tourTarget("create"),
                        onClick = { nav.navigate("create") },
                        icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Create") },
                        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(20.dp),
                    )
                }
            },
            bottomBar = {
                AnimatedVisibility(isTab, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                        tabs.forEach { t ->
                            NavigationBarItem(
                                modifier = Modifier.tourTarget("tab_" + t.route),
                                selected = route == t.route,
                                onClick = { if (route != t.route) nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true } },
                                icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            },
        ) { pad ->
            SharedTransitionLayout {
                CompositionLocalProvider(LocalShared provides this) {
                    NavHost(
                        nav, startDestination = start, modifier = Modifier.padding(bottom = if (isTab) pad.calculateBottomPadding() else 0.dp),
                        enterTransition = { if (isTabRoute(initialState.destination.route) && isTabRoute(targetState.destination.route)) fadeIn(tween(220)) else slideInHorizontally(tween(340)) { it / 5 } + fadeIn(tween(340)) },
                        exitTransition = { fadeOut(tween(200)) },
                        popEnterTransition = { fadeIn(tween(260)) },
                        popExitTransition = { slideOutHorizontally(tween(300)) { it / 5 } + fadeOut(tween(260)) },
                    ) { routes(nav) }
                }
            }
        }
        if (route == "home") TourOverlay(st.settings.reduceMotion) { nav.navigate("create") }
      }
    }
}

private fun isTabRoute(r: String?) = tabs.any { it.route == r }

private fun androidx.navigation.NavGraphBuilder.routes(nav: NavHostController) {
    fun scr(route: String, args: List<androidx.navigation.NamedNavArgument> = emptyList(), content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit) =
        composable(route, args) { e -> CompositionLocalProvider(LocalAnim provides this) { content(e) } }
    val idArg = listOf(navArgument("id") { type = NavType.StringType })
    scr("home") { HomeScreen(nav) }
    scr("torrents") { TorrentsScreen(nav) }
    scr("publish") { PublishScreen(nav) }
    scr("settings") { SettingsScreen(nav) }
    scr("create") { CreateScreen(nav) }
    scr("torrent/{id}", idArg) { TorrentDetailScreen(nav, it.arguments?.getString("id").orEmpty()) }
    scr("listing/{id}", idArg) { ListingScreen(nav, it.arguments?.getString("id").orEmpty()) }
    scr("browser/{id}", idArg) { AssistedBrowserScreen(nav, it.arguments?.getString("id").orEmpty()) }
    scr("sitelogin/{id}", idArg) { SiteLoginScreen(nav, it.arguments?.getString("id").orEmpty()) }
    scr("sites") { SitesScreen(nav) }
    scr("site/{id}", idArg) { SiteDetailScreen(nav, it.arguments?.getString("id").orEmpty()) }
    scr("templates") { TemplatesScreen(nav) }
    scr("storage") { StorageScreen(nav) }
    scr("folders") { FoldersScreen(nav) }
    scr("privacy") { PrivacyScreen(nav) }
    scr("help") { HelpScreen(nav) }
    scr("helptopic/{id}", idArg) { HelpTopicScreen(nav, it.arguments?.getString("id").orEmpty()) }
    scr("activity") { ActivityScreen(nav) }
    scr("connection") { ConnectionScreen(nav) }
    scr("backup") { BackupScreen(nav) }
    scr("trackers") { TrackersScreen(nav) }
    scr("schedule") { ScheduleScreen(nav) }
    scr("security") { SecurityScreen(nav) }
    scr("making") { MakingScreen(nav, null) }
    scr("making/{id}", idArg) { MakingScreen(nav, it.arguments?.getString("id")) }
    scr("presets") { PresetsScreen(nav) }
    scr("exclude") { ExcludeScreen(nav) }
    scr("stats") { StatsScreen(nav) }
    scr("trackertest") { TrackerDoctorScreen(nav) }
    scr("computers") { ComputersScreen(nav) }
    scr("proof") { ProofScreen(nav) }
    scr("checkrelease") { CheckReleaseScreen(nav) }
    scr("export") { ExportScreen(nav) }
    scr("releasepage") { ReleasePageScreen(nav) }
    scr("diagnostics") { DiagnosticsScreen(nav) }
    scr("licences") { LicencesScreen(nav) }
    scr("finder/{id}", idArg) { FinderScreen(nav, it.arguments?.getString("id").orEmpty()) }
}

// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.navigation.NavHostController
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.ui.LocalAnim
import uk.jj.seederpro.ui.LocalShared
import uk.jj.seederpro.ui.components.TopBar
import uk.jj.seederpro.engine.TorrentLinks
import java.io.File

const val SITE_HOME = "https://torusapps.com"
const val SITE_APP = "https://torusapps.com/seederpro/"

@Composable
fun Page(title: String, nav: NavHostController?, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(title, onBack = nav?.let { { it.popBackStack() } }, actions = actions)
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

@Composable
fun rememberNow(periodMs: Long = 500): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) { while (true) { delay(periodMs); now = System.currentTimeMillis() } }
    return now
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.shared(key: String): Modifier {
    val s = LocalShared.current ?: return this
    val a = LocalAnim.current ?: return this
    return with(s) { this@shared.sharedBounds(rememberSharedContentState(key), a) }
}

/** Copied text is marked as sensitive, so newer phones don't show it in the clipboard preview. */
fun copy(ctx: Context, label: String, text: String) {
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Shortens a name to fit a file: Android allows 255 bytes, and a letter can take up to four. */
fun shortName(name: String, bytes: Int): String {
    var n = name
    while (n.toByteArray(Charsets.UTF_8).size > bytes) n = n.dropLast(if (n.last().isLowSurrogate()) 2 else 1)
    return n.trimEnd().ifEmpty { "item" }
}

/** Removes a file that a failed save left behind, empty or cut short. A file that couldn't be opened and still has something in it is left alone. */
fun removeFailed(ctx: Context, uri: Uri, opened: Boolean) {
    runCatching {
        val empty = opened || ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize == 0L } == true
        if (empty) android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri)
    }
}

fun torrentUri(ctx: Context, rec: TorrentRecord, public: Boolean = false): Uri {
    val share = File(ctx.cacheDir, "share").apply { mkdirs() }
    val f = File(share, shortName(PathResolver.safeName(rec.name), 200) + ".torrent")
    val b = Store.torrentBytes(rec.id) ?: ByteArray(0)
    f.writeBytes(if (public) TorrentLinks.publicCopy(b) else b)
    return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
}

fun shareTorrent(ctx: Context, rec: TorrentRecord) {
    val uri = torrentUri(ctx, rec)
    val i = Intent(Intent.ACTION_SEND).setType("application/x-bittorrent").putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, TorrentLinks.shared(rec).link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, "Share ${rec.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun shareMagnet(ctx: Context, rec: TorrentRecord) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, TorrentLinks.shared(rec).link)
    ctx.startActivity(Intent.createChooser(i, "Share magnet link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** A file from the library, decrypted for another app or a website to read. Cleared when the app locks or starts. */
fun sharedFile(ctx: Context, name: String, bytes: ByteArray): Uri {
    val f = File(File(ctx.cacheDir, "share").apply { mkdirs() }, PathResolver.safeName(name))
    f.writeBytes(bytes)
    return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
}

/** Torrent apps on this phone, as package and name. */
fun torrentApps(ctx: Context): List<Pair<String, String>> {
    val pm = ctx.packageManager
    val i = listOf(Intent(Intent.ACTION_VIEW, Uri.parse("magnet:?xt=urn:btih:" + "0".repeat(40))), Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/x.torrent"), "application/x-bittorrent"))
    return i.flatMap { runCatching { @Suppress("DEPRECATION") pm.queryIntentActivities(it, 0) }.getOrDefault(emptyList()) }.map { it.activityInfo.packageName }.distinct().filter { it != ctx.packageName }
        .map { it to runCatching { @Suppress("DEPRECATION") pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.getOrDefault(it) }.sortedBy { it.second.lowercase() }
}

/** Hands the torrent to the chosen torrent app, or asks which. Returns false if none is installed. */
fun openInTorrentApp(ctx: Context, rec: TorrentRecord): Boolean {
    val base = Intent(Intent.ACTION_VIEW).setDataAndType(torrentUri(ctx, rec), "application/x-bittorrent").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    val link = Intent(Intent.ACTION_VIEW, Uri.parse(rec.magnet)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun go(i: Intent) = try { ctx.startActivity(i); true } catch (_: Exception) { false }
    val chosen = Store.state.value.settings.torrentApp
    if (chosen.isNotEmpty() && (go(Intent(base).setPackage(chosen)) || go(Intent(link).setPackage(chosen)))) return true
    if (torrentApps(ctx).isEmpty()) return false
    return go(Intent.createChooser(base, "Open with").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, uk.jj.seederpro.ui.MainActivity::class.java))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) || go(link)
}

fun qr(text: String, size: Int = 720): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) 0xFF0A0E14.toInt() else 0xFFFFFFFF.toInt())
    return bmp
}

fun notificationsOn(ctx: Context) = ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()

fun openNotificationSettings(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Asks for notifications. Android stops asking after two refusals, so then the phone's own page for Seeder Pro opens instead. */
@androidx.compose.runtime.Composable
fun rememberNotificationAsk(onResult: (Boolean) -> Unit): () -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val asked = androidx.compose.runtime.remember { longArrayOf(0L) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        // an answer this fast means Android didn't show its question
        if (!ok && android.os.SystemClock.elapsedRealtime() - asked[0] < 600) openNotificationSettings(ctx)
        onResult(notificationsOn(ctx))
    }
    return { if (android.os.Build.VERSION.SDK_INT >= 33) { asked[0] = android.os.SystemClock.elapsedRealtime(); ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else openNotificationSettings(ctx) }
}

fun ignoringBattery(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

@SuppressLint("BatteryLife")
fun askIgnoreBattery(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

fun askAllFiles(ctx: Context) {
    if (android.os.Build.VERSION.SDK_INT < 30) {
        (ctx as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 41)
        return
    }
    runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

fun ago(t: Long): String {
    val d = (System.currentTimeMillis() - t) / 1000
    return when {
        d < 60 -> "just now"; d < 3600 -> "${d / 60} min ago"; d < 86400 -> "${d / 3600} h ago"; else -> "${d / 86400} days ago"
    }
}

// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import org.json.JSONObject
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.data.Template
import uk.jj.seederpro.data.Category
import uk.jj.seederpro.publish.AutoFill
import uk.jj.seederpro.publish.Publisher
import uk.jj.seederpro.publish.Site
import uk.jj.seederpro.publish.Sites
import uk.jj.seederpro.data.Markup
import uk.jj.seederpro.data.OwnSite
import uk.jj.seederpro.publish.Style
import uk.jj.seederpro.publish.Support
import uk.jj.seederpro.publish.Templates
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.Pill
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.StatusPill
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.components.TopBar
import uk.jj.seederpro.ui.theme.extra
import uk.jj.seederpro.engine.TorrentLinks
import java.util.UUID

@Composable
fun SitesScreen(nav: NavHostController) {
    rememberNow(3000)
    val st by Store.state.collectAsState()
    var add by remember { mutableStateOf<OwnSite?>(null) }
    val pub = Sites.publishable.filter { !it.own }
    add?.let { OwnSiteDialog(it, false) { add = null } }
    Page("Sites", nav, actions = { TextButton(onClick = { add = OwnSite(UUID.randomUUID().toString(), "", "https://") }) { Text("Add my own") } }) {
        item {
            Card {
                Text("${pub.size} publishing destinations verified", style = MaterialTheme.typography.titleLarge)
                Gap(4)
                Text("${pub.count { it.support == Support.AUTOMATIC }} automatic and ${pub.count { it.support == Support.ASSISTED }} assisted. Checked ${pub.first().verified}. The goal was 20, but only these could be confirmed as active sites that accept public uploads. Seeder Pro won't pretend otherwise.",
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        item { SectionTitle("Your own sites") }
        if (st.ownSites.isEmpty()) item { Text("Add the upload page of a community or tracker you belong to. Seeder Pro opens it and fills in the form, like the assisted sites below.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
        Sites.own.forEach { site -> item(key = site.id) { Card(onClick = { nav.navigate("site/${site.id}") }) { Text(site.name, style = MaterialTheme.typography.titleSmall); Text("${site.domain} · ${site.markup.label}", style = MaterialTheme.typography.bodySmall, color = extra.muted) } } }
        Support.entries.forEach { sup ->
            val list = Sites.all.filter { it.support == sup }
            if (list.isEmpty()) return@forEach
            item { SectionTitle(sup.label) }
            item { Text(sup.blurb, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
            list.forEach { site ->
                item(key = site.id) {
                    val (ready, lvl) = siteReady(site)
                    Card(onClick = { nav.navigate("site/${site.id}") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                Text(site.name.take(1), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(site.name, style = MaterialTheme.typography.titleSmall)
                                Text(site.domain, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                            }
                            Pill(ready, when (lvl) { 0 -> extra.good; 1 -> extra.warn; else -> extra.muted })
                        }
                        if (sup == Support.UNSUPPORTED || sup == Support.DISCOVERY) { Gap(8); Text(site.notes, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                    }
                }
            }
        }
    }
}

@Composable
fun SiteDetailScreen(nav: NavHostController, id: String) {
    val site = Sites.byId(id) ?: run { Page("Site", nav) { item { EmptyState("Unknown site", "") } }; return }
    val st by Store.state.collectAsState()
    val a = st.accounts.firstOrNull { it.siteId == id } ?: Store.account(id)
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    var edit by remember { mutableStateOf(false) }
    if (edit) st.ownSites.firstOrNull { it.id == id }?.let { o -> OwnSiteDialog(o, true) { gone -> edit = false; if (gone) nav.popBackStack() } }
    Page(site.name, nav, actions = { if (site.own) TextButton(onClick = { edit = true }) { Text("Edit") } }) {
        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(site.domain, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Pill(site.support.label, if (site.support == Support.AUTOMATIC) extra.good else extra.info)
                }
                Gap(10)
                Info("What it accepts", site.contentScope)
                Info("Account", site.accountRule)
                if (site.notes.isNotBlank()) Info("Good to know", site.notes)
                if (site.evidence.isNotBlank()) Info("How this was checked", site.evidence + " Verified ${site.verified}.")
                if (site.blockedInUk) { Gap(6); Banner("UK internet providers block this site by court order. It may not load without a VPN.", 1) }
            }
        }
        if (site.support == Support.ASSISTED || site.support == Support.AUTOMATIC) {
            item { SectionTitle("Your account") }
            item {
                Card {
                    if (site.support == Support.AUTOMATIC) {
                        Text("Get your keys from archive.org/account/s3.php while logged in. They're stored encrypted on this phone only.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        Gap(8)
                        OutlinedTextField(a.apiAccess, { Store.upsertAccount(a.copy(apiAccess = it.trim())) }, label = { Text("Access key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Gap(6)
                        OutlinedTextField(a.apiSecret, { Store.upsertAccount(a.copy(apiSecret = it.trim())) }, label = { Text("Secret key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        Gap(6)
                        TextButton(onClick = { openUrl(ctx, "https://archive.org/account/s3.php") }) { Text("Open the keys page") }
                    } else {
                        if (site.approvalRequired) SwitchRow("I have uploader approval", "Turn on once ${site.name} has approved your account, so Seeder Pro stops warning you.", a.uploaderApproved) { Store.upsertAccount(a.copy(uploaderApproved = it)) }
                        OutlinedTextField(a.username, { Store.upsertAccount(a.copy(username = it)) }, label = { Text("Username or email (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        SwitchRow("Save my password", "Off by default. Seeder Pro keeps only the logged-in session. If on, the password is stored encrypted and filled in only when you tap Fill my login.", a.savePassword) {
                            Store.upsertAccount(a.copy(savePassword = it, password = if (it) a.password else ""))
                        }
                        if (a.savePassword) OutlinedTextField(a.password, { Store.upsertAccount(a.copy(password = it)) }, label = { Text("Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                        Gap(6)
                        OutlinedTextField(a.customUrl, { Store.upsertAccount(a.copy(customUrl = it.trim())) }, label = { Text("Use a different address (optional)") }, placeholder = { Text(site.uploadUrl) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            supportingText = { Text("Only if the site has officially moved. Mirrors are often fakes.") })
                        Gap(6)
                        Row {
                            TextButton(onClick = { nav.navigate("sitelogin/${site.id}") }) { Icon(Icons.Rounded.Login, null); Spacer(Modifier.width(6.dp)); Text("Log in or check account") }
                            TextButton(onClick = { clearCookies(site); scope.launch { snack.showSnackbar("Logged out of ${site.name} on this phone") } }) { Text("Log out", color = extra.bad) }
                        }
                    }
                    if (site.dailyLimit > 0) Text("Uploads today: ${if (a.uploadsDay == uk.jj.seederpro.publish.Preflight.today()) a.uploadsToday else 0} of ${site.dailyLimit}", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
        }
    }
}

@Composable
private fun Info(title: String, text: String) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = extra.muted)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Adds or changes a site of the user's own. [onClose] is told whether it was removed. */
@Composable
private fun OwnSiteDialog(start: OwnSite, exists: Boolean, onClose: (Boolean) -> Unit) {
    var o by remember { mutableStateOf(start) }
    val ok = o.name.isNotBlank() && o.uploadUrl.startsWith("https://") && runCatching { java.net.URI(o.uploadUrl).host }.getOrNull()?.contains('.') == true
    AlertDialog(
        onDismissRequest = { onClose(false) }, title = { Text(if (exists) "Edit site" else "Add my own site") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(o.name, { o = o.copy(name = it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Gap(6)
                OutlinedTextField(o.uploadUrl, { o = o.copy(uploadUrl = it.trim()) }, label = { Text("Address of its upload page") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = o.uploadUrl.startsWith("http://"), supportingText = { if (o.uploadUrl.startsWith("http://")) Text("It has to start with https://") }); Gap(6)
                Text("How it writes descriptions", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { Markup.entries.forEach { m -> androidx.compose.material3.FilterChip(o.markup == m, { o = o.copy(markup = m) }, { Text(m.label) }) } }
                Text("Most forums use BBCode, such as [b]bold[/b]. If you're not sure, pick Plain text.", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(6)
                OutlinedTextField(o.titleMax.toString(), { v -> o = o.copy(titleMax = (v.filter { it.isDigit() }.take(4).toIntOrNull() ?: 0)) }, label = { Text("Longest title it allows") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)); Gap(6)
                OutlinedTextField(o.note, { o = o.copy(note = it) }, label = { Text("Note to yourself (optional)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                if (exists) TextButton(onClick = { Store.update { s -> s.copy(ownSites = s.ownSites.filterNot { it.id == o.id }) }; onClose(true) }) { Text("Remove this site", color = extra.bad) }
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { val x = o.copy(titleMax = o.titleMax.coerceIn(20, 2000)); Store.update { s -> s.copy(ownSites = if (exists) s.ownSites.map { if (it.id == x.id) x else it } else s.ownSites + x) }; onClose(false) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onClose(false) }) { Text("Cancel") } },
    )
}

private fun clearCookies(site: Site) {
    val cm = CookieManager.getInstance()
    val host = site.domain
    listOf("https://$host", "https://www.$host").forEach { url ->
        cm.getCookie(url)?.split(";")?.forEach { c ->
            val name = c.substringBefore("=").trim()
            cm.setCookie(url, "$name=; Max-Age=0; Path=/")
            cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.$host")
        }
    }
    cm.flush()
}

/** Puts a saved login into the page only when the page really is that site's (never an ad or a redirect elsewhere). */
private fun fillLogin(control: WebControl, site: Site, acc: uk.jj.seederpro.data.SiteAccount, say: (String) -> Unit) {
    val v = control.view ?: return
    val host = runCatching { Uri.parse(v.url).host }.getOrNull().orEmpty().lowercase()
    val allowed = listOfNotNull(site.domain, runCatching { Uri.parse(acc.customUrl).host }.getOrNull()).map { it.lowercase().removePrefix("www.") }
    if (allowed.none { host == it || host.endsWith(".$it") }) { say("This page isn't on ${site.domain}, so your login wasn't filled in."); return }
    v.evaluateJavascript(AutoFill.loginScript(acc.username, acc.password), null)
}

data class Probe(val login: Boolean, val captcha: Boolean, val fileInput: Boolean, val pending: Boolean, val error: Boolean, val url: String)

class WebControl {
    var view: WebView? = null
    internal var restart: () -> Unit = {}
    /** Loads the page again, in a new page view if the last one stopped working. */
    fun again() { val v = view; if (v != null) v.reload() else restart() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SiteWeb(url: String, control: WebControl, onProgress: (Float) -> Unit, onProbe: (Probe) -> Unit, onError: (String?) -> Unit, files: (Array<String>) -> Array<Uri>?, modifier: Modifier = Modifier) {
    var round by remember { mutableIntStateOf(0) }
    var stopped by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(url) }
    control.restart = { if (stopped) { round++; stopped = false } }
    // A page view that has stopped working can't be used again, so it is taken off the screen until Try again.
    if (!stopped) key(round) { AndroidView(modifier = modifier, factory = { ctx ->
        WebView(ctx).apply {
            control.view = this
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.mediaPlaybackRequiresUserGesture = true
            settings.setGeolocationEnabled(false)
            settings.builtInZoomControls = true; settings.displayZoomControls = false
            settings.useWideViewPort = true; settings.loadWithOverviewMode = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val h = request.url.host.orEmpty()
                    return if (AutoFill.blockedHosts.any { h.contains(it) }) WebResourceResponse("text/plain", "utf-8", "".byteInputStream()) else null
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val s = request.url.scheme
                    return s != "https" && s != "http"
                }
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { onError(null) }
                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(AutoFill.probeScript) { raw ->
                        runCatching {
                            val o = JSONObject(JSONObject("{\"v\":$raw}").getString("v"))
                            onProbe(Probe(o.optBoolean("login"), o.optBoolean("captcha"), o.optBoolean("fileInput"), o.optBoolean("pending"), o.optBoolean("error"), o.optString("url")))
                        }
                    }
                }
                /** Without this, Android closes the whole app when a web page crashes, and seeding stops with it. */
                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    view.url?.takeIf { it.startsWith("http") }?.let { page = it }
                    if (control.view === view) control.view = null
                    stopped = true
                    onProgress(1f)
                    onError("The page stopped working and was closed. Seeder Pro is still running.")
                    return true
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) onError(error.description?.toString() ?: "The page didn't load")
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, p: Int) { onProgress(p / 100f) }
                override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    cb.onReceiveValue(files(params.acceptTypes ?: emptyArray())); return true
                }
            }
            loadUrl(page)
        }
    }, onRelease = { it.stopLoading(); it.destroy(); if (control.view === it) control.view = null }) }
}

@Composable
fun AssistedBrowserScreen(nav: NavHostController, subId: String) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val sub = st.submissions.firstOrNull { it.id == subId } ?: run { Page("Publishing", nav) { item { EmptyState("Not found", "This submission was removed.") } }; return }
    val site = Sites.byId(sub.siteId) ?: run { Page("Publishing", nav) { item { EmptyState("Site not available", "This version of Seeder Pro no longer supports that site.") } }; return }
    val t = Store.torrent(sub.torrentId)
    val listing = st.listings.firstOrNull { it.torrentId == sub.torrentId }
    val acc = Store.account(site.id)
    val control = remember { WebControl() }
    var progress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var host by remember { mutableStateOf(site.domain) }
    var filledFor by remember { mutableStateOf("") }
    var finishDialog by remember { mutableStateOf(false) }
    val start = acc.customUrl.ifBlank { site.uploadUrl }

    LaunchedEffect(Unit) { if (sub.status == SubStatus.QUEUED || sub.status == SubStatus.FAILED) Publisher.mark(subId, SubStatus.PUBLISHING, msg = "Upload page opened in Seeder Pro.") }

    fun fill() {
        val l = listing ?: return
        if (filledFor.isEmpty()) filledFor = "manual" // the form has been reached in this visit
        val (title, desc, cat) = Templates.effective(l, site.id)
        control.view?.evaluateJavascript(AutoFill.fillScript(title.take(site.titleMax), Style.to(site.markup, desc), site.categoryNames[cat] ?: cat.label, l.tags.joinToString(", "))) { n ->
            scope.launch { snack.showSnackbar(if ((n.toIntOrNull() ?: 0) > 0) "Filled in $n field${if (n == "1") "" else "s"}. Check them, attach the .torrent if asked, then submit." else "No form found on this page. Go to the site's Upload page first.") }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(site.name, onBack = { nav.popBackStack() }) { StatusPill(sub.status); Spacer(Modifier.width(8.dp)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = extra.muted, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp))
            Text(host, style = MaterialTheme.typography.labelMedium, color = extra.muted, modifier = Modifier.weight(1f))
            Text(t?.name ?: "", style = MaterialTheme.typography.labelMedium, color = extra.muted, maxLines = 1)
        }
        AnimatedVisibility(progress in 0.01f..0.99f) { LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
        if (sub.message.isNotBlank()) Banner(sub.message, if (sub.status == SubStatus.NEEDS_ATTENTION) 1 else 0, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        Box(Modifier.weight(1f)) {
            SiteWeb(start, control, { progress = it }, onProbe = { p ->
                host = runCatching { Uri.parse(p.url).host }.getOrNull() ?: site.domain
                val cur = Store.state.value.submissions.firstOrNull { it.id == subId } ?: return@SiteWeb
                if (cur.status == SubStatus.PUBLISHED || cur.status == SubStatus.PENDING_MODERATION) return@SiteWeb
                when {
                    site.detailPattern?.containsMatchIn(p.url) == true && p.url != start && filledFor.isNotEmpty() -> {
                        Publisher.mark(subId, if (site.moderated || p.pending) SubStatus.PENDING_MODERATION else SubStatus.PUBLISHED, p.url,
                            if (site.moderated || p.pending) "Posted. Waiting for ${site.name}'s moderators." else "Published.")
                        scope.launch { snack.showSnackbar("Listing detected and saved") }
                    }
                    p.pending -> Publisher.mark(subId, SubStatus.PENDING_MODERATION, p.url, "${site.name} says it's waiting for approval.")
                    p.captcha -> Publisher.mark(subId, SubStatus.NEEDS_ATTENTION, msg = "Complete the check on the page, then carry on.")
                    p.login -> Publisher.mark(subId, SubStatus.NEEDS_ATTENTION, msg = "Log in to ${site.name}, then open its Upload page.")
                    p.error -> Publisher.mark(subId, SubStatus.NEEDS_ATTENTION, msg = "${site.name} says your account can't upload yet. ${site.accountRule}")
                    p.fileInput -> {
                        Publisher.mark(subId, SubStatus.PUBLISHING, msg = "Upload form found. Seeder Pro has filled it in; check it, attach the .torrent when asked and submit.")
                        if (filledFor != p.url) { filledFor = p.url; fill() }
                    }
                    else -> Publisher.mark(subId, SubStatus.PUBLISHING, msg = "Find the Upload page on ${site.name}. Seeder Pro fills in the form when it appears.")
                }
            }, onError = { error = it }, files = { accept ->
                val wantsImage = accept.any { it.startsWith("image") || it.contains(".jpg") || it.contains(".png") }
                if (wantsImage && listing?.images?.isNotEmpty() == true) {
                    listing.images.mapIndexedNotNull { n, i -> Store.image(i)?.let { b -> sharedFile(ctx, "image-${n + 1}." + if (b.size > 1 && b[0] == 0x89.toByte()) "png" else "jpg", b) } }.toTypedArray()
                } else t?.let { arrayOf(torrentUri(ctx, it, public = true)) }
            }, modifier = Modifier.fillMaxSize())
            error?.let { e ->
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CloudOff, null, tint = extra.warn, modifier = Modifier.size(48.dp))
                    Gap(10)
                    Text("${site.name} didn't load", style = MaterialTheme.typography.titleLarge)
                    Gap(6)
                    Text(e + if (site.blockedInUk) "\n\nUK internet providers block this site by court order. It may need a VPN." else "", style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                    Gap(16)
                    TextButton(onClick = { error = null; control.again() }) { Text("Try again") }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip({ fill() }, { Text("Fill in details") }, leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp)) })
            if (acc.savePassword && acc.password.isNotEmpty()) AssistChip({ fillLogin(control, site, acc) { scope.launch { snack.showSnackbar(it) } } }, { Text("Fill my login") }, leadingIcon = { Icon(Icons.Rounded.Key, null, Modifier.size(18.dp)) })
            listing?.let { l ->
                val (title, desc, _) = Templates.effective(l, site.id)
                AssistChip({ copy(ctx, "Title", title); scope.launch { snack.showSnackbar("Title copied") } }, { Text("Copy title") })
                AssistChip({ copy(ctx, "Description", Style.to(site.markup, desc)); scope.launch { snack.showSnackbar("Description copied") } }, { Text("Copy description") })
            }
            t?.let { AssistChip({ val m = TorrentLinks.shared(it); copy(ctx, "Magnet", m.link); scope.launch { snack.showSnackbar(if (m.trimmed) "Magnet copied, without your private tracker key" else "Magnet copied") } }, { Text("Copy magnet") }) }
            AssistChip({ finishDialog = true }, { Text("Finish…") }, leadingIcon = { Icon(Icons.Rounded.Flag, null, Modifier.size(18.dp)) })
        }
    }

    if (finishDialog) {
        var link by remember { mutableStateOf(control.view?.url ?: "") }
        AlertDialog(
            onDismissRequest = { finishDialog = false },
            title = { Text("How did it go?") },
            text = {
                Column {
                    Text("Seeder Pro detects most listings by itself. If it didn't, tell it here.", style = MaterialTheme.typography.bodySmall)
                    Gap(8)
                    OutlinedTextField(link, { link = it }, label = { Text("Listing link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Gap(8)
                    TextButton(onClick = { Publisher.mark(subId, SubStatus.PUBLISHED, link.ifBlank { null }, "Marked as published."); finishDialog = false; nav.popBackStack() }) { Text("It's published") }
                    TextButton(onClick = { Publisher.mark(subId, SubStatus.PENDING_MODERATION, link.ifBlank { null }, "Waiting for ${site.name}'s moderators."); finishDialog = false; nav.popBackStack() }) { Text("It's waiting for approval") }
                    TextButton(onClick = { Publisher.mark(subId, SubStatus.FAILED, msg = "Marked as failed."); finishDialog = false; nav.popBackStack() }) { Text("It failed", color = extra.bad) }
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onClick = { finishDialog = false }) { Text("Keep going") } },
        )
    }
}

@Composable
fun SiteLoginScreen(nav: NavHostController, id: String) {
    val site = Sites.byId(id) ?: return
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val acc = Store.account(id)
    val control = remember { WebControl() }
    var progress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf<Boolean?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("${site.name} account", onBack = { nav.popBackStack() })
        AnimatedVisibility(progress in 0.01f..0.99f) { LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()) }
        Banner(when (loggedIn) { true -> "This page shows a login form. Log in and Seeder Pro keeps the session on this phone."; false -> "Looks logged in. Seeder Pro keeps the session on this phone only."; null -> "Log in here once. Seeder Pro never sees or stores your password unless you choose to save it." }, if (loggedIn == true) 1 else 0, Modifier.padding(12.dp))
        Box(Modifier.weight(1f)) {
            SiteWeb(acc.customUrl.ifBlank { site.home }, control, { progress = it }, { p -> loggedIn = p.login }, { error = it }, { null }, Modifier.fillMaxSize())
            error?.let { Text("Didn't load: $it", modifier = Modifier.align(Alignment.Center).padding(24.dp), color = extra.warn) }
        }
        if (acc.savePassword && acc.password.isNotEmpty()) Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(10.dp)) {
            AssistChip({ fillLogin(control, site, acc) { scope.launch { snack.showSnackbar(it) } } }, { Text("Fill my login") }, leadingIcon = { Icon(Icons.Rounded.Key, null, Modifier.size(18.dp)) })
        }
    }
    DisposableEffect(Unit) { onDispose { CookieManager.getInstance().flush() } }
}

@Composable
fun TemplatesScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    var editing by remember { mutableStateOf<Template?>(null) }
    Page("Listing templates", nav, actions = {
        TextButton(onClick = { editing = Template(UUID.randomUUID().toString(), "New template", "{name}", "{name}\n\nSize: {size}\n\n{files}") }) { Text("New") }
    }) {
        item {
            Card {
                Text("Placeholders", style = MaterialTheme.typography.titleSmall)
                Text("{name}  {size}  {count}  {files}  {media}  {licence}  {proof}  {hash}  {magnet}  {date}", style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = MaterialTheme.colorScheme.primary)
                Text("Filled in from each torrent when you apply the template. {media} is video and audio details, and {licence} and {proof} are left out when there are none. Use # for headings and ** for bold.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        st.templates.forEach { t ->
            item(key = t.id) {
                Card(onClick = { editing = t }) {
                    Text(t.name, style = MaterialTheme.typography.titleSmall)
                    Text("${t.category.label} · ${t.title}", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
                }
            }
        }
    }
    editing?.let { e ->
        var tpl by remember(e.id) { mutableStateOf(e) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Template") },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    OutlinedTextField(tpl.name, { tpl = tpl.copy(name = it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(tpl.title, { tpl = tpl.copy(title = it) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(tpl.description, { tpl = tpl.copy(description = it) }, label = { Text("Description") }, minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
                    Gap(6)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Category.entries.forEach { c -> androidx.compose.material3.FilterChip(tpl.category == c, { tpl = tpl.copy(category = c) }, { Text(c.label) }) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { Store.update { s -> s.copy(templates = s.templates.filterNot { it.id == tpl.id } + tpl) }; editing = null }) { Text("Save") } },
            dismissButton = {
                Row {
                    if (st.templates.size > 1 && st.templates.any { it.id == tpl.id }) TextButton(onClick = { Store.update { s -> s.copy(templates = s.templates.filterNot { it.id == tpl.id }) }; editing = null }) { Text("Delete", color = extra.bad) }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }
}

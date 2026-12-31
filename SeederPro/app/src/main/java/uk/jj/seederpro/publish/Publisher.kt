// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.publish

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import uk.jj.seederpro.data.Category
import uk.jj.seederpro.data.Licence
import uk.jj.seederpro.data.Listing
import uk.jj.seederpro.data.Markup
import uk.jj.seederpro.data.SiteAccount
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.data.Submission
import uk.jj.seederpro.data.Template
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.MediaDetails
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.engine.Proof
import uk.jj.seederpro.engine.TorrentLinks
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object Templates {
    fun fileList(t: TorrentRecord, max: Int = 40): String {
        val root = File(t.contentPath)
        if (t.contentPath.isEmpty() || !root.exists()) return "• ${t.name} (${Fmt.bytes(t.totalSize)})"
        if (root.isFile) return "• ${root.name} (${Fmt.bytes(root.length())})"
        val files = PathResolver.files(root, t.excluded)
        val lines = files.take(max).map { "• ${it.relativeTo(root).path} (${Fmt.bytes(it.length())})" }
        return (lines + if (files.size > max) listOf("…and ${files.size - max} more") else emptyList()).joinToString("\n")
    }

    fun licence(t: TorrentRecord): String = when (t.licence) {
        Licence.NONE -> ""
        Licence.OTHER -> if (t.licenceText.isBlank()) "" else "Licence: ${t.licenceText.trim()}"
        else -> "Licence: ${t.licence.line}" + if (t.licence.url.isEmpty()) "" else " ${t.licence.url}"
    }

    fun proof(t: TorrentRecord): String {
        val key = Store.state.value.releaseKey
        return if (!t.proof || key.isEmpty()) "" else "Signed file list available. Release key: ${Proof.publicKey(key)}"
    }

    /** Fills in the placeholders. Reads files, so call it off the main thread. */
    fun render(text: String, t: TorrentRecord): String {
        val root = File(t.contentPath)
        fun has(p: String) = text.contains(p)
        return text
            .replace("{name}", t.name)
            .replace("{size}", Fmt.bytes(t.totalSize))
            .replace("{count}", t.fileCount.toString())
            .replace("{hash}", t.id)
            .replace("{magnet}", TorrentLinks.shared(t).link)
            .replace("{date}", SimpleDateFormat("d MMMM yyyy", Locale.UK).format(Date(t.createdAt)))
            .replace("{licence}", licence(t))
            .replace("{proof}", proof(t))
            .replace("{publisher}", Store.state.value.settings.publisher.trim())
            .replace("{media}", if (has("{media}") && t.contentPath.isNotEmpty() && root.exists()) MediaDetails.describe(PathResolver.files(root, t.excluded)) else "")
            .replace("{files}", if (has("{files}")) fileList(t) else "")
            // a block with nothing in it leaves no gap behind
            .replace(Regex("\n{3,}"), "\n\n").trim()
    }

    fun listingFrom(tpl: Template, t: TorrentRecord): Listing {
        var d = render(tpl.description, t)
        val l = licence(t); if (l.isNotEmpty() && "{licence}" !in tpl.description) d += "\n\n" + l
        return Listing(torrentId = t.id, title = render(tpl.title, t), description = d, category = tpl.category, tags = tpl.tags)
    }

    /** Gives a new torrent a listing from the chosen template, unless it already has one. */
    fun start(t: TorrentRecord, templateId: String?) {
        val st = Store.state.value
        if (st.listings.any { it.torrentId == t.id }) return
        (st.templates.firstOrNull { it.id == templateId } ?: st.templates.firstOrNull())?.let { Store.upsertListing(listingFrom(it, t)) }
    }

    fun effective(l: Listing, siteId: String): Triple<String, String, Category> {
        val o = l.overrides[siteId]; val text = o?.description ?: l.description
        // descriptions written by earlier versions can hold a link with a private tracker key in it
        return Triple(o?.title ?: l.title, Store.torrent(l.torrentId)?.let { TorrentLinks.clean(text, it) } ?: text, o?.category ?: l.category)
    }
}

/**
 * Descriptions are written once, with a few simple marks: **bold**, "# " for a heading, "• " or "- " for a list.
 * Each site gets them in its own style.
 */
object Style {
    private val BOLD = Regex("\\*\\*(.+?)\\*\\*")
    private val LINK = Regex("https?://[^\\s<>\\[\\]\"]+")
    private fun html(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun to(m: Markup, text: String): String = when (m) {
        Markup.PLAIN -> text.lines().joinToString("\n") { BOLD.replace(it.removePrefix("# "), "$1") }
        Markup.MARKDOWN -> text.lines().joinToString("\n") { l -> when { l.startsWith("# ") -> "### " + l.drop(2); l.startsWith("• ") -> "- " + l.drop(2); l.isBlank() -> ""; else -> "$l  " } }
        Markup.BBCODE -> text.lines().joinToString("\n") { l -> if (l.startsWith("# ")) "[b][size=5]${l.drop(2)}[/size][/b]" else LINK.replace(BOLD.replace(l, "[b]$1[/b]")) { "[url]${it.value}[/url]" } }
        Markup.HTML -> buildString {
            var list = false
            text.lines().forEach { l ->
                val item = l.startsWith("• ") || l.startsWith("- ")
                if (item != list) { append(if (item) "<ul>" else "</ul>"); list = item }
                val body = LINK.replace(BOLD.replace(html(if (item || l.startsWith("# ")) l.drop(2) else l), "<b>$1</b>")) { "<a href=\"${it.value}\" rel=\"nofollow\">${it.value}</a>" }
                append(if (item) "<li>$body</li>" else if (l.startsWith("# ")) "<h3>$body</h3>" else if (l.isBlank()) "<br>" else "$body<br>")
            }
            if (list) append("</ul>")
        }
    }

    /** A site's own text as HTML, to preview how it will look there. */
    fun preview(m: Markup, sent: String): String = when (m) {
        Markup.HTML -> sent
        Markup.BBCODE -> html(sent).replace("[b]", "<b>").replace("[/b]", "</b>").replace(Regex("\\[size=\\d+\\]"), "<span style=\"font-size:1.3em\">").replace("[/size]", "</span>").replace(Regex("\\[url\\](.*?)\\[/url\\]"), "<a>$1</a>").replace("\n", "<br>")
        Markup.MARKDOWN -> to(Markup.HTML, sent.lines().joinToString("\n") { it.trimEnd().replace(Regex("^#+ "), "# ") })
        Markup.PLAIN -> html(sent).replace("\n", "<br>")
    }
}

object Preflight {
    enum class Level { BLOCK, WARN, OK }
    data class Issue(val level: Level, val text: String)

    fun check(site: Site, l: Listing, t: TorrentRecord, acc: SiteAccount, seedingConfirmed: Boolean): List<Issue> {
        val out = mutableListOf<Issue>()
        val (title, desc, cat) = Templates.effective(l, site.id)
        if (title.isBlank()) out += Issue(Level.BLOCK, "Add a title.")
        if (title.length > site.titleMax) out += Issue(Level.BLOCK, "Title is ${title.length} characters. ${site.name} allows ${site.titleMax}.")
        if (desc.isBlank()) out += Issue(Level.WARN, "No description. Most sites reject or bury listings without one.")
        site.allowed?.let { if (cat !in it) out += Issue(Level.BLOCK, "${site.name} only accepts: ${site.contentScope}") }
        if (!t.seedHere && !seedingConfirmed) out += Issue(Level.BLOCK, "This phone is not seeding it. Tick \"I'm seeding this elsewhere\" or turn seeding on, or the listing will be a dead link.")
        if (t.seedHere && t.state != uk.jj.seederpro.data.SeedState.SEEDING) out += Issue(Level.WARN, "Seeding is ${t.state.name.lowercase()} for this torrent. Resume it, or the listing will show no seeders.")
        if (site.support == Support.AUTOMATIC && (acc.apiAccess.isBlank() || acc.apiSecret.isBlank()))
            out += Issue(Level.BLOCK, "Add your ${site.name} API keys on the Sites page.")
        if (site.approvalRequired && !acc.uploaderApproved && site.support == Support.ASSISTED)
            out += Issue(Level.WARN, "${site.name} needs approval before you can upload. ${site.accountRule}")
        if (site.dailyLimit > 0 && acc.uploadsDay == today() && acc.uploadsToday >= site.dailyLimit)
            out += Issue(Level.BLOCK, "You have reached ${site.name}'s limit of ${site.dailyLimit} uploads today.")
        if (site.blockedInUk) out += Issue(Level.WARN, "UK internet providers block this site by court order, so it may not open without a VPN.")
        if (t.privateTorrent && site.id !in setOf("rutracker") && !site.own) out += Issue(Level.BLOCK, "This is a private torrent. It only works through its own tracker, so listing it on a public site would be a dead link.")
        if (t.licence == Licence.NONE && site.id == "archive") out += Issue(Level.WARN, "No licence chosen. archive.org asks what people may do with what you share. Pick one on the torrent's page.")
        if (t.dhtOnly) out += Issue(Level.WARN, "This torrent has no trackers (DHT only). Some sites add their own; others may show it with 0 seeders at first.")
        if (out.none { it.level != Level.OK }) out += Issue(Level.OK, "Ready for ${site.name}.")
        return out
    }

    fun today(): Long = System.currentTimeMillis() / 86_400_000L
}

/** Queues, tracks and retries submissions without ever creating a second listing on the same site. */
object Publisher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun existing(torrentId: String, siteId: String) =
        Store.state.value.submissions.firstOrNull { it.torrentId == torrentId && it.siteId == siteId }

    /** Returns the ids of submissions that will be worked on. */
    fun queue(torrentId: String, siteIds: List<String>, seedingElsewhere: Boolean): List<String> {
        val ids = mutableListOf<String>()
        siteIds.forEach { sid ->
            val prev = existing(torrentId, sid)
            when (prev?.status) {
                SubStatus.PUBLISHED, SubStatus.PENDING_MODERATION -> {} // never post twice
                null -> {
                    val s = Submission(UUID.randomUUID().toString(), torrentId, sid, confirmedSeedingElsewhere = seedingElsewhere)
                    Store.upsertSubmission(s); ids += s.id
                }
                else -> {
                    Store.editSubmission(prev.id) { it.copy(status = SubStatus.QUEUED, message = "", confirmedSeedingElsewhere = seedingElsewhere || it.confirmedSeedingElsewhere) }
                    ids += prev.id
                }
            }
        }
        runAutomatic()
        return ids
    }

    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun runAutomatic() {
        val due = Store.state.value.submissions.filter {
            it.status == SubStatus.QUEUED && Sites.byId(it.siteId)?.support == Support.AUTOMATIC && it.retryAt <= System.currentTimeMillis()
        }
        // each submission is worked on by one job at a time, so a double tap never uploads twice
        due.forEach { sub -> if (inFlight.add(sub.id)) scope.launch { try { runArchive(sub) } finally { inFlight.remove(sub.id) } } }
        // re-check items waiting on archive.org
        Store.state.value.submissions.filter { it.siteId == "archive" && it.status == SubStatus.PENDING_MODERATION }
            .forEach { sub -> scope.launch { refreshArchive(sub) } }
    }

    fun mark(id: String, status: SubStatus, url: String? = null, msg: String = "") {
        val before = Store.state.value.submissions.firstOrNull { it.id == id }
        Store.editSubmission(id) { it.copy(status = status, listingUrl = url ?: it.listingUrl, message = msg) }
        if (before != null && status in setOf(SubStatus.PUBLISHED, SubStatus.PENDING_MODERATION) &&
            before.status !in setOf(SubStatus.PUBLISHED, SubStatus.PENDING_MODERATION)) countUpload(before.siteId)
        if (status == SubStatus.PUBLISHED) uk.jj.seederpro.SeederApp.ctx?.let { runCatching { ListingWatch.schedule(it) } }
    }

    private fun countUpload(siteId: String) {
        val a = Store.account(siteId)
        val d = Preflight.today()
        Store.upsertAccount(a.copy(uploadsDay = d, uploadsToday = if (a.uploadsDay == d) a.uploadsToday + 1 else 1))
    }

    // ---- Internet Archive (automatic, documented IAS3 API) ----

    /** Doesn't name the app, so items can't be traced back to it. */
    fun archiveIdentifier(hash: String) = "torrent-" + hash.take(20)

    private suspend fun runArchive(sub: Submission) {
        val t = Store.torrent(sub.torrentId) ?: return mark(sub.id, SubStatus.FAILED, msg = "Torrent no longer exists.")
        val l = Store.state.value.listings.firstOrNull { it.torrentId == t.id } ?: return mark(sub.id, SubStatus.NEEDS_ATTENTION, msg = "Add listing details first.")
        val acc = Store.account("archive")
        if (acc.apiAccess.isBlank() || acc.apiSecret.isBlank()) return mark(sub.id, SubStatus.NEEDS_ATTENTION, msg = "Add your archive.org API keys on the Sites page, then retry.")
        val site = Sites.byId("archive")!!
        val ident = archiveIdentifier(t.id)
        val detail = "https://archive.org/details/$ident"
        Store.editSubmission(sub.id) { it.copy(status = SubStatus.PUBLISHING, attempts = it.attempts + 1, message = "Sending to archive.org…") }

        // Duplicate guard: if the item already exists (for example an earlier attempt that timed out) do not upload again.
        when (val exists = archiveExists(ident)) {
            true -> { mark(sub.id, SubStatus.PENDING_MODERATION, detail, "Already on archive.org. Waiting for it to finish processing."); return }
            null -> { retryLater(sub, "Could not reach archive.org. Seeder Pro will try again shortly."); return }
            false -> {}
        }
        val (title, desc, cat) = Templates.effective(l, "archive")
        val media = site.categoryNames[cat] ?: "data"
        val collection = when (media) {
            "movies" -> "opensource_movies"; "audio" -> "opensource_audio"; "texts" -> "opensource"
            "image" -> "opensource_image"; "software" -> "open_source_software"; else -> "opensource_media"
        }
        // archive.org shows this file to everyone, so it never holds a private tracker key
        val file = Store.torrentBytes(t.id)?.let(TorrentLinks::publicCopy) ?: return mark(sub.id, SubStatus.FAILED, msg = "The saved .torrent is missing.")
        val code = runCatching {
            val url = URL("https://s3.us.archive.org/$ident/${URLEncoder.encode(t.name.take(80), "UTF-8").replace("+", "%20")}.torrent")
            (url.openConnection() as HttpURLConnection).run {
                requestMethod = "PUT"; doOutput = true; connectTimeout = 20_000; readTimeout = 60_000
                setRequestProperty("Authorization", "LOW ${acc.apiAccess}:${acc.apiSecret}")
                setRequestProperty("x-amz-auto-make-bucket", "1")
                setRequestProperty("x-archive-meta-mediatype", media)
                setRequestProperty("x-archive-meta-collection", collection)
                setRequestProperty("x-archive-meta-title", "uri(" + enc(title) + ")")
                setRequestProperty("x-archive-meta-description", "uri(" + encFit(Style.to(Markup.HTML, desc), 6000) + ")")
                if (t.licence.url.isNotEmpty()) setRequestProperty("x-archive-meta-licenseurl", t.licence.url)
                if (l.tags.isNotEmpty()) setRequestProperty("x-archive-meta-subject", "uri(" + enc(l.tags.joinToString(";")) + ")")
                setRequestProperty("x-archive-size-hint", t.totalSize.toString())
                setRequestProperty("Content-Type", "application/x-bittorrent")
                setFixedLengthStreamingMode(file.size)
                outputStream.use { it.write(file) }
                val c = responseCode
                val body = (if (c >= 400) errorStream else inputStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                disconnect()
                c to body
            }
        }.getOrElse { return retryLater(sub, "Upload interrupted (${it.javaClass.simpleName}). Seeder Pro will try again.") }
        when {
            code.first in 200..299 -> mark(sub.id, SubStatus.PENDING_MODERATION, detail, "Accepted. Archive.org is fetching your files from your seed. Keep seeding until it finishes.")
            code.first == 401 || code.first == 403 -> mark(sub.id, SubStatus.NEEDS_ATTENTION, msg = "archive.org rejected your API keys. Check them on the Sites page.")
            code.first == 503 || code.first == 429 -> retryLater(sub, "archive.org is busy. Seeder Pro will try again later.")
            else -> mark(sub.id, SubStatus.FAILED, msg = "archive.org said: ${tagText(code.second, "Message") ?: "error ${code.first}"}")
        }
    }

    private suspend fun refreshArchive(sub: Submission) {
        val t = Store.torrent(sub.torrentId) ?: return
        val ident = archiveIdentifier(t.id)
        val json = runCatching { get("https://archive.org/metadata/$ident") }.getOrNull() ?: return
        val files = runCatching { JSONObject(json).optJSONArray("files") }.getOrNull() ?: return
        val hasContent = (0 until files.length()).any {
            val o = files.getJSONObject(it); val src = o.optString("source"); val name = o.optString("name")
            src == "original" && !name.endsWith(".torrent") && !name.endsWith("_meta.xml") && !name.endsWith("_files.xml")
        }
        if (hasContent) mark(sub.id, SubStatus.PUBLISHED, "https://archive.org/details/$ident", "Live on archive.org.")
        delay(10)
    }

    private fun archiveExists(ident: String): Boolean? = runCatching {
        val body = get("https://archive.org/metadata/$ident")
        body.trim() != "{}" && JSONObject(body).has("metadata")
    }.getOrNull()

    private fun retryLater(sub: Submission, msg: String) {
        val backoff = (60_000L shl minOf(sub.attempts, 6))
        Store.editSubmission(sub.id) { it.copy(status = SubStatus.QUEUED, message = msg, retryAt = System.currentTimeMillis() + backoff) }
        scope.launch { delay(backoff); runAutomatic() }
    }

    // ---- listing watch ----

    /** Looks at published pages to see whether they're still there. Only reads the page; nothing is sent. */
    fun watch(vpn: Boolean, only: String? = null): List<Submission> {
        val now = System.currentTimeMillis(); val lost = ArrayList<Submission>()
        Store.state.value.submissions.filter { it.status == SubStatus.PUBLISHED && it.listingUrl?.startsWith("https://") == true && (only == it.id || (only == null && now - it.watchedAt > 20 * 3_600_000L)) }.forEach { sub ->
            val site = Sites.byId(sub.siteId)
            if (only == null && site?.blockedInUk == true && !vpn) return@forEach // would only find the provider's block page
            when (seen(sub.listingUrl!!, sub.torrentId)) {
                true -> Store.editSubmission(sub.id) { it.copy(watchedAt = now, gone = false) }
                false -> { if (!sub.gone) lost += sub; Store.editSubmission(sub.id) { it.copy(watchedAt = now, gone = true) } }
                null -> if (only != null) Store.editSubmission(sub.id) { it.copy(message = "The page couldn't be checked just now. Open it to look for yourself.") }
            }
        }
        return lost
    }

    /** True if the page is there, false if the site says it isn't, null if it can't be told (a login, a check for robots, no connection). */
    private fun seen(url: String, hash: String): Boolean? = runCatching {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 15_000; readTimeout = 20_000; setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36")
            try {
                when (responseCode) {
                    404, 410 -> false
                    200 -> { val t = inputStream.bufferedReader().use { r -> val b = CharArray(400_000); var n = 0; while (n < b.size) { val x = r.read(b, n, b.size - n); if (x < 0) break; n += x }; String(b, 0, n) }.lowercase()
                        if (hash in t) true else if (Regex("(torrent|topic|page|listing|item|тема) (was |has been |is )?(not found|deleted|removed|does ?n[o']t exist|не найдена|удалена)|error 404").containsMatchIn(t)) false else if ("captcha" in t || "just a moment" in t) null else true }
                    else -> null
                }
            } finally { disconnect() }
        }
    }.getOrNull()

    private fun get(u: String): String = (URL(u).openConnection() as HttpURLConnection).run {
        connectTimeout = 15_000; readTimeout = 20_000
        val b = inputStream.bufferedReader().use { it.readText() }; disconnect(); b
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Encodes text for a header, shortening it so the header stays within what servers accept. */
    private fun encFit(s: String, max: Int): String {
        var t = s; var e = enc(t)
        while (e.length > max && t.length > 20) { t = t.take((t.length * 0.8).toInt()).trimEnd() + "…"; e = enc(t) }
        return e
    }
    private fun tagText(xml: String, tag: String) = Regex("<$tag>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
}

/** JavaScript injected into assisted upload pages. Fills fields; never presses submit. */
object AutoFill {
    private fun js(s: String) = JSONObject.quote(s)

    fun fillScript(title: String, desc: String, category: String, tags: String): String = """
        (function(){
          var T=${js(title)}, D=${js(desc)}, C=${js(category)}, G=${js(tags)};
          function vis(e){return !!(e.offsetWidth||e.offsetHeight||e.getClientRects().length);}
          function setv(e,v){var p=Object.getPrototypeOf(e);var d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set){d.set.call(e,v);}else{e.value=v;}
            e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
          var filled=0;
          var ins=[].slice.call(document.querySelectorAll('input[type=text],input:not([type])')).filter(vis);
          var t=ins.find(function(e){return /name|title|subject|topic/i.test((e.name||'')+(e.id||'')+(e.placeholder||''));});
          if(t){setv(t,T);filled++;}
          var tg=ins.find(function(e){return /tag|keyword/i.test((e.name||'')+(e.id||'')+(e.placeholder||''));});
          if(tg&&G){setv(tg,G);filled++;}
          var tas=[].slice.call(document.querySelectorAll('textarea')).filter(vis);
          var d=tas.find(function(e){return /desc|info|text|nfo|message|body|content/i.test((e.name||'')+(e.id||''));})||tas.sort(function(a,b){return (b.rows||0)-(a.rows||0);})[0];
          if(d){setv(d,D);filled++;}
          if(C){var parts=C.toLowerCase().split('/').map(function(s){return s.trim();});
            [].slice.call(document.querySelectorAll('select')).filter(vis).forEach(function(s){
              var best=null,score=0;[].slice.call(s.options).forEach(function(o){var tx=o.text.toLowerCase();var sc=0;
                parts.forEach(function(p){if(p&&tx.indexOf(p)>=0)sc+=p.length;});if(sc>score){score=sc;best=o;}});
              if(best&&score>2){s.value=best.value;s.dispatchEvent(new Event('change',{bubbles:true}));filled++;}});}
          return filled;
        })();
    """.trimIndent()

    fun loginScript(user: String, pass: String): String = """
        (function(){
          function setv(e,v){var p=Object.getPrototypeOf(e);var d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set){d.set.call(e,v);}else{e.value=v;}
            e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
          var p=document.querySelector('input[type=password]'); if(!p) return 0;
          var f=p.form||document; var u=f.querySelector('input[type=email],input[name*=user i],input[name*=login i],input[name*=email i],input[type=text]');
          if(u) setv(u, ${js(user)}); setv(p, ${js(pass)}); return 1;
        })();
    """.trimIndent()

    /** Reports what the page needs so the submission can pause with a clear reason. */
    const val probeScript = """
        (function(){
          var h=document.documentElement.innerHTML.toLowerCase();
          var txt=(document.body?document.body.innerText:'').toLowerCase();
          var r={
            login: !!document.querySelector('input[type=password]'),
            captcha: /recaptcha|hcaptcha|turnstile|cf-chl|captcha/.test(h),
            fileInput: !!document.querySelector('input[type=file]'),
            pending: /awaiting (approval|moderation)|pending (approval|moderation|review)|will be (reviewed|checked)|is being checked/.test(txt),
            error: /(you are not allowed|permission denied|not authori[sz]ed|upload (is )?disabled|banned)/.test(txt),
            url: location.href
          };
          return JSON.stringify(r);
        })();
    """

    /** Small, local block list so ad networks on torrent sites cannot load inside Seeder. */
    val blockedHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "adservice.google", "popads.net", "popcash.net", "propellerads",
        "adsterra", "exoclick", "juicyads", "trafficjunky", "onclickads", "adcash", "hilltopads", "a-ads.com",
        "clickadu", "mgid.com", "taboola", "outbrain", "revcontent", "zeroredirect", "adnxs.com", "rubiconproject",
        "pubmatic", "criteo", "google-analytics.com", "googletagmanager.com", "hotjar", "yandex.ru/metrika", "mc.yandex",
        "scorecardresearch", "quantserve", "facebook.net", "pushame", "onesignal.com", "notix.io",
    )
}

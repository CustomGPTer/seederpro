// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.publish

import uk.jj.seederpro.data.AppState
import uk.jj.seederpro.data.Listing
import uk.jj.seederpro.data.Markup
import uk.jj.seederpro.data.TorrentRecord
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.TorrentLinks
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Lists of the library to keep or open elsewhere, and a ready-made web page of the user's releases. */
object Exporter {
    enum class Kind(val label: String, val about: String, val ext: String, val mime: String) {
        PAGE("Web page", "Opens in any browser, with a search box", "html", "text/html"),
        SHEET("Spreadsheet", "A CSV file for Excel, Sheets or LibreOffice", "csv", "text/csv"),
        MAGNETS("Magnet links", "One link per line", "txt", "text/plain"),
    }

    private fun h(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun x(s: String) = h(s.filter { it == '\n' || it == '\t' || it >= ' ' }).replace("'", "&#39;")
    private fun day(t: Long) = SimpleDateFormat("d MMM yyyy", Locale.UK).format(Date(t))

    /** Text cells that start like a formula are made safe, so a file name can't run anything in a spreadsheet. */
    private fun cell(s: String) = "\"" + (if (s.isNotEmpty() && s[0] in "=+-@\t") "'$s" else s).replace("\"", "\"\"") + "\""

    /** Lists can be passed on, so they hold the same links other people are given. */
    private fun link(t: TorrentRecord) = TorrentLinks.shared(t).link

    fun write(kind: Kind, out: OutputStream, list: List<TorrentRecord>) {
        val w = out.bufferedWriter()
        when (kind) {
            Kind.MAGNETS -> list.forEach { w.write(link(it)); w.write("\n") }
            Kind.SHEET -> {
                w.write("\uFEFFName,Size (bytes),Files,Made,State,Shared (bytes),Ratio,Other full copies,Tags,Licence,Private,Hash,Magnet link\r\n")
                list.forEach { t -> w.write(listOf(cell(t.name), t.totalSize, t.fileCount, cell(day(t.createdAt)), cell(t.state.name.lowercase()), t.uploadedBase, Fmt.ratio(t.uploadedBase, t.totalSize), if (t.otherCopies < 0) "" else t.otherCopies, cell(t.tags.joinToString("; ")), cell(t.licence.label), if (t.privateTorrent) "yes" else "no", t.id, cell(link(t))).joinToString(",") + "\r\n") }
            }
            Kind.PAGE -> {
                w.write(head("My torrents") + "<h1>My torrents</h1><p class=m>${list.size} torrents, ${Fmt.bytes(list.sumOf { it.totalSize })}. Saved ${day(System.currentTimeMillis())}.</p><input id=q placeholder=\"Search\" oninput=\"var v=this.value.toLowerCase();document.querySelectorAll('.r').forEach(function(e){e.hidden=e.textContent.toLowerCase().indexOf(v)<0})\">")
                list.forEach { t -> w.write("<div class=r><a href=\"${h(link(t))}\">${h(t.name)}</a><div class=m>${Fmt.bytes(t.totalSize)}, ${t.fileCount} files, made ${day(t.createdAt)}, shared ${Fmt.bytes(t.uploadedBase)}${if (t.tags.isEmpty()) "" else ", " + h(t.tags.joinToString(", "))}</div><div class=h>${t.id}</div></div>\n") }
                w.write("</body></html>")
            }
        }
        w.flush()
    }

    private fun head(title: String) = "<!DOCTYPE html><html lang=en><head><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><title>${h(title)}</title><style>" +
        ":root{color-scheme:light dark;--b:#f6f7fa;--c:#fff;--t:#141a24;--m:#5d6878;--a:#0b7f5b;--l:#dfe4ec}@media(prefers-color-scheme:dark){:root{--b:#0b0f16;--c:#131b28;--t:#e8eef6;--m:#92a0b4;--a:#f6cb52;--l:#243044}}" +
        "*{box-sizing:border-box}body{margin:0 auto;max-width:860px;padding:32px 18px 60px;background:var(--b);color:var(--t);font:16px/1.55 system-ui,sans-serif}h1{font-size:30px;margin:0 0 4px}h2{font-size:20px;margin:0 0 4px;overflow-wrap:anywhere}.m{color:var(--m);font-size:14px}.h{color:var(--m);font:12px ui-monospace,monospace;overflow-wrap:anywhere}" +
        ".r,.p{background:var(--c);border:1px solid var(--l);border-radius:16px;padding:16px 18px;margin:14px 0}a{color:var(--a)}.r a{font-weight:600;text-decoration:none;overflow-wrap:anywhere}input{width:100%;padding:12px 14px;border-radius:12px;border:1px solid var(--l);background:var(--c);color:var(--t);font:inherit;margin-top:14px}.g{display:inline-block;margin:10px 8px 0 0;padding:9px 16px;border-radius:10px;background:var(--a);color:var(--c);text-decoration:none;font-weight:600}.g.s{background:none;color:var(--a);border:1px solid var(--a)}.d{margin:10px 0 0;overflow-wrap:anywhere}</style></head><body>"

    data class Release(val t: TorrentRecord, val listing: Listing?, val torrent: ByteArray?, val proof: Pair<String, String>?)

    /** Torrents that make sense on a public page: private ones only work through their own tracker, so they're left out. */
    fun publishable(s: AppState) = s.torrents.filter { !it.privateTorrent }

    /**
     * A zip with index.html, feed.xml, the .torrent files and any signed file lists, ready to put on any web space.
     * [address] is where it will live. The feed needs it, because feed readers want full links.
     */
    fun releasePage(out: OutputStream, title: String, by: String, address: String, list: List<Release>, publicKey: String) {
        val base = address.trim().let { if (it.isEmpty() || it.endsWith("/")) it else "$it/" }
        val zip = ZipOutputStream(out)
        fun put(n: String, b: ByteArray) { zip.putNextEntry(ZipEntry(n)); zip.write(b); zip.closeEntry() }
        val sorted = list.map { it.copy(torrent = it.torrent?.let(TorrentLinks::publicCopy)) }.sortedByDescending { it.t.createdAt }
        val page = StringBuilder(head(title).replace("</head>", "<link rel=alternate type=\"application/rss+xml\" title=\"${h(title)}\" href=\"feed.xml\"></head>"))
        page.append("<h1>${h(title)}</h1><p class=m>${if (by.isBlank()) "" else "By ${h(by)}. "}${sorted.size} release${if (sorted.size == 1) "" else "s"}. <a href=\"feed.xml\">RSS feed</a></p>")
        sorted.forEach { r ->
            val t = r.t
            page.append("<section class=p id=\"${t.id}\"><h2>${h(r.listing?.title?.ifBlank { null } ?: t.name)}</h2><div class=m>${Fmt.bytes(t.totalSize)}, ${t.fileCount} file${if (t.fileCount == 1) "" else "s"}, ${day(t.createdAt)}${if (t.licence.url.isNotEmpty()) ", <a href=\"${t.licence.url}\">${h(t.licence.label)}</a>" else ""}</div>")
            r.listing?.description?.ifBlank { null }?.let { page.append("<div class=d>${Style.to(Markup.HTML, it)}</div>") }
            page.append("<a class=g href=\"${h(link(t))}\">Magnet link</a>")
            if (r.torrent != null) page.append("<a class=\"g s\" href=\"torrents/${t.id}.torrent\" download=\"${h(t.name)}.torrent\">.torrent</a>")
            if (r.proof != null) page.append("<a class=\"g s\" href=\"proof/${t.id}/SHA256SUMS\">File list</a><a class=\"g s\" href=\"proof/${t.id}/SHA256SUMS.minisig\">Signature</a>")
            page.append("<div class=h style=\"margin-top:10px\">${t.id}</div></section>")
        }
        if (publicKey.isNotEmpty() && list.any { it.proof != null }) page.append("<section class=p><h2>Check a release</h2><p class=m>File lists are signed with this key. With <a href=\"https://jedisct1.github.io/minisign/\">minisign</a>: minisign -Vm SHA256SUMS -P KEY, then sha256sum -c SHA256SUMS.</p><div class=h>${h(publicKey)}</div></section>")
        put("index.html", (page.toString() + "</body></html>").toByteArray())
        val rfc = DateTimeFormatter.RFC_1123_DATE_TIME
        fun date(t: Long) = rfc.format(Instant.ofEpochMilli(t).atZone(ZoneOffset.UTC))
        val feed = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<rss version=\"2.0\"><channel><title>${x(title)}</title><link>${x(base.ifEmpty { "index.html" })}</link><description>${x(title)}</description><lastBuildDate>${date(System.currentTimeMillis())}</lastBuildDate>\n")
        sorted.forEach { r ->
            val t = r.t
            feed.append("<item><title>${x(r.listing?.title?.ifBlank { null } ?: t.name)}</title><guid isPermaLink=\"false\">${t.id}</guid><pubDate>${date(t.createdAt)}</pubDate><link>${x(if (r.torrent != null && base.isNotEmpty()) base + "torrents/${t.id}.torrent" else link(t))}</link>")
            if (r.torrent != null && base.isNotEmpty()) feed.append("<enclosure url=\"${x(base)}torrents/${t.id}.torrent\" length=\"${r.torrent.size}\" type=\"application/x-bittorrent\"/>")
            feed.append("<description>${x((r.listing?.description?.ifBlank { null }?.let { Style.to(Markup.HTML, it) } ?: Fmt.bytes(t.totalSize)))}</description></item>\n")
        }
        put("feed.xml", (feed.toString() + "</channel></rss>\n").toByteArray())
        sorted.forEach { r -> r.torrent?.let { put("torrents/${r.t.id}.torrent", it) }; r.proof?.let { put("proof/${r.t.id}/SHA256SUMS", it.first.toByteArray()); put("proof/${r.t.id}/SHA256SUMS.minisig", it.second.toByteArray()) } }
        zip.finish()
    }
}

// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import uk.jj.seederpro.data.Handover
import uk.jj.seederpro.data.Remote
import uk.jj.seederpro.data.RemoteKind
import uk.jj.seederpro.data.SeedState
import uk.jj.seederpro.data.Store
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Talks to a torrent app on the user's own computer. Only ever over HTTPS. Home computers usually have a
 * certificate they made themselves, which Android can't vouch for, so the user confirms its fingerprint once
 * and from then on only that exact certificate is accepted.
 */
class RemoteClient(private val r: Remote) {
    /** The computer's certificate isn't one Android knows. [fingerprint] is shown to the user to confirm. */
    class NewCertificate(val fingerprint: String) : IOException("This computer uses its own certificate.")
    class Refused(m: String) : IOException(m)
    data class Progress(val found: Boolean, val part: Float, val note: String = "")

    private val base = r.url.trim().trimEnd('/')
    private var cookie = ""
    private var session = ""
    init { if (!base.startsWith("https://", true)) throw Refused("The address has to start with https://") }

    companion object {
        fun fingerprint(c: X509Certificate) = MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString(":") { "%02X".format(it) }
        fun client(r: Remote) = RemoteClient(r)
    }

    @SuppressLint("CustomX509TrustManager")
    private class Pinned(private val expected: String) : X509TrustManager {
        var seen: String? = null
        private val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run { init(null as java.security.KeyStore?); trustManagers.first { it is X509TrustManager } as X509TrustManager }
        override fun checkClientTrusted(c: Array<X509Certificate>, a: String) = throw CertificateException()
        override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {
            val f = fingerprint(c[0])
            if (expected.isNotEmpty()) { if (f != expected) throw CertificateException("The computer's certificate has changed."); return }
            try { system.checkServerTrusted(c, a) } catch (e: CertificateException) { seen = f; throw e }
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }

    private class Reply(val code: Int, val text: String, val header: (String) -> String?, val cookies: List<String>)

    private fun call(path: String, body: ByteArray? = null, type: String = "", headers: Map<String, String> = emptyMap()): Reply {
        val pin = Pinned(r.certificate)
        val c = URL(base + path).openConnection() as HttpsURLConnection
        try {
            c.sslSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(pin), null) }.socketFactory
            // a pinned certificate is the exact one the user confirmed, so its name (often just "localhost") doesn't matter
            if (r.certificate.isNotEmpty()) c.setHostnameVerifier { _, s -> runCatching { fingerprint(s.peerCertificates[0] as X509Certificate) == r.certificate }.getOrDefault(false) }
            c.connectTimeout = 12_000; c.readTimeout = 40_000; c.instanceFollowRedirects = false
            c.setRequestProperty("Referer", base); c.setRequestProperty("Origin", base.split('/').take(3).joinToString("/"))
            if (cookie.isNotEmpty()) c.setRequestProperty("Cookie", cookie)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", type); c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
            val code = c.responseCode
            val text = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            return Reply(code, text, { c.getHeaderField(it) }, c.headerFields.filter { it.key.equals("Set-Cookie", true) }.values.flatten())
        } catch (e: javax.net.ssl.SSLException) {
            pin.seen?.let { throw NewCertificate(it) }
            if (r.certificate.isNotEmpty()) throw Refused("The computer's certificate has changed since you confirmed it. If you changed it yourself, remove this computer and add it again.")
            throw Refused("A secure connection couldn't be made. Check that HTTPS is switched on in ${r.kind.label}.")
        } catch (e: java.net.UnknownHostException) { throw Refused("No computer was found at that address.") }
        catch (e: java.net.SocketTimeoutException) { throw Refused("The computer didn't answer. Check that it's on, on the same network, and that ${r.kind.label} is running.") }
        catch (e: java.net.ConnectException) { throw Refused("The computer refused the connection. Check the address and port, and that ${r.kind.label}'s web access is on.") }
        finally { c.disconnect() }
    }

    private fun form(vararg p: Pair<String, String>) = p.joinToString("&") { URLEncoder.encode(it.first, "UTF-8") + "=" + URLEncoder.encode(it.second, "UTF-8") }.toByteArray()
    private val formType = "application/x-www-form-urlencoded"

    // ---- qBittorrent ----

    private fun login() {
        if (cookie.isNotEmpty()) return
        val a = call("/api/v2/auth/login", form("username" to r.user, "password" to r.password), formType)
        if (a.code == 403) throw Refused("qBittorrent has blocked this phone after too many wrong logins. Restart qBittorrent, or wait an hour.")
        if (a.code == 401 || a.text.trim() == "Fails.") throw Refused("qBittorrent didn't accept that user name and password.")
        if (a.code !in 200..299) throw Refused("qBittorrent answered with an error (${a.code}).")
        cookie = a.cookies.joinToString("; ") { it.substringBefore(';') }
    }

    // ---- Transmission ----

    private fun rpc(method: String, args: JSONObject): JSONObject {
        val body = JSONObject().put("method", method).put("arguments", args).toString().toByteArray()
        repeat(2) {
            val h = HashMap<String, String>()
            if (r.user.isNotEmpty()) h["Authorization"] = "Basic " + Base64.getEncoder().encodeToString("${r.user}:${r.password}".toByteArray())
            if (session.isNotEmpty()) h["X-Transmission-Session-Id"] = session
            val a = call(if (base.endsWith("/rpc")) "" else "/transmission/rpc", body, "application/json", h)
            when (a.code) {
                409 -> { session = a.header("X-Transmission-Session-Id") ?: throw Refused("Transmission's reply wasn't understood.") }
                401 -> throw Refused("Transmission didn't accept that user name and password.")
                403 -> throw Refused("Transmission doesn't allow this phone to connect. Add its address to Transmission's allowed list.")
                200 -> { val o = JSONObject(a.text); if (o.optString("result") != "success") throw Refused("Transmission said: ${o.optString("result")}"); return o.optJSONObject("arguments") ?: JSONObject() }
                else -> throw Refused("Transmission answered with an error (${a.code}).")
            }
        }
        throw Refused("Transmission's reply wasn't understood.")
    }

    /** Checks the address, certificate and login. Returns the app's version. */
    fun test(): String = when (r.kind) {
        RemoteKind.QBITTORRENT -> { login(); val a = call("/api/v2/app/version"); if (a.code != 200) throw Refused("qBittorrent didn't accept the login."); "qBittorrent " + a.text.trim() }
        RemoteKind.TRANSMISSION -> "Transmission " + rpc("session-get", JSONObject().put("fields", JSONArray(listOf("version")))).optString("version")
    }

    fun add(name: String, torrent: ByteArray) {
        when (r.kind) {
            RemoteKind.QBITTORRENT -> {
                login()
                val b = "----" + java.util.UUID.randomUUID().toString().replace("-", ""); val o = ByteArrayOutputStream()
                o.write("--$b\r\nContent-Disposition: form-data; name=\"torrents\"; filename=\"${PathResolver.safeName(name).replace("\"", "")}.torrent\"\r\nContent-Type: application/x-bittorrent\r\n\r\n".toByteArray()); o.write(torrent); o.write("\r\n--$b--\r\n".toByteArray())
                val a = call("/api/v2/torrents/add", o.toByteArray(), "multipart/form-data; boundary=$b")
                if (a.code == 415) throw Refused("qBittorrent couldn't read the .torrent.")
                // 409 and "Fails." also mean it's already there, which is fine: progress is checked next
                if (a.code !in 200..299 && a.code != 409) throw Refused("qBittorrent answered with an error (${a.code}).")
            }
            RemoteKind.TRANSMISSION -> rpc("torrent-add", JSONObject().put("metainfo", Base64.getEncoder().encodeToString(torrent)))
        }
    }

    fun progress(id: String): Progress = when (r.kind) {
        RemoteKind.QBITTORRENT -> {
            login()
            val a = JSONArray(call("/api/v2/torrents/info?hashes=$id").text)
            if (a.length() == 0) Progress(false, 0f) else a.getJSONObject(0).let { Progress(true, it.optDouble("progress", 0.0).toFloat(), it.optString("state")) }
        }
        RemoteKind.TRANSMISSION -> {
            val a = rpc("torrent-get", JSONObject().put("ids", JSONArray(listOf(id))).put("fields", JSONArray(listOf("percentDone", "leftUntilDone", "status", "errorString")))).optJSONArray("torrents")
            if (a == null || a.length() == 0) Progress(false, 0f) else a.getJSONObject(0).let { Progress(true, if (it.optLong("leftUntilDone", 1) == 0L && it.optDouble("percentDone") >= 0.9999) 1f else it.optDouble("percentDone", 0.0).toFloat(), it.optString("errorString")) }
        }
    }
}

/** Sends torrents to the user's computer, watches it download them from the phone, and stops seeding here once it has everything. */
object Handovers {
    /** Off the main thread. Throws with a plain reason if it didn't work. */
    fun send(id: String, remoteId: String, stopHere: Boolean) {
        val t = Store.torrent(id) ?: throw IOException("This torrent was removed.")
        val r = Store.state.value.remotes.firstOrNull { it.id == remoteId } ?: throw IOException("That computer was removed.")
        RemoteClient(r).add(t.name, Store.torrentBytes(id) ?: throw IOException("The saved .torrent is missing."))
        Store.editTorrent(id) { it.copy(handover = Handover(remoteId, System.currentTimeMillis(), stopHere = stopHere)) }
        Store.logEvent("${t.name}: sent to ${r.name}.", 0)
        TorrentEngine.reannounce(id)
    }

    fun check(ctx: Context, only: String? = null) {
        if (!Store.canSeed) return
        val st = Store.state.value
        st.torrents.filter { it.handover?.done == false && (only == null || it.id == only) }.groupBy { it.handover!!.remoteId }.forEach { (rid, list) ->
            val r = st.remotes.firstOrNull { it.id == rid } ?: return@forEach
            val c = runCatching { RemoteClient(r) }.getOrNull() ?: return@forEach
            list.forEach { t ->
                val now = System.currentTimeMillis()
                runCatching { c.progress(t.id) }.onSuccess { p ->
                    val done = p.found && p.part >= 1f
                    Store.editTorrent(t.id) { it.copy(handover = it.handover?.copy(progress = p.part, done = done, checkedAt = now, note = if (!p.found) "It isn't in ${r.name}'s list yet." else "")) }
                    if (done) {
                        val stop = t.handover!!.stopHere && t.state == SeedState.SEEDING
                        Store.logEvent("${t.name}: ${r.name} has all of it" + if (stop) " and has taken over, so seeding here stopped." else ".", 0)
                        if (stop) Creation.stopSeeding(ctx, t.id, SeedState.ELSEWHERE, "${r.name} has taken over seeding.")
                    }
                }.onFailure { e -> Store.editTorrent(t.id) { it.copy(handover = it.handover?.copy(checkedAt = now, note = e.plain("The computer couldn't be reached."))) } }
            }
        }
    }
}

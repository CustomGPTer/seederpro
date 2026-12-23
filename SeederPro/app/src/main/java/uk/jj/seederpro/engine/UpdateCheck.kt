// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.libtorrent4j.Ed25519
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** Reads torusapps.com's signed catalogue. Nothing is downloaded inside the app; the button opens the app's page. */
object UpdateCheck {
    private const val PUB = "w0UBOBm/Y9AEHf0UmYVuuedWubQzc2T6RRHzhpZuSYM="
    private const val CAT = "https://torusapps.com/catalogue.json"

    fun verify(catalogue: ByteArray, sigB64: String): Boolean = runCatching {
        Ed25519.verify(Base64.getDecoder().decode(sigB64.trim()), catalogue, Base64.getDecoder().decode(PUB))
    }.getOrDefault(false)

    /** Returns the newer version name, or null if up to date, unlisted or the signature fails. */
    fun newerVersion(catalogue: ByteArray, currentCode: Int, id: String = "seederpro"): String? {
        val root = Json.parseToJsonElement(catalogue.decodeToString())
        val apps = if (root is kotlinx.serialization.json.JsonArray) root else root.jsonObject["apps"]?.jsonArray ?: return null
        apps.forEach { e ->
            val o = e.jsonObject
            if (o["id"]?.jsonPrimitive?.content == id && (o["version_code"]?.jsonPrimitive?.intOrNull ?: 0) > currentCode) return o["version"]?.jsonPrimitive?.content
        }
        return null
    }

    fun check(currentCode: Int): String? = runCatching {
        val cat = get(CAT); val sig = get("$CAT.sig").decodeToString()
        if (!verify(cat, sig)) null else newerVersion(cat, currentCode)
    }.getOrNull()

    private fun get(u: String): ByteArray = (URL(u).openConnection() as HttpURLConnection).run {
        connectTimeout = 10_000; readTimeout = 15_000
        val b = inputStream.use { it.readBytes() }; disconnect(); b
    }
}

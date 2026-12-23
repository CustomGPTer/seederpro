// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import javax.net.ssl.SSLException

private val technical = Regex("\\b[a-z]+(\\.[a-z0-9]+)+\\.[A-Z]\\w+|\\w+(Exception|Error)\\b|\\bE[A-Z]{3,}\\b|\\berrno\\b|/data/|SQLITE|Expected |code \\d+")

/** What went wrong, in words anyone can follow. Seeder Pro's own messages are kept; Android's and Java's never reach the screen. */
fun Throwable.plain(fallback: String): String {
    val chain = generateSequence(this) { it.cause }.take(8).toList()
    if (chain.any { it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true }) return "This phone has run out of space."
    return when (this) {
        is OutOfMemoryError -> "This phone ran out of memory. Close other apps and try again."
        is SSLException -> if (chain.any { it is java.security.cert.CertificateException || it is java.security.cert.CertPathValidatorException }) "Its security certificate isn't one this phone trusts." else "A secure connection couldn't be made."
        is UnknownHostException -> "Its address couldn't be found."
        is SocketTimeoutException -> "It took too long to answer."
        is ConnectException, is NoRouteToHostException, is SocketException -> "It couldn't be reached."
        is FileNotFoundException -> "A file is missing or can't be opened."
        is GeneralSecurityException -> fallback
        else -> message?.takeIf { it.isNotBlank() && it.length < 400 && !technical.containsMatchIn(it) } ?: fallback
    }
}

/** The torrent engine's own words for a file problem, made plain. */
fun fileTrouble(m: String): String = when {
    "No such file" in m || "not found" in m -> "Its files have been moved or deleted. Open the torrent to find them."
    "ermission" in m || "denied" in m || "not permitted" in m -> "Android isn't letting Seeder Pro read its files. Check file access in Settings."
    "space" in m -> "This phone has run out of space."
    "mismatch" in m || "size" in m || "end of file" in m -> "Its files have changed since the torrent was made."
    else -> "Its files couldn't be read."
}

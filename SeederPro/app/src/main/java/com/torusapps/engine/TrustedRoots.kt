// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.torusapps.engine

import android.util.Log
import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Hands the torrent engine the certificate authorities Android trusts, read afresh each time it starts, so secure
 * (https) trackers are checked like any other secure address. See native/engine_trust.cpp.
 */
object TrustedRoots {
    @JvmStatic private external fun install(certificates: Array<ByteArray>): Int

    /** Call once the engine's library is loaded and before its session starts. If this fails, https trackers are refused. */
    fun start(): Boolean = try {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val roots = factory.trustManagers.filterIsInstance<X509TrustManager>().flatMap { it.acceptedIssuers.asList() }
        install(roots.map { it.encoded }.toTypedArray()) > 0
    } catch (t: Throwable) { runCatching { Log.w("SeederPro", "Trusted certificates unavailable") }; false }
}

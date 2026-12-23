// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com. Based on DHT Crawler Pro.
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.security

import uk.jj.seederpro.engine.plain
import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Optional fingerprint or face unlock: the library key is wrapped by an Android Keystore key that only
 * works after a strong biometric check, and that key stops working if a new fingerprint or face is
 * added to the phone. Needs Android 11 or later.
 */
object Biometrics {
    private const val ALIAS = "seederpro-biometric-v1"
    private val USE_PASSWORD get() = "Use your ${AppLock.word} to continue."
    private data class Prompt(val owner: Activity, val signal: CancellationSignal)
    @Volatile private var active: Prompt? = null

    private fun saved(c: Context) = File(c.filesDir, "library-biometric")
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun available(c: Context): Boolean = Build.VERSION.SDK_INT >= 30 && try {
        c.getSystemService(BiometricManager::class.java).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (_: Exception) { false }

    fun enrolled(c: Context) = saved(c).let { it.isFile && it.length() == 60L }

    fun forget(c: Context): Boolean {
        var ok = true
        for (f in listOf(saved(c), File(c.filesDir, "library-biometric.new"))) if (f.exists() && (!f.delete() || f.exists())) ok = false
        return try {
            val ks = store()
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
            ok && !ks.containsAlias(ALIAS)
        } catch (_: Exception) { ok && !saved(c).exists() }
    }

    fun cancel(owner: Activity? = null) {
        val request = active ?: return
        if (owner != null && request.owner !== owner) return
        active = null
        request.signal.cancel()
    }

    /** [onResult] gets null once fingerprint or face unlock is on, otherwise what went wrong. */
    @android.annotation.TargetApi(30)
    fun enroll(activity: Activity, onResult: (String?) -> Unit) {
        try {
            require(available(activity)) { "Set up a fingerprint or face unlock on this phone first." }
            require(LibraryKey.isOpen && LibraryKey.passwordOn(activity)) { "Turn on the lock first." }
            check(forget(activity)) { "The earlier setup could not be cleared. Try again." }
            val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG).setInvalidatedByBiometricEnrollment(true).build())
            }.generateKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            prompt(activity, "Turn on fingerprint or face unlock", cipher, "Cancel") { c, error ->
                if (c == null) { forget(activity); onResult(error ?: "Setup cancelled."); return@prompt }
                val failure = try {
                    val clear = LibraryKey.copy()
                    try {
                        val f = saved(activity); val staging = File(f.parentFile, "library-biometric.new")
                        val encoded = c.iv + c.doFinal(clear)
                        check(encoded.size == 60)
                        try {
                            FileOutputStream(staging).use { it.write(encoded); it.fd.sync() }
                            Files.move(staging.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                            check(f.readBytes().contentEquals(encoded) && store().containsAlias(ALIAS))
                        } finally { staging.delete() }
                    } finally { clear.fill(0) }
                    null
                } catch (_: Exception) { forget(activity); "Fingerprint or face unlock couldn't be saved. Your ${AppLock.word} still works." }
                onResult(failure)
            }
        } catch (e: Exception) { onResult(e.plain("Fingerprint or face setup failed.")) }
    }

    /** [onResult] gets (true, null) once the library key is open, or (false, reason). */
    @android.annotation.TargetApi(30)
    fun unlock(activity: Activity, onResult: (Boolean, String?) -> Unit) {
        try {
            require(enrolled(activity) && available(activity))
            val bytes = saved(activity).readBytes()
            require(bytes.size == 60)
            val key = store().getKey(ALIAS, null) as SecretKey
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12))) }
            prompt(activity, "Unlock Seeder Pro", cipher, "Use ${AppLock.word}") { c, error ->
                if (c == null) { onResult(false, error ?: USE_PASSWORD); return@prompt }
                val ok = try { AppLock.withFingerprint { LibraryKey.unlockWith(activity, c.doFinal(bytes.copyOfRange(12, bytes.size))) }; true } catch (_: Exception) { false }
                onResult(ok, if (ok) null else "Couldn't unlock. Use your ${AppLock.word}.")
            }
        } catch (e: Exception) {
            if (e is KeyPermanentlyInvalidatedException) forget(activity)
            onResult(false, "Fingerprint or face unlock isn't available. Use your ${AppLock.word}, then turn it on again in Settings if you need to.")
        }
    }

    @android.annotation.TargetApi(30)
    private fun prompt(activity: Activity, title: String, cipher: Cipher, negative: String, result: (Cipher?, String?) -> Unit) {
        cancel()
        val pending = Prompt(activity, CancellationSignal())
        active = pending
        fun resolve(c: Cipher?, error: String?) {
            if (active !== pending) return
            active = null
            if (activity.isFinishing || activity.isDestroyed) return
            if (c !== cipher) result(null, error ?: "The check wasn't completed.") else result(c, null)
        }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = resolve(r.cryptoObject?.cipher, null)
            override fun onAuthenticationError(code: Int, message: CharSequence) = resolve(null, message.toString())
        }
        try {
            BiometricPrompt.Builder(activity).setTitle(title).setSubtitle("Your fingerprint and face never leave the phone").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton(negative, activity.mainExecutor) { _, _ ->
                    resolve(null, if (negative == "Cancel") "Setup cancelled." else USE_PASSWORD)
                    pending.signal.cancel()
                }.build().authenticate(BiometricPrompt.CryptoObject(cipher), pending.signal, activity.mainExecutor, callback)
        } catch (e: Exception) { cancel(activity); throw e }
    }
}

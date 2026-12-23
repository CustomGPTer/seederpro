// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import uk.jj.seederpro.engine.plain
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.seederpro.check.StrengthMeter
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.security.AppLock
import uk.jj.seederpro.security.Biometrics
import uk.jj.seederpro.security.LibraryKey
import uk.jj.seederpro.security.PasswordGuard
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.HexMark
import uk.jj.seederpro.ui.components.PrimaryButton
import uk.jj.seederpro.ui.components.SettingRow
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.theme.extra

tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/** A PIN or password box with an eye to show what's typed. */
@Composable
fun SecretField(value: String, onChange: (String) -> Unit, label: String, pin: Boolean, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, { v -> if (if (pin) v.length <= LibraryKey.PIN_LENGTH.last && v.all { it in '0'..'9' } else v.length <= LibraryKey.MAX_PASSWORD && '\n' !in v) onChange(v) },
        label = { Text(label) }, singleLine = true, modifier = modifier.fillMaxWidth(),
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = { IconButton(onClick = { shown = !shown }) { Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (shown) "Hide" else "Show") } },
    )
}

/** Shown before anything else while the lock is on. */
@Composable
fun LockScreen(pin: Boolean = AppLock.pin) {
    val ctx = LocalContext.current
    val act = ctx.activity()
    val scope = rememberCoroutineScope()
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableStateOf(0L) }
    var finger by remember { mutableStateOf(Biometrics.enrolled(ctx) && Biometrics.available(ctx)) }

    fun fingerprint() { act?.let { a -> AppLock.unlockWithBiometrics(a) { note = it; finger = Biometrics.enrolled(ctx) && Biometrics.available(ctx) } } }
    fun tryIt() {
        if (busy || wait > 0 || secret.isEmpty()) return
        val c = secret.toCharArray(); secret = ""; busy = true; note = null
        scope.launch {
            note = withContext(Dispatchers.Default) { AppLock.unlock(ctx.applicationContext, c) }
            wait = withContext(Dispatchers.IO) { LibraryKey.guard(ctx).remaining() }
            busy = false
        }
    }
    LaunchedEffect(Unit) { wait = withContext(Dispatchers.IO) { LibraryKey.guard(ctx).remaining() }; if (finger) fingerprint() }
    LaunchedEffect(wait > 0) { while (wait > 0) { delay(1000); wait = withContext(Dispatchers.IO) { LibraryKey.guard(ctx).remaining() }; if (wait == 0L) note = null } }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        HexMark(Modifier.size(72.dp), spin = busy)
        Gap(18)
        Text("Seeder Pro is locked", style = MaterialTheme.typography.headlineSmall)
        Gap(4)
        Text(
            when { wait > 0 -> "Too many wrong tries. Try again in ${PasswordGuard.describe(wait)}."; busy -> "Checking…"; note != null -> note!!; else -> if (pin) "Enter your PIN" else "Enter your password" },
            color = if (wait > 0 || note != null) extra.bad else extra.muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        )
        Gap(20)
        if (pin) {
            Row(Modifier.height(18.dp).semantics { contentDescription = "${secret.length} numbers entered" }, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (secret.isEmpty()) repeat(4) { Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) }
                else repeat(secret.length) { Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) }
            }
            Gap(24)
            listOf("123", "456", "789").forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(vertical = 7.dp)) { r.forEach { k -> Key(enabled = !busy && wait == 0L, label = "$k", onClick = { if (secret.length < LibraryKey.PIN_LENGTH.last) { note = null; secret += k } }) { Text("$k", style = MaterialTheme.typography.headlineSmall) } } } }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(vertical = 7.dp)) {
                Key(enabled = secret.isNotEmpty() && !busy, label = "Delete", onClick = { secret = secret.dropLast(1) }) { Icon(Icons.AutoMirrored.Rounded.Backspace, null) }
                Key(enabled = !busy && wait == 0L, label = "0", onClick = { if (secret.length < LibraryKey.PIN_LENGTH.last) { note = null; secret += "0" } }) { Text("0", style = MaterialTheme.typography.headlineSmall) }
                Key(enabled = secret.length >= LibraryKey.PIN_LENGTH.first && !busy && wait == 0L, label = "Unlock", fill = true, onClick = { tryIt() }) { if (busy) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.onPrimary) else Icon(Icons.Rounded.Check, null) }
            }
        } else {
            SecretField(secret, { secret = it; if (it.isNotEmpty()) note = null }, "Password", false, Modifier.widthIn(max = 420.dp), onDone = { tryIt() })
            Gap(14)
            PrimaryButton(if (busy) "Checking…" else "Unlock", Modifier.widthIn(max = 420.dp).fillMaxWidth(), enabled = secret.isNotEmpty() && !busy && wait == 0L) { tryIt() }
        }
        if (finger) { Gap(14); TextButton(onClick = { fingerprint() }) { Icon(Icons.Rounded.Fingerprint, null); Spacer(Modifier.size(8.dp)); Text("Use fingerprint or face") } }
    }
}

@Composable
private fun Key(enabled: Boolean, label: String, fill: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val bg = if (fill && enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    Box(Modifier.size(72.dp).clip(CircleShape).background(bg).clickable(enabled = enabled, onClickLabel = label, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides (if (fill && enabled) MaterialTheme.colorScheme.onPrimary else if (enabled) MaterialTheme.colorScheme.onSurface else extra.muted.copy(alpha = 0.5f))) { content() }
    }
}

/** The library couldn't be opened. Nothing is deleted unless the user decides to start again. */
@Composable
fun FailedScreen(why: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = extra.warn, modifier = Modifier.size(56.dp))
        Gap(14)
        Text("Your library couldn't be opened", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Gap(8)
        Text(error ?: why ?: "Close Seeder Pro and try again.", style = MaterialTheme.typography.bodyMedium, color = extra.muted, textAlign = TextAlign.Center)
        Gap(22)
        PrimaryButton(if (busy) "Working…" else "Try again", Modifier.fillMaxWidth(), enabled = !busy) { busy = true; scope.launch { withContext(Dispatchers.IO) { AppLock.refresh(ctx); Store.open(ctx.applicationContext) }; busy = false } }
        Gap(8)
        TextButton(onClick = { ask = true }, enabled = !busy) { Text("Start again with an empty library", color = extra.bad) }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false }, title = { Text("Start again?") },
        text = { Text("This deletes your torrents list, listings, saved logins, private copies and settings from Seeder Pro. Your original files aren't touched. It can't be undone, but you can restore a backup afterwards.") },
        confirmButton = { TextButton(onClick = { ask = false; busy = true; scope.launch { error = withContext(Dispatchers.IO) { runCatching { AppLock.erase(ctx.applicationContext) }.exceptionOrNull()?.message }; busy = false } }) { Text("Delete and start again", color = extra.bad) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
    )
}

/** How long a PIN or password would hold. It informs and never blocks a choice. */
@Composable
fun StrengthLine(secret: String, backup: Boolean = false) {
    val ctx = LocalContext.current
    var reading by remember { mutableStateOf<StrengthMeter.Reading?>(null) }
    LaunchedEffect(secret) { if (secret.isEmpty()) { reading = null; return@LaunchedEffect }; delay(150); reading = withContext(Dispatchers.Default) { StrengthMeter.read(ctx.applicationContext, secret) } }
    val r = reading
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).semantics { contentDescription = if (r == null) "Strength: not rated yet" else "Strength: ${r.label}" }) {
        LinearProgressIndicator(progress = { r?.fraction ?: 0f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), color = if (r == null) MaterialTheme.colorScheme.outlineVariant else Color(StrengthMeter.colour(r.score)), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
        Gap(4)
        if (r == null) Text("Type it to see how long it would hold.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        else {
            Text(r.label, style = MaterialTheme.typography.titleSmall)
            Text((if (backup) "Guessing on a computer: ${r.copiedFile}" else "Someone with your phone: ${r.onPhone}") + if (r.advice.isNotBlank()) "\n${r.advice}" else "", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
    }
}

private enum class Ask { ON, CHANGE, OFF }

/** Settings > Security. The same protection as DHT Crawler Pro, with a PIN or a password as in Swarm Pro. */
@Composable
fun SecurityScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val on by AppLock.password.collectAsState()
    val st by Store.state.collectAsState()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var times by remember { mutableStateOf(false) }
    var eraseAsk by remember { mutableStateOf(false) }
    var offerFinger by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val finger = remember(tick, on) { Biometrics.enrolled(ctx) }
    val erase = remember(tick, on) { LibraryKey.guard(ctx).eraseEnabled }
    val timeout = remember(tick) { AppLock.timeoutLabel(ctx) }
    fun say(s: String) { scope.launch { snack.showSnackbar(s) } }
    fun enroll() { ctx.activity()?.let { a -> Biometrics.enroll(a) { e -> say(e ?: "Fingerprint or face unlock is on"); tick++ } } }

    Page("Security", nav) {
        item {
            Card(accent = if (on) extra.good else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (on) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, tint = if (on) extra.good else extra.muted, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (on) "Locked with a ${AppLock.word}" else "The lock is off", style = MaterialTheme.typography.titleMedium)
                        Text("Your library is always encrypted (AES-256), with its key sealed by this phone. " + if (on) "Your ${AppLock.word} is needed to open that key." else "Turn on the lock so the library also can't be opened by someone using your unlocked phone.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
                Gap(12)
                PrimaryButton(if (on) "Change PIN or password" else "Turn on the lock", Modifier.fillMaxWidth(), icon = Icons.Rounded.Key) { ask = if (on) Ask.CHANGE else Ask.ON }
            }
        }
        if (on) {
            item {
                Card {
                    SettingRow("Lock after leaving the app", timeout, Icons.Rounded.Timer, onClick = { times = true })
                    if (Biometrics.available(ctx)) SwitchRow("Fingerprint or face", "Opens Seeder Pro without your ${AppLock.word}. Stops working if a new fingerprint or face is added to the phone.", finger, Icons.Rounded.Fingerprint) { v ->
                        if (v) enroll() else { say(if (Biometrics.forget(ctx)) "Fingerprint or face unlock is off" else "That couldn't be confirmed. Try again."); tick++ }
                    } else Text(if (android.os.Build.VERSION.SDK_INT < 30) "Fingerprint and face unlock need Android 11 or later. Your ${AppLock.word} works on every phone." else "Fingerprint or face unlock isn't set up on this phone. Your ${AppLock.word} still works.", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(6.dp))
                    SwitchRow("Erase after 10 wrong tries", "Deletes your library and private copies after 10 wrong tries in a row", erase, Icons.Rounded.DeleteForever) { v -> if (v) eraseAsk = true else { LibraryKey.guard(ctx).setErase(false); tick++ } }
                    SwitchRow("Keep seeding while it's locked", "Your library is closed and its key wiped from memory. Seeding keeps only what it needs.", st.settings.seedLocked, Icons.Rounded.CloudUpload) { v -> Store.settings { it.copy(seedLocked = v) } }
                    SwitchRow("Log out of sites when it locks", "Clears logins kept by the publishing browser each time Seeder Pro locks", st.settings.forgetSites, Icons.Rounded.Public) { v -> Store.settings { it.copy(forgetSites = v) } }
                }
            }
            item {
                Card {
                    Text("Good to know", style = MaterialTheme.typography.titleSmall); Gap(6)
                    listOf(
                        "After three wrong tries you have to wait before the next: 30 seconds, then 1 minute, rising to 3 hours. Restarting the phone or changing its clock doesn't shorten a wait.",
                        "While the app is locked, notifications never show names, and new files in watched folders wait until you unlock.",
                        "After the phone restarts, seeding waits until you've unlocked Seeder Pro once.",
                        "Screens are hidden from screenshots and recent apps while the lock is on.",
                        "If you forget your ${AppLock.word} it can't be recovered. A backup is the only way back.",
                    ).forEach { Row(Modifier.padding(vertical = 3.dp)) { Text("•  ", color = extra.info); Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) } }
                }
            }
            item {
                Card {
                    SettingRow("Lock now", null, Icons.Rounded.Lock, onClick = { AppLock.lock(ctx.applicationContext) })
                    SettingRow("Turn off the lock", "Your library stays encrypted and tied to this phone", Icons.Rounded.LockOpen, onClick = { ask = Ask.OFF })
                }
            }
        }
    }
    ask?.let { a -> SecretDialog(a, onClose = { ask = null }) { msg -> ask = null; tick++; say(msg); if (a == Ask.ON && Biometrics.available(ctx)) offerFinger = true } }
    if (times) AlertDialog(
        onDismissRequest = { times = false }, title = { Text("Lock after leaving the app") }, confirmButton = { TextButton(onClick = { times = false }) { Text("Close") } },
        text = { Column { AppLock.TIMES.forEach { (l, v) -> SettingRow(l, null, onClick = { AppLock.setTimeout(ctx, v); tick++; times = false }, trailing = { if (l == timeout) Icon(Icons.Rounded.Check, "Chosen", tint = extra.good) }) } } },
    )
    if (eraseAsk) AlertDialog(
        onDismissRequest = { eraseAsk = false }, title = { Text("Erase after 10 wrong tries?") },
        text = { Text("After 10 wrong tries in a row, Seeder Pro deletes your torrents list, listings, saved logins, private copies and settings, and the lock. Original files and backups you saved aren't touched. Keep a backup somewhere safe.") },
        confirmButton = { TextButton(onClick = { LibraryKey.guard(ctx).setErase(true); tick++; eraseAsk = false }) { Text("Turn on", color = extra.bad) } }, dismissButton = { TextButton(onClick = { eraseAsk = false }) { Text("Cancel") } },
    )
    if (offerFinger) AlertDialog(
        onDismissRequest = { offerFinger = false }, title = { Text("Use your fingerprint or face too?") }, text = { Text("It's quicker, and your ${AppLock.word} still works.") },
        confirmButton = { TextButton(onClick = { offerFinger = false; enroll() }) { Text("Turn on") } }, dismissButton = { TextButton(onClick = { offerFinger = false }) { Text("Not now") } },
    )
}

@Composable
private fun SecretDialog(what: Ask, onClose: () -> Unit, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf(if (what == Ask.ON) false else AppLock.pin) }
    var old by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val word = if (pin) "PIN" else "password"
    LaunchedEffect(Unit) { StrengthMeter.preload(ctx) }

    fun go() {
        if (busy) return
        if (what != Ask.OFF) { LibraryKey.problem(first.toCharArray(), pin)?.let { error = it; return }; if (first != second) { error = "The two ${word}s don't match."; return } }
        busy = true; error = null
        val app = ctx.applicationContext; val o = old.toCharArray(); val n = first.toCharArray()
        scope.launch {
            val e = withContext(Dispatchers.Default) { runCatching { when (what) { Ask.ON -> AppLock.turnOn(app, n, pin); Ask.CHANGE -> AppLock.change(app, o, n, pin); Ask.OFF -> AppLock.turnOff(app, o) } }.exceptionOrNull() }
            busy = false
            if (e == null) onDone(when (what) { Ask.ON -> "The lock is on"; Ask.CHANGE -> "Your $word has been changed"; Ask.OFF -> "The lock is off" }) else { error = e.plain("That didn't work."); old = "" }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(when (what) { Ask.ON -> "Turn on the lock"; Ask.CHANGE -> "Change PIN or password"; Ask.OFF -> "Turn off the lock" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (what == Ask.OFF) Text("Anyone using your unlocked phone will be able to open Seeder Pro.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                if (what != Ask.ON) { Gap(6); SecretField(old, { old = it; error = null }, "Current ${AppLock.word}", AppLock.pin, onDone = if (what == Ask.OFF) ({ go() }) else null) }
                if (what != Ask.OFF) {
                    Gap(6)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!pin, { pin = false; first = ""; second = ""; error = null }, { Text("Password") })
                        FilterChip(pin, { pin = true; first = ""; second = ""; error = null }, { Text("PIN") })
                    }
                    Text(if (pin) "4 to 12 numbers. Use 6 or more if you can." else "At least 8 characters. Longer is safer.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    Gap(6)
                    SecretField(first, { first = it; error = null }, if (what == Ask.CHANGE) "New $word" else "Choose a $word", pin)
                    StrengthLine(first)
                    Gap(6)
                    SecretField(second, { second = it; error = null }, "Type it again", pin, onDone = { go() })
                }
                if (busy) { Gap(10); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                error?.let { Gap(8); Banner(it, 2) }
            }
        },
        confirmButton = { TextButton(onClick = { go() }, enabled = !busy && (what == Ask.ON || old.isNotEmpty()) && (what == Ask.OFF || first.isNotEmpty())) { Text(if (what == Ask.OFF) "Turn off" else "Save") } },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
    )
}

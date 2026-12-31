// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import uk.jj.seederpro.engine.plain
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.seederpro.data.CleanMode
import uk.jj.seederpro.data.Excludes
import uk.jj.seederpro.data.Format
import uk.jj.seederpro.data.Licence
import uk.jj.seederpro.data.MakeOptions
import uk.jj.seederpro.data.Preset
import uk.jj.seederpro.data.Priority
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.engine.Creation
import uk.jj.seederpro.engine.Fmt
import uk.jj.seederpro.engine.Maker
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.engine.Scan
import uk.jj.seederpro.engine.Source
import uk.jj.seederpro.engine.TorrentCreator
import uk.jj.seederpro.engine.Trackers
import uk.jj.seederpro.ui.LocalFront
import uk.jj.seederpro.ui.LocalSnack
import uk.jj.seederpro.ui.Pending
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.BigOption
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.Expandable
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.PrimaryButton
import uk.jj.seederpro.ui.components.SettingRow
import uk.jj.seederpro.ui.components.SwitchRow
import uk.jj.seederpro.ui.components.TopBar
import uk.jj.seederpro.ui.theme.extra
import java.io.File
import java.util.UUID

@Composable
fun CreateScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    val st by Store.state.collectAsState()
    val s = st.settings

    var step by remember { mutableIntStateOf(0) }
    var source by remember { mutableStateOf<Source?>(null) }
    var many by remember { mutableStateOf<List<Source>?>(null) }       // one torrent for each of these
    var skip by remember { mutableStateOf(setOf<Int>()) }
    var size by remember { mutableStateOf(-1L) }
    var mode by remember { mutableStateOf(StorageMode.ORIGINAL) }
    var name by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(Creation.defaults()) }
    var listing by remember { mutableStateOf(false) }
    var allFiles by remember { mutableStateOf(PathResolver.hasAllFiles()) }
    var scan by remember { mutableStateOf<Scan.Result?>(null) }
    var scanned by remember { mutableIntStateOf(0) }
    var clean by remember { mutableStateOf<Boolean?>(null) }
    var askClean by remember { mutableStateOf(false) }
    var reseed by remember { mutableStateOf<ByteArray?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) { allFiles = PathResolver.hasAllFiles(); onPauseOrDispose {} }

    fun begin(src: Source, split: Boolean) {
        source = src; many = null; skip = emptySet(); size = -1; scan = null; scanned = 0; clean = null; error = null
        name = PathResolver.safeName(if (src.single) src.label else "Shared files")
        mode = if ((src.single || split) && allFiles) StorageMode.ORIGINAL else StorageMode.COPY
        scope.launch {
            if (split) {
                working = "Looking through the folder"
                many = withContext(Dispatchers.IO) { runCatching { src.split(s.neverInclude) }.getOrDefault(emptyList()) }
                working = null
                if (many!!.isEmpty()) { many = null; source = null; snack.showSnackbar("There's nothing in that folder to share."); return@launch }
            }
            step = 1
            val n = withContext(Dispatchers.IO) { src.docs.sumOf { PathResolver.docSize(ctx, it, s.neverInclude) } }
            if (source === src) size = n
        }
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u -> if (u.isNotEmpty()) begin(Source.files(ctx, u), false) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) Source.folder(ctx, u)?.let { begin(it, false) } }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) Source.folder(ctx, u)?.let { begin(it, true) } }
    val pickData = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        val bytes = reseed ?: return@rememberLauncherForActivityResult
        val path = u?.let { PathResolver.treeToPath(ctx, it) } ?: return@rememberLauncherForActivityResult
        working = "Adding the torrent"
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Creation.reseed(ctx, bytes, File(path)) } }
            working = null
            r.onSuccess { nav.navigate("torrent/${it.id}") { popUpTo("home") } }.onFailure { error = it.plain("That didn't work.") }
        }
    }
    fun gotTorrent(u: Uri) {
        runCatching { ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() } }.onSuccess { b ->
            runCatching { TorrentCreator.inspect(b) }.onSuccess { m -> reseed = b; scope.launch { snack.showSnackbar("Now pick the folder that contains \"${m.name}\"") }; pickData.launch(null) }
                .onFailure { scope.launch { snack.showSnackbar("That isn't a valid .torrent file.") } }
        }
    }
    val pickTorrent = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let(::gotTorrent) }

    val shareTick = Pending.tick.intValue
    val front = LocalFront.current
    LaunchedEffect(shareTick, front, working == null) {
        if (!front || working != null) return@LaunchedEffect // it waits behind the lock, or until this page has finished what it's doing
        if (Pending.shared.isNotEmpty()) {
            val src = Source.files(ctx, Pending.shared); Pending.shared = emptyList()
            // a new torrent, so nothing chosen for the one before carries over
            if (src.docs.isNotEmpty()) { options = Creation.defaults(); listing = false; askClean = false; begin(src, false) }
        }
        Pending.torrent?.let { u -> Pending.torrent = null; gotTorrent(u) }
    }

    // the files are looked through once the details step opens: personal details, junk and awkward names
    val chosen = many?.filterIndexed { i, _ -> i !in skip } ?: listOfNotNull(source)
    LaunchedEffect(step, source, skip.size) {
        if (step != 2 || scan != null) return@LaunchedEffect
        scan = withContext(Dispatchers.IO) { runCatching { Scan.run(chosen.flatMap { it.nodes(ctx) }, s.neverInclude) { scanned = it } }.getOrNull() } ?: Scan.Result(0, 0, emptyList(), emptyList(), emptyList(), 1)
    }

    fun start(cleanIt: Boolean) {
        val ids = chosen.map { src -> Maker.add(ctx, src, if (many == null) name.trim() else PathResolver.safeName(src.label), if (cleanIt) StorageMode.COPY else mode, cleanIt, options, listing) }
        if (ids.size == 1) nav.navigate("making/${ids[0]}") { popUpTo("home") } else nav.navigate("making") { popUpTo("home") }
    }
    fun go() {
        val r = scan
        when {
            r != null && r.personal && clean == null && s.clean == CleanMode.ASK -> askClean = true
            else -> start(clean == true || (s.clean == CleanMode.ALWAYS && r?.personal == true))
        }
    }

    BackHandler(step > 0) { step -= 1; if (step == 1) { scan = null; clean = null } }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(listOf("Create a torrent", "Where to keep the files", "Details")[step], onBack = { if (step > 0) { step -= 1; if (step == 1) { scan = null; clean = null } } else nav.popBackStack() })
        StepBar(step)
        AnimatedContent(step, transitionSpec = {
            if (targetState > initialState) (slideInHorizontally(tween(320)) { it / 4 } + fadeIn()).togetherWith(slideOutHorizontally(tween(260)) { -it / 4 } + fadeOut())
            else (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn()).togetherWith(slideOutHorizontally(tween(260)) { it / 4 } + fadeOut())
        }, label = "step", modifier = Modifier.weight(1f)) { at ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (at) {
                    0 -> {
                        Text("What would you like to share?", style = MaterialTheme.typography.headlineSmall)
                        Text("Seeder Pro never changes or moves your files.", style = MaterialTheme.typography.bodyMedium, color = extra.muted)
                        Gap(2)
                        BigOption("A folder", "Everything inside becomes one torrent. Best for albums, collections and projects.", Icons.Rounded.Folder, false) { pickFolder.launch(null) }
                        BigOption("One or more files", "Pick a single file, or several to bundle into one torrent.", Icons.AutoMirrored.Rounded.InsertDriveFile, false) { pickFiles.launch(arrayOf("*/*")) }
                        BigOption("Many torrents at once", "Pick a folder and every item in it becomes a torrent of its own. Carries on in the background.", Icons.Rounded.LibraryAdd, false) { pickMany.launch(null) }
                        BigOption("Re-seed a .torrent", "Already have a .torrent (for example downloaded back from a site)? Seed it from the files on this phone.", Icons.Rounded.Replay, false) { if (!allFiles) askAllFiles(ctx) else pickTorrent.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*")) }
                        working?.let { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("$it…", style = MaterialTheme.typography.bodyMedium) } }
                        error?.let { Banner(it, 2) }
                        if (!allFiles) Banner("To seed files where they are, without copying them, allow All files access. You can still use private copies without it.", 0, action = "Allow") { askAllFiles(ctx) }
                    }
                    1 -> Where(source, many, skip, { skip = it }, size, mode, { mode = it }, allFiles, s.copiesLimitMb) { step = 2 }
                    2 -> {
                        if (st.presets.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            st.presets.forEach { p -> FilterChip(options == p.options, { options = p.options }, { Text(p.name) }, leadingIcon = { Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp)) }) }
                        }
                        if (many == null) OutlinedTextField(name, { name = it }, label = { Text("Torrent name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = mode == StorageMode.COPY || clean == true,
                            supportingText = { if (mode == StorageMode.ORIGINAL && clean != true) Text("Uses the file or folder name, as the files are seeded where they are.") })
                        else Card { Text("${chosen.size} torrents, one for each item", style = MaterialTheme.typography.titleSmall); Text("They all use the choices below. Each one is named after its file or folder.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                        Checks(scan, scanned, clean, s.clean) { clean = it }
                        Card {
                            SwitchRow("Seed on this phone", if (options.seedHere) "Starts seeding as soon as it's made." else "Create only. Save or share the .torrent and seed it on another device.", options.seedHere) { v -> options = options.copy(seedHere = v) }
                            SwitchRow(if (many == null) "Write a listing next" else "Prepare listings", "Fills in your template, ready to check and publish.", listing) { listing = it }
                        }
                        OptionsEditor(options) { options = it }
                        SavePreset(options)
                        Gap(2)
                        val blocked = scan?.issues?.firstOrNull { it.level == Scan.Level.BLOCK }
                        PrimaryButton(if (chosen.size > 1) "Create ${chosen.size} torrents" else "Create torrent", Modifier.fillMaxWidth(), enabled = (many != null || name.isNotBlank()) && scan != null && blocked == null && chosen.isNotEmpty()) { go() }
                        if (scan == null) Text("Looking through the files first…", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        Gap(6)
                    }
                }
            }
        }
    }

    if (askClean) scan?.let { r ->
        AlertDialog(
            onDismissRequest = { askClean = false }, icon = { Icon(Icons.Rounded.PersonSearch, null, tint = extra.warn) },
            title = { Text("These files give something away") },
            text = {
                Column {
                    Text(summary(r) + " Everyone who downloads the torrent could read it.", style = MaterialTheme.typography.bodyMedium)
                    Gap(10)
                    r.findings.take(4).forEach { Text("• ${it.name.substringAfterLast('/')}: ${it.kinds.joinToString { k -> k.label }}", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    if (r.findings.size > 4) Text("…and ${r.findings.size - 4} more", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    Gap(10)
                    Text("Cleaning makes a private copy and removes the hidden details from that. Your originals stay as they are.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { askClean = false; clean = true; start(true) }) { Text("Clean a copy") } },
            dismissButton = { Row { TextButton(onClick = { askClean = false }) { Text("Cancel") }; TextButton(onClick = { askClean = false; clean = false; start(false) }) { Text("Leave them in", color = extra.warn) } } },
        )
    }
}

private fun summary(r: Scan.Result): String {
    val n = r.findings.size; val k = r.findings.flatMap { it.kinds }.distinct().sorted().map { if (n > 1) it.many else it.label }
    return "$n file${if (n == 1) " gives" else "s give"} away ${if (k.size < 2) k.joinToString() else k.dropLast(1).joinToString() + " and " + k.last()}."
}

@Composable
private fun StepBar(step: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { i ->
            val a by animateFloatAsState(if (i <= step) 1f else 0f, tween(400), label = "s")
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) { Box(Modifier.fillMaxWidth(a).height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) }
        }
    }
}

@Composable
private fun Where(src: Source?, many: List<Source>?, skip: Set<Int>, onSkip: (Set<Int>) -> Unit, size: Long, mode: StorageMode, onMode: (StorageMode) -> Unit, allFiles: Boolean, limitMb: Int, onNext: () -> Unit) {
    val ctx = LocalContext.current
    if (src != null) Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (src.folder) Icons.Rounded.FolderOpen else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(src.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (many != null) "${many.size - skip.size} of ${many.size} items · " else "") + if (size < 0) "Measuring…" else Fmt.bytes(size), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        if (many != null) Expandable("Choose which items", "Untick any you don't want to share") {
            many.take(300).forEachIndexed { i, m ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(i !in skip, { onSkip(if (i in skip) skip - i else skip + i) }); Text(m.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (many.size > 300) Text("…and ${many.size - 300} more, all included", style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
    }
    val free = remember { PathResolver.freeBytes(PathResolver.appStorageRoot(ctx)) }
    val fits = size < 0 || free > size * 1.03 + 8 * 1024 * 1024
    val direct = (src?.single == true || many != null) && allFiles
    BigOption("Use original files", if (src?.single == false) "Not available for several separate files. Pick their folder instead, or use a private copy." else "No extra space used. Moving, renaming, changing or deleting these files will interrupt seeding.",
        Icons.Rounded.FolderOpen, mode == StorageMode.ORIGINAL, enabled = direct, badge = if (direct) "Saves space" else null) { onMode(StorageMode.ORIGINAL) }
    if (!allFiles) Banner("Using originals needs All files access, so the torrent engine can read them where they are.", 0, action = "Allow") { askAllFiles(ctx) }
    BigOption("Private copy", "Kept in Seeder Pro's own storage, where USB, file managers and other apps can't see it. Uses ${if (size >= 0) Fmt.bytes(size) else "the same space"} and is removed if you uninstall Seeder Pro." +
        (if (!fits) "\nNot enough free space: ${Fmt.bytes(free)} available." else "\n${Fmt.bytes(free)} free on this phone.") + if (limitMb > 0) " Your limit for private copies is ${Fmt.bytes(limitMb * 1_048_576L)}." else "",
        Icons.Rounded.FileCopy, mode == StorageMode.COPY, enabled = fits) { onMode(StorageMode.COPY) }
    Gap(2)
    PrimaryButton("Continue", Modifier.fillMaxWidth(), enabled = (many == null || skip.size < many.size) && ((mode == StorageMode.COPY && fits) || (mode == StorageMode.ORIGINAL && direct))) { onNext() }
}

/** What the look through the files found. */
@Composable
internal fun Checks(r: Scan.Result?, count: Int, clean: Boolean?, mode: CleanMode, onClean: (Boolean) -> Unit) {
    val good = r != null && !r.personal && r.issues.isEmpty()
    Card(accent = if (r == null) null else if (good) extra.good else if (r.personal || r.issues.any { it.level != Scan.Level.INFO }) extra.warn else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (r == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Icon(if (good) Icons.Rounded.CheckCircle else Icons.Rounded.FactCheck, null, tint = if (good) extra.good else extra.warn)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (r == null) "Checking your files" else if (good) "Your files look good" else "A few things to know", style = MaterialTheme.typography.titleSmall)
                Text(if (r == null) (if (count > 0) "$count so far" else "Personal details, awkward names and leftovers") else "${r.files} file${if (r.files == 1) "" else "s"}, ${Fmt.bytes(r.size)}" + if (r.leftOut.isNotEmpty()) ". ${r.leftOut.size} left out" else "", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        if (r == null) return@Card
        if (r.personal) {
            Gap(10)
            Text(summary(r), style = MaterialTheme.typography.bodyMedium)
            Gap(6)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val on = clean ?: if (mode == CleanMode.ALWAYS) true else null
                FilterChip(on == true, { onClean(true) }, { Text("Clean a private copy") }); FilterChip(on == false, { onClean(false) }, { Text("Leave them in") })
            }
            Expandable("See which files") { r.findings.take(60).forEach { Text("${it.name}: ${it.kinds.joinToString { k -> k.label }}", style = MaterialTheme.typography.bodySmall, color = extra.muted) }; if (r.findings.size > 60) Text("…and ${r.findings.size - 60} more", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
        }
        r.issues.forEach { i ->
            Gap(8)
            Row {
                Icon(when (i.level) { Scan.Level.BLOCK -> Icons.Rounded.Block; Scan.Level.WARN -> Icons.Rounded.WarningAmber; else -> Icons.Rounded.Info }, null, tint = when (i.level) { Scan.Level.BLOCK -> extra.bad; Scan.Level.WARN -> extra.warn; else -> extra.info }, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column { Text(i.title, style = MaterialTheme.typography.bodyMedium); Text(i.detail + if (i.names.isNotEmpty()) " For example: ${i.names.take(3).joinToString { n -> n.substringAfterLast('/') }}" else "", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
            }
        }
        if (r.leftOut.isNotEmpty()) { Gap(8); Text("Left out: ${r.leftOut.take(4).joinToString { it.substringAfterLast('/') }}${if (r.leftOut.size > 4) " and ${r.leftOut.size - 4} more" else ""}. These are on your \"never include\" list.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
        if (r.unread > 0) { Gap(8); Text("${r.unread} file${if (r.unread == 1) "" else "s"} couldn't be looked inside.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
    }
}

@Composable
private fun SavePreset(o: MakeOptions) {
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    TextButton(onClick = { ask = true }) { Icon(Icons.Rounded.BookmarkAdd, null); Spacer(Modifier.width(6.dp)); Text("Save these choices as a preset") }
    if (ask) NameDialog("Name this preset", "", { ask = false }) { n -> Store.update { it.copy(presets = it.presets + Preset(UUID.randomUUID().toString(), n, o)) }; ask = false; scope.launch { snack.showSnackbar("Saved. Pick \"$n\" next time.") } }
}

@Composable
fun NameDialog(title: String, start: String, onClose: () -> Unit, label: String = "Name", onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(start) }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = { OutlinedTextField(v, { v = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onSave(v.trim()) }, enabled = v.isNotBlank()) { Text("Save") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

/** Every choice that can be made about a torrent. Everyday ones are in view, the rest are under Advanced with an explanation each. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OptionsEditor(o: MakeOptions, onChange: (MakeOptions) -> Unit) {
    val st by Store.state.collectAsState()
    var licence by remember { mutableStateOf(false) }
    Card {
        SettingRow("Licence", if (o.licence == Licence.NONE) "Say what people may do with it" else if (o.licence == Licence.OTHER) o.licenceText.ifBlank { "Something else" } else o.licence.label, Icons.Rounded.Copyright, onClick = { licence = true })
        TagField(o.tags) { onChange(o.copy(tags = it)) }
        Gap(4)
        SwitchRow("Release proof", "Makes a signed list of every file, so people can check it came from you unchanged. It links your releases to each other.", o.proof, Icons.Rounded.VerifiedUser) { onChange(o.copy(proof = it)) }
    }
    Card {
        Expandable("Advanced", "Format, trackers, private torrents, web links") {
            Text("Format", style = MaterialTheme.typography.titleSmall); Gap(4)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Format.entries.forEach { f -> FilterChip(o.format == f, { onChange(o.copy(format = f)) }, { Text(f.label) }) } }
            Text(when (o.format) { Format.V1 -> "Works in every torrent app and on every site."; Format.HYBRID -> "Works in old and new apps. The newer half lets apps spot damaged data faster."; Format.V2 -> "The newest format only. Many apps and sites can't open it yet." }, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Gap(10)
            SwitchRow("Private torrent", "Only reachable through the trackers you list. It isn't announced anywhere else. For private communities.", o.privateTorrent) { onChange(o.copy(privateTorrent = it, dhtOnly = if (it) false else o.dhtOnly)) }
            if (!o.privateTorrent) SwitchRow("DHT only (no trackers)", "Leaves out tracker servers. People find you through the DHT, which is slower.", o.dhtOnly) { onChange(o.copy(dhtOnly = it)) }
            if (!o.dhtOnly) {
                val usual = st.settings.customTrackers ?: Trackers.DEFAULT
                var text by remember(o.trackers == null) { mutableStateOf((o.trackers ?: usual).joinToString("\n")) }
                OutlinedTextField(text, { v -> text = v; onChange(o.copy(trackers = v.lines().map { it.trim() }.filter { "://" in it }.let { if (it == usual) null else it })) }, label = { Text("Trackers, one per line") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7, textStyle = MaterialTheme.typography.bodySmall)
                if (o.trackers != null) TextButton(onClick = { onChange(o.copy(trackers = null)); text = usual.joinToString("\n") }) { Text("Use my usual trackers") }
                Gap(4)
            }
            OutlinedTextField(o.source, { onChange(o.copy(source = it)) }, label = { Text("Source tag (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), supportingText = { Text("Some private sites ask for one. It gives the torrent its own hash.") })
            Gap(6)
            Text("Piece size", style = MaterialTheme.typography.titleSmall); Gap(4)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TorrentCreator.PIECES.forEach { p -> FilterChip(o.pieceSize == p, { onChange(o.copy(pieceSize = p)) }, { Text(if (p == 0) "Automatic" else Fmt.bytes(p.toLong()).replace(".0", "")) }) } }
            Text("Automatic suits almost everything.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Gap(10)
            var web by remember { mutableStateOf(o.webSeeds.joinToString("\n")) }
            OutlinedTextField(web, { v -> web = v; onChange(o.copy(webSeeds = v.lines().map { it.trim() }.filter { it.startsWith("https://") || it.startsWith("http://") })) }, label = { Text("Web links to the same files (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 4, textStyle = MaterialTheme.typography.bodySmall,
                supportingText = { Text("If the files are also on a web server, downloads keep working when your phone is off.") })
            Gap(6)
            OutlinedTextField(o.comment, { onChange(o.copy(comment = it)) }, label = { Text("Comment inside the torrent (optional)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
        }
    }
    Card {
        Expandable("Seeding rules", ruleSummary(o)) {
            SwitchRow("Super-seeding", "Best when you're the only seeder: each piece goes to a different person first.", o.superSeed) { onChange(o.copy(superSeed = it)) }
            SwitchRow("Stop when it's safe", "Stops by itself once ${st.settings.safeCopies} other people have a full copy.", o.stopWhenSafe) { onChange(o.copy(stopWhenSafe = it)) }
            Gap(6)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(o.stopRatio.let { if (it > 0) it.toString() else "" }, "Stop at ratio", "e.g. 2.0", Modifier.weight(1f), decimal = true) { onChange(o.copy(stopRatio = it.toFloatOrNull() ?: 0f)) }
                NumberField(o.stopAfterHours.let { if (it > 0) "$it" else "" }, "Stop after hours", "e.g. 72", Modifier.weight(1f)) { onChange(o.copy(stopAfterHours = it.toIntOrNull() ?: 0)) }
            }
            Gap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(o.uploadKb.let { if (it > 0) "$it" else "" }, "Speed limit KB/s", "None", Modifier.weight(1f)) { onChange(o.copy(uploadKb = it.toIntOrNull() ?: 0)) }
                NumberField(o.maxPeers.let { if (it > 0) "$it" else "" }, "Most people", "No limit", Modifier.weight(1f)) { onChange(o.copy(maxPeers = it.toIntOrNull() ?: 0)) }
            }
            Gap(8)
            PriorityChips(o.priority) { onChange(o.copy(priority = it)) }
        }
    }
    if (licence) LicenceDialog(o.licence, o.licenceText, { licence = false }) { l, t -> onChange(o.copy(licence = l, licenceText = t)); licence = false }
}

fun ruleSummary(o: MakeOptions) = listOfNotNull(if (o.superSeed) "super-seeding" else null, if (o.stopWhenSafe) "stops when safe" else null, if (o.stopRatio > 0) "ratio ${o.stopRatio}" else null, if (o.stopAfterHours > 0) "${o.stopAfterHours} hours" else null, if (o.uploadKb > 0) "${o.uploadKb} KB/s" else null, if (o.maxPeers > 0) "${o.maxPeers} people" else null, if (o.priority != Priority.NORMAL) "${o.priority.label.lowercase()} priority" else null)
    .joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Speed, stopping and priority. All optional" }

@Composable
fun NumberField(value: String, label: String, hint: String, modifier: Modifier = Modifier, decimal: Boolean = false, onChange: (String) -> Unit) {
    var v by remember { mutableStateOf(value) }
    LaunchedEffect(value) { if (value.isEmpty() && v.isNotEmpty() && (v.toFloatOrNull() ?: 0f) > 0f) v = "" }
    OutlinedTextField(v, { n -> v = n.filter { it.isDigit() || (decimal && it == '.') }.take(9); onChange(v) }, label = { Text(label) }, placeholder = { Text(hint) }, singleLine = true, modifier = modifier, keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

@Composable
fun PriorityChips(p: Priority, onChange: (Priority) -> Unit) {
    Text("Priority", style = MaterialTheme.typography.titleSmall); Gap(4)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Priority.entries.forEach { x -> FilterChip(p == x, { onChange(x) }, { Text(x.label) }) } }
    Text("When there are more torrents than your speed runs at once, High always gets a place and Low goes last.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
}

@Composable
fun TagField(tags: List<String>, onChange: (List<String>) -> Unit) {
    var v by remember { mutableStateOf(tags.joinToString(", ")) }
    LaunchedEffect(tags) { if (v.split(',').map { it.trim() }.filter { it.isNotEmpty() } != tags) v = tags.joinToString(", ") }
    OutlinedTextField(v, { n -> v = n; onChange(n.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }, label = { Text("Tags (optional, comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), leadingIcon = { Icon(Icons.Rounded.Sell, null, Modifier.size(18.dp)) })
}

@Composable
fun LicenceDialog(now: Licence, text: String, onClose: () -> Unit, onPick: (Licence, String) -> Unit) {
    var l by remember { mutableStateOf(now) }
    var t by remember { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text("What may people do with it?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("This goes in your listing. Only pick a licence that's really yours to give, or the one the work already has.", style = MaterialTheme.typography.bodySmall, color = extra.muted); Gap(6)
                Licence.entries.forEach { x ->
                    SettingRow(x.label, x.line.ifEmpty { if (x == Licence.NONE) "Nothing is added" else "Write your own" }, onClick = { l = x }, trailing = { Icon(if (l == x) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, if (l == x) "Chosen" else null, tint = if (l == x) MaterialTheme.colorScheme.primary else extra.muted) })
                    if (x == Licence.OTHER && l == x) OutlinedTextField(t, { t = it }, label = { Text("In your own words") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(l, t.trim()) }) { Text("Done") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun PresetsScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    var edit by remember { mutableStateOf<Preset?>(null) }
    var rename by remember { mutableStateOf(false) }
    val e = edit
    if (e != null) {
        BackHandler { edit = null }
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            TopBar(e.name, onBack = { edit = null }) { TextButton(onClick = { rename = true }) { Text("Rename") } }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card { SwitchRow("Seed on this phone", "Off makes the torrent for another device to seed", e.options.seedHere) { v -> edit = e.copy(options = e.options.copy(seedHere = v)) } }
                OptionsEditor(e.options) { edit = e.copy(options = it) }
                Card {
                    Text("Listing template", style = MaterialTheme.typography.titleSmall); Gap(4)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(e.options.templateId == null, { edit = e.copy(options = e.options.copy(templateId = null)) }, { Text("None") })
                        st.templates.forEach { t -> FilterChip(e.options.templateId == t.id, { edit = e.copy(options = e.options.copy(templateId = t.id)) }, { Text(t.name) }) }
                    }
                }
                PrimaryButton("Save preset", Modifier.fillMaxWidth()) { Store.update { s -> s.copy(presets = if (s.presets.any { it.id == e.id }) s.presets.map { if (it.id == e.id) e else it } else s.presets + e) }; edit = null }
                if (st.presets.any { it.id == e.id }) TextButton(onClick = { Store.update { s -> s.copy(presets = s.presets.filterNot { it.id == e.id }) }; edit = null }, Modifier.fillMaxWidth()) { Text("Delete preset", color = extra.bad) }
            }
        }
        if (rename) NameDialog("Rename preset", e.name, { rename = false }) { edit = e.copy(name = it); rename = false }
        return
    }
    Page("Presets", nav, actions = { TextButton(onClick = { edit = Preset(UUID.randomUUID().toString(), "New preset", Creation.defaults()) }) { Text("New") } }) {
        item { Card { Text("A preset remembers every choice on the Create screen: format, trackers, licence, seeding rules and listing template. Pick it once instead of setting them each time.", style = MaterialTheme.typography.bodySmall, color = extra.muted) } }
        if (st.presets.isEmpty()) item { uk.jj.seederpro.ui.components.EmptyState("No presets yet", "Make one here, or save your choices while creating a torrent.") }
        st.presets.forEach { p -> item(key = p.id) { Card(onClick = { edit = p }) { Text(p.name, style = MaterialTheme.typography.titleSmall); Text(listOfNotNull(p.options.format.label, if (p.options.privateTorrent) "private" else null, if (p.options.licence != Licence.NONE) p.options.licence.label else null, ruleSummary(p.options).takeIf { it != ruleSummary(MakeOptions()) }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = extra.muted) } } }
    }
}

/** Settings > Files never to include. */
@Composable
fun ExcludeScreen(nav: NavHostController) {
    val st by Store.state.collectAsState()
    var text by remember { mutableStateOf(st.settings.neverInclude.joinToString("\n")) }
    Page("Never include", nav) {
        item { Card { Text("Files and folders with these names are left out of every torrent you make and every private copy. One per line. A star stands for anything, so *.tmp leaves out every file ending in .tmp.", style = MaterialTheme.typography.bodySmall, color = extra.muted) } }
        item { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 8, label = { Text("Names to leave out") }) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("Save", Modifier.weight(1f)) { Store.settings { it.copy(neverInclude = text.lines().map { l -> l.trim() }.filter { l -> l.isNotEmpty() }.distinct()) }; nav.popBackStack() }
                TextButton(onClick = { text = Excludes.DEFAULT.joinToString("\n") }) { Text("Reset") }
            }
        }
        item { Text("Changes apply to torrents you make from now on.", style = MaterialTheme.typography.bodySmall, color = extra.muted) }
    }
}

// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import uk.jj.seederpro.data.Category
import uk.jj.seederpro.data.Listing
import uk.jj.seederpro.data.SiteOverride
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.data.SubStatus
import uk.jj.seederpro.data.Submission
import uk.jj.seederpro.publish.Preflight
import uk.jj.seederpro.publish.Publisher
import uk.jj.seederpro.publish.Site
import uk.jj.seederpro.publish.Sites
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.fromHtml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.seederpro.data.StorageMode
import uk.jj.seederpro.engine.MediaDetails
import uk.jj.seederpro.engine.PathResolver
import uk.jj.seederpro.publish.Style
import uk.jj.seederpro.publish.Support
import uk.jj.seederpro.publish.Templates
import uk.jj.seederpro.ui.components.Banner
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.EmptyState
import uk.jj.seederpro.ui.components.Expandable
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.Pill
import uk.jj.seederpro.ui.components.PrimaryButton
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.components.StatusPill
import uk.jj.seederpro.ui.theme.extra
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListingScreen(nav: NavHostController, id: String) {
    val ctx = LocalContext.current
    val snack = uk.jj.seederpro.ui.LocalSnack.current
    val st by Store.state.collectAsState()
    val t = st.torrents.firstOrNull { it.id == id } ?: run { Page("Listing", nav) { item { EmptyState("Torrent not found", "It may have been removed.") } }; return }
    val saved = st.listings.firstOrNull { it.torrentId == id }
    var l by remember(id) { mutableStateOf(saved ?: Templates.listingFrom(st.templates.first(), t)) }
    var chosen by remember(id) { mutableStateOf(Sites.publishable.filter { s -> Publisher.existing(id, s.id) == null && Store.account(s.id).let { a -> a.uploaderApproved || !s.approvalRequired } && (s.allowed == null || l.category in s.allowed) }.map { it.id }.take(4).toSet()) }
    var elsewhere by rememberSaveable(id) { mutableStateOf(false) }
    var catMenu by remember { mutableStateOf(false) }
    fun save(n: Listing) { l = n; Store.upsertListing(n) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        scope.launch {
            val ids = withContext(Dispatchers.IO) { uris.take(6 - l.images.size).mapNotNull { u -> runCatching { Store.addImage(id, plainImage(ctx, u)) }.getOrNull() } }
            save(l.copy(images = (l.images + ids).take(6)))
        }
    }
    var preview by rememberSaveable(id) { mutableStateOf("") }
    var media by remember { mutableStateOf(false) }

    Page("Listing", nav) {
        item {
            Text("Template", style = MaterialTheme.typography.labelMedium, color = extra.muted)
            Gap(6)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(st.templates) { tpl -> FilterChip(false, { save(Templates.listingFrom(tpl, t).copy(images = l.images, overrides = l.overrides)) }, { Text(tpl.name) }, leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp)) }) }
            }
        }
        item {
            Card {
                OutlinedTextField(l.title, { save(l.copy(title = it)) }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth(), singleLine = true, supportingText = { Text("${l.title.length} characters") })
                Gap(6)
                OutlinedTextField(l.description, { save(l.copy(description = it)) }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), minLines = 6, maxLines = 14)
                Text("Start a line with # for a heading, put ** around words to make them bold, and start list lines with •. Each site gets it in its own format.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (t.storageMode == StorageMode.ORIGINAL || !t.sealed) TextButton(enabled = !media, onClick = {
                        media = true
                        scope.launch {
                            val d = withContext(Dispatchers.IO) { runCatching { MediaDetails.describe(PathResolver.files(File(t.contentPath), t.excluded)) }.getOrDefault("") }
                            media = false; if (d.isNotBlank() && d !in l.description) save(l.copy(description = l.description.trimEnd() + "\n\n" + d)) else snack.showSnackbar(if (d.isBlank()) "No video or audio files in this torrent." else "Those details are already in.")
                        }
                    }) { Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (media) "Reading…" else "Add video and audio details") }
                }
                Gap(8)
                Box {
                    OutlinedButton(onClick = { catMenu = true }) { Icon(Icons.Rounded.Category, null); Spacer(Modifier.width(8.dp)); Text(l.category.label) }
                    DropdownMenu(catMenu, { catMenu = false }) { Category.entries.forEach { c -> DropdownMenuItem({ Text(c.label) }, { save(l.copy(category = c)); catMenu = false }) } }
                }
                Gap(8)
                OutlinedTextField(l.tags.joinToString(", "), { v -> save(l.copy(tags = v.split(",").map { it.trim() }.filter { it.isNotEmpty() })) }, label = { Text("Tags (optional, comma separated)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Gap(8)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { pickImages.launch("image/*") }) { Icon(Icons.Rounded.AddPhotoAlternate, null); Spacer(Modifier.width(6.dp)); Text("Add images (${l.images.size}/6)") }
                    if (l.images.isNotEmpty()) TextButton(onClick = { l.images.forEach { Store.removeImage(it) }; save(l.copy(images = emptyList())) }) { Text("Clear") }
                }
                if (l.images.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(l.images) { i -> remember(i) { Store.image(i)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) } }?.let { bmp -> androidx.compose.foundation.Image(bmp.asImageBitmap(), "Listing image", Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } }
                }
                Text("Images are only attached on sites whose upload form accepts them. Location and camera details are taken out first, and Seeder Pro never sends them to an outside image host.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }

        item { SectionTitle("Preview") }
        item {
            val target = Sites.byId(preview) ?: chosen.firstNotNullOfOrNull { Sites.byId(it) } ?: Sites.publishable.first()
            Card {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(Sites.publishable) { x -> FilterChip(target.id == x.id, { preview = x.id }, { Text(x.name) }) } }
                Gap(8)
                val (title, desc, _) = Templates.effective(l, target.id)
                val sent = Style.to(target.markup, desc)
                var raw by remember { mutableStateOf(false) }
                Text(title.take(target.titleMax).ifBlank { "No title yet" }, style = MaterialTheme.typography.titleMedium)
                if (title.length > target.titleMax) Text("${target.name} allows ${target.titleMax} characters, so the end is cut off.", style = MaterialTheme.typography.bodySmall, color = extra.warn)
                Gap(6)
                if (raw) Text(sent, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), maxLines = 24, overflow = TextOverflow.Ellipsis)
                else Text(androidx.compose.ui.text.AnnotatedString.fromHtml(Style.preview(target.markup, sent).replace(Regex("</?ul>"), "").replace("<li>", "• ").replace("</li>", "<br>")), style = MaterialTheme.typography.bodyMedium, maxLines = 24, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Sent as ${target.markup.label}", style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.weight(1f)); TextButton(onClick = { raw = !raw }) { Text(if (raw) "Show how it looks" else "Show what's sent") } }
            }
        }

        item { SectionTitle("Publish to") }
        Sites.publishable.forEach { site ->
            item(key = site.id) {
                val prev = Publisher.existing(id, site.id)
                val acc = Store.account(site.id)
                val on = site.id in chosen
                Card(accent = if (on) MaterialTheme.colorScheme.primary else null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, { chosen = if (on) chosen - site.id else chosen + site.id }, enabled = prev?.status !in setOf(SubStatus.PUBLISHED, SubStatus.PENDING_MODERATION))
                        Column(Modifier.weight(1f)) {
                            Text(site.name, style = MaterialTheme.typography.titleSmall)
                            Text(site.domain, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        }
                        if (prev != null) StatusPill(prev.status) else Pill(site.support.label, if (site.support == Support.AUTOMATIC) extra.good else extra.info)
                    }
                    if (on) {
                        Preflight.check(site, l, t, acc, elsewhere).forEach { issue ->
                            val c = when (issue.level) { Preflight.Level.BLOCK -> extra.bad; Preflight.Level.WARN -> extra.warn; else -> extra.good }
                            Row(Modifier.padding(top = 6.dp)) {
                                Icon(when (issue.level) { Preflight.Level.BLOCK -> Icons.Rounded.Block; Preflight.Level.WARN -> Icons.Rounded.WarningAmber; else -> Icons.Rounded.CheckCircle }, null, tint = c, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp)); Text(issue.text, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Expandable("Adjust for ${site.name}", site.categoryNames[Templates.effective(l, site.id).third]?.let { "Category there: $it" }) {
                            val o = l.overrides[site.id] ?: SiteOverride()
                            OutlinedTextField(o.title ?: "", { v -> save(l.copy(overrides = l.overrides + (site.id to o.copy(title = v.ifEmpty { null })))) }, label = { Text("Title for this site (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Gap(6)
                            OutlinedTextField(o.description ?: "", { v -> save(l.copy(overrides = l.overrides + (site.id to o.copy(description = v.ifEmpty { null })))) }, label = { Text("Description for this site (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                            Gap(6)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                (site.allowed ?: Category.entries.toSet()).forEach { c -> FilterChip((o.category ?: l.category) == c, { save(l.copy(overrides = l.overrides + (site.id to o.copy(category = c)))) }, { Text(c.label) }) }
                            }
                        }
                    }
                }
            }
        }
        if (!t.seedHere) item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(elsewhere, { elsewhere = it })
                    Text("I'm seeding this elsewhere. A listing nobody seeds is a dead link.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            val blocked = chosen.mapNotNull { Sites.byId(it) }.filter { s -> Preflight.check(s, l, t, Store.account(s.id), elsewhere).any { it.level == Preflight.Level.BLOCK } }
            if (blocked.isNotEmpty()) Banner("Fix the red items for ${blocked.joinToString { it.name }} first, or untick them.", 1)
            Gap(4)
            PrimaryButton("Publish to ${chosen.size} site${if (chosen.size == 1) "" else "s"}", Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty() && blocked.isEmpty(), icon = Icons.Rounded.CloudUpload) {
                Store.upsertListing(l)
                Publisher.queue(id, chosen.toList(), elsewhere)
                nav.navigate("publish") { popUpTo("home") }
            }
        }
    }
}

@Composable
fun PublishScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val st by Store.state.collectAsState()
    var filter by rememberSaveable { mutableStateOf(0) }
    val groups = listOf("Active", "Needs attention", "Pending moderation", "Published", "Failed")
    val subs = st.submissions.sortedByDescending { it.updatedAt }
    val shown = subs.filter {
        when (filter) {
            0 -> it.status == SubStatus.QUEUED || it.status == SubStatus.PUBLISHING
            1 -> it.status == SubStatus.NEEDS_ATTENTION
            2 -> it.status == SubStatus.PENDING_MODERATION
            3 -> it.status == SubStatus.PUBLISHED
            else -> it.status == SubStatus.FAILED
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Publish", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { nav.navigate("sites") }) { Icon(Icons.Rounded.Public, null); Spacer(Modifier.width(6.dp)); Text("Sites") }
        }
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups.indices.toList()) { i ->
                val n = subs.count { s -> when (i) { 0 -> s.status == SubStatus.QUEUED || s.status == SubStatus.PUBLISHING; 1 -> s.status == SubStatus.NEEDS_ATTENTION; 2 -> s.status == SubStatus.PENDING_MODERATION; 3 -> s.status == SubStatus.PUBLISHED; else -> s.status == SubStatus.FAILED } }
                FilterChip(filter == i, { filter = i }, { Text(if (n > 0) "${groups[i]} · $n" else groups[i]) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), selectedLabelColor = MaterialTheme.colorScheme.primary))
            }
        }
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (subs.isEmpty()) item {
                EmptyState("Nothing published yet", "Open a torrent and tap Create a listing. Seeder Pro checks each site's rules first, then submits automatically where it can and guides you where it can't.", action = "See supported sites") { nav.navigate("sites") }
            } else if (shown.isEmpty()) item { EmptyState("Nothing in ${groups[filter].lowercase()}", "Other tabs may have items.") }
            items(shown, key = { it.id }) { s -> Box(Modifier.animateItem()) { SubmissionCard(s, nav) { openUrl(ctx, it) } } }
        }
    }
}

@Composable
private fun SubmissionCard(s: Submission, nav: NavHostController, open: (String) -> Unit) {
    val site = Sites.byId(s.siteId)
    val t = Store.torrent(s.torrentId)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Card(onClick = if (site?.support == Support.ASSISTED && s.status != SubStatus.PUBLISHED) ({ nav.navigate("browser/${s.id}") }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Text((site?.name ?: "?").take(1), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(site?.name ?: s.siteId, style = MaterialTheme.typography.titleSmall)
                Text(t?.name ?: "Removed torrent", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.gone) Pill("Gone", extra.bad) else StatusPill(s.status)
        }
        if (s.gone) { Gap(8); Text("The page isn't there any more. The site may have removed it, or it may have moved.", style = MaterialTheme.typography.bodySmall, color = extra.warn) }
        else if (s.status == SubStatus.PUBLISHED && s.watchedAt > 0) { Gap(4); Text("Still there ${ago(s.watchedAt)}", style = MaterialTheme.typography.labelSmall, color = extra.good) }
        if (s.message.isNotBlank()) { Gap(8); Text(s.message, style = MaterialTheme.typography.bodySmall) }
        Gap(8)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${s.attempts} attempt${if (s.attempts == 1) "" else "s"} · ${ago(s.updatedAt)}", style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.weight(1f))
            s.listingUrl?.let { u -> TextButton(onClick = { open(u) }) { Icon(Icons.Rounded.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Open listing") } }
            when {
                site?.support == Support.ASSISTED && s.status != SubStatus.PUBLISHED && s.status != SubStatus.PENDING_MODERATION ->
                    TextButton(onClick = { nav.navigate("browser/${s.id}") }) { Text(if (s.status == SubStatus.NEEDS_ATTENTION) "Continue" else "Open") }
                site?.support == Support.AUTOMATIC && (s.status == SubStatus.FAILED || s.status == SubStatus.NEEDS_ATTENTION) ->
                    TextButton(onClick = { Publisher.queue(s.torrentId, listOf(s.siteId), s.confirmedSeedingElsewhere) }) { Text("Retry") }
                site?.support == Support.AUTOMATIC && s.status == SubStatus.PENDING_MODERATION ->
                    TextButton(onClick = { Publisher.runAutomatic() }) { Text("Check now") }
                s.status == SubStatus.PUBLISHED && s.listingUrl != null -> TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { Publisher.watch(false, s.id) } } }) { Text("Check") }
            }
        }
        if (s.gone) TextButton(onClick = { Store.update { x -> x.copy(submissions = x.submissions.filterNot { it.id == s.id }) }; nav.navigate("listing/${s.torrentId}") }) { Text("List it again") }
        if (s.status == SubStatus.FAILED || s.status == SubStatus.NEEDS_ATTENTION) {
            TextButton(onClick = { Store.update { st -> st.copy(submissions = st.submissions.filterNot { it.id == s.id }) } }) { Text("Remove from list", color = extra.muted) }
        }
    }
}

/** A listing image without its hidden details: redrawn, so location, camera and edit history can't come along. */
private fun plainImage(ctx: android.content.Context, u: android.net.Uri): ByteArray {
    val src = android.graphics.ImageDecoder.createSource(ctx.contentResolver, u)
    val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { d, info, _ -> d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; val m = maxOf(info.size.width, info.size.height); if (m > 2400) d.setTargetSize((info.size.width * 2400L / m).toInt().coerceAtLeast(1), (info.size.height * 2400L / m).toInt().coerceAtLeast(1)) }
    return java.io.ByteArrayOutputStream().also { o -> if (bmp.hasAlpha()) bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o) else bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, o); bmp.recycle() }.toByteArray()
}

fun siteReady(site: Site): Pair<String, Int> {
    val a = Store.account(site.id)
    return when (site.support) {
        Support.AUTOMATIC -> if (a.apiAccess.isNotBlank() && a.apiSecret.isNotBlank()) "Ready to publish" to 0 else "Add API keys" to 1
        Support.ASSISTED -> when {
            site.approvalRequired && !a.uploaderApproved -> "Needs uploader approval" to 1
            else -> "Ready (log in on the site)" to 0
        }
        Support.DISCOVERY -> "Discovery only" to 2
        Support.UNSUPPORTED -> "Not supported" to 3
    }
}

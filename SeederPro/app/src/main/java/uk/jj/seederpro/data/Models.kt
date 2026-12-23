// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.data

import kotlinx.serialization.Serializable

@Serializable
enum class StorageMode { COPY, ORIGINAL }

@Serializable
enum class SeedState { SEEDING, PAUSED, STOPPED, ELSEWHERE }

@Serializable
data class TorrentRecord(
    val id: String,                 // v1 info hash (hex)
    val name: String,
    val createdAt: Long,
    val contentPath: String,        // absolute path to the file or folder that was hashed
    val savePath: String,           // parent folder libtorrent seeds from
    val storageMode: StorageMode,
    val totalSize: Long,
    val fileCount: Int,
    val pieceLength: Int,
    val numPieces: Int,
    val magnet: String,
    val trackers: List<String> = emptyList(),
    val dhtOnly: Boolean = false,
    val seedHere: Boolean = true,
    val state: SeedState = SeedState.SEEDING,
    val uploadedBase: Long = 0,     // bytes uploaded in earlier sessions
    val superSeed: Boolean = false,
    val comment: String = "",
    val fingerprint: String = "",   // size+mtime signature of the source files at creation
    val watchFolderId: String? = null,
    val stopRatio: Float = 0f,      // 0 = never
    val stopAfterHours: Int = 0,    // 0 = never
    val seedingSince: Long = 0,
    val needsCheck: Boolean = false,  // made elsewhere: check every piece before first seeding
    val stopNote: String = "",        // why Seeder Pro stopped it on its own (ratio or time reached)
    val format: Format = Format.V1,
    val privateTorrent: Boolean = false,
    val source: String = "",
    val webSeeds: List<String> = emptyList(),
    val excluded: List<String> = emptyList(), // name patterns left out when it was made
    val sealed: Boolean = false,      // the private copy is encrypted because it isn't being seeded
    val tags: List<String> = emptyList(),
    val priority: Priority = Priority.NORMAL,
    val uploadKb: Int = 0,            // this torrent's own speed limit; 0 = none
    val maxPeers: Int = 0,            // most people connected to this torrent; 0 = no limit of its own
    val ownTimes: Boolean = false,    // seeds only at its own times
    val timesStart: Int = 22 * 60,
    val timesEnd: Int = 7 * 60,
    val timesDays: Int = 0b1111111,
    val otherCopies: Int = -1,        // other full copies last seen; -1 = not known
    val otherCopiesAt: Long = 0,
    val safeSince: Long = 0,          // when there were first enough other full copies; 0 = not now
    val hadOthers: Boolean = false,   // there has been at least one other full copy
    val stopWhenSafe: Boolean = false,
    val licence: Licence = Licence.NONE,
    val licenceText: String = "",
    val proof: Boolean = false,       // a signed checksum list was made for it
    val handover: Handover? = null,
)

/** Which torrents go first when there are more than the speed allows. */
@Serializable
enum class Priority(val label: String) { LOW("Low"), NORMAL("Normal"), HIGH("High") }

/** What people may do with the files, in words and as a link for sites that ask for one. */
@Serializable
enum class Licence(val label: String, val line: String, val url: String = "") {
    NONE("Not stated", ""),
    OWN("My own work", "Made by me and shared with my permission. All other rights reserved."),
    PD("Public domain", "Public domain. Free to use for anything.", "https://creativecommons.org/publicdomain/mark/1.0/"),
    CC0("CC0", "CC0 1.0: no rights reserved.", "https://creativecommons.org/publicdomain/zero/1.0/"),
    BY("CC BY", "Creative Commons Attribution 4.0: share and change it, with credit.", "https://creativecommons.org/licenses/by/4.0/"),
    BY_SA("CC BY-SA", "Creative Commons Attribution-ShareAlike 4.0: share and change it, with credit and under the same licence.", "https://creativecommons.org/licenses/by-sa/4.0/"),
    BY_ND("CC BY-ND", "Creative Commons Attribution-NoDerivatives 4.0: share it unchanged, with credit.", "https://creativecommons.org/licenses/by-nd/4.0/"),
    BY_NC("CC BY-NC", "Creative Commons Attribution-NonCommercial 4.0: share and change it, with credit, not for profit.", "https://creativecommons.org/licenses/by-nc/4.0/"),
    BY_NC_SA("CC BY-NC-SA", "Creative Commons Attribution-NonCommercial-ShareAlike 4.0: share and change it, with credit, not for profit and under the same licence.", "https://creativecommons.org/licenses/by-nc-sa/4.0/"),
    GPL("GPL-3.0", "GNU General Public License, version 3.", "https://www.gnu.org/licenses/gpl-3.0.html"),
    MIT("MIT", "MIT License.", "https://opensource.org/license/mit"),
    APACHE("Apache 2.0", "Apache License 2.0.", "https://www.apache.org/licenses/LICENSE-2.0"),
    OTHER("Something else", ""),
}

/** Everything that can be chosen when making a torrent. Presets are a saved set of these. */
@Serializable
data class MakeOptions(
    val seedHere: Boolean = true,
    val format: Format = Format.V1,
    val dhtOnly: Boolean = false,
    val trackers: List<String>? = null,   // null = the list in Settings
    val privateTorrent: Boolean = false,
    val source: String = "",
    val pieceSize: Int = 0,
    val webSeeds: List<String> = emptyList(),
    val comment: String = "",
    val superSeed: Boolean = false,
    val stopRatio: Float = 0f,
    val stopAfterHours: Int = 0,
    val stopWhenSafe: Boolean = false,
    val uploadKb: Int = 0,
    val maxPeers: Int = 0,
    val priority: Priority = Priority.NORMAL,
    val licence: Licence = Licence.NONE,
    val licenceText: String = "",
    val templateId: String? = null,
    val tags: List<String> = emptyList(),
    val proof: Boolean = false,
)

@Serializable
data class Preset(val id: String, val name: String, val options: MakeOptions)

/** What was shared on one day. [torrents] is kept for the last 90 days only. Never holds anyone's address. */
@Serializable
data class StatDay(val day: Int, val up: Long = 0, val mobile: Long = 0, val seconds: Long = 0, val torrents: Map<String, Long> = emptyMap())

@Serializable
enum class RemoteKind(val label: String) { QBITTORRENT("qBittorrent"), TRANSMISSION("Transmission") }

/** A torrent app on the user's own computer that can take over seeding. Always reached over HTTPS. */
@Serializable
data class Remote(val id: String, val name: String, val kind: RemoteKind, val url: String, val user: String = "", val password: String = "", val certificate: String = "")

@Serializable
data class Handover(val remoteId: String, val sentAt: Long, val progress: Float = 0f, val done: Boolean = false, val stopHere: Boolean = true, val checkedAt: Long = 0, val note: String = "")

/** A site or community the user added, with its own upload page. */
@Serializable
data class OwnSite(val id: String, val name: String, val uploadUrl: String, val markup: Markup = Markup.PLAIN, val titleMax: Int = 200, val note: String = "")

/** How a site writes headings, bold text and links. */
@Serializable
enum class Markup(val label: String) { PLAIN("Plain text"), BBCODE("BBCode"), MARKDOWN("Markdown"), HTML("HTML") }

@Serializable
data class SavedFilter(val id: String, val name: String, val query: String = "", val show: Int = 0, val tag: String = "", val sort: Int = 0)

/** Which generation of the torrent format to make. */
@Serializable
enum class Format(val label: String) { V1("v1"), HYBRID("Hybrid v1+v2"), V2("v2 only") }

/** How hard Seeder Pro works. Sets how many people can connect, how many are sent data at once and how many torrents run. */
@Serializable
enum class Power(val label: String, val about: String, val connections: Int, val slots: Int, val torrents: Int) {
    GENTLE("Gentle", "Easy on the battery and on slow Wi-Fi", 50, 4, 5),
    NORMAL("Normal", "Right for most phones", 150, 8, 20),
    FAST("Fast", "Good on a strong home connection", 300, 16, 50),
    EXTRA("Extra fast", "For fast upload speeds", 500, 32, 100),
    ULTRA("Ultra", "Everything the phone can give. Uses a lot of battery and data", 1000, 96, 300);
}

/** What to do when a file about to be shared holds personal details, such as where a photo was taken. */
@Serializable
enum class CleanMode(val label: String) { ASK("Ask when something is found"), ALWAYS("Always clean a copy"), MANUAL("Only when I choose") }

@Serializable
enum class Category(val label: String) {
    VIDEO("Video"), AUDIO("Audio"), APPLICATIONS("Applications"), GAMES("Games"),
    BOOKS("Books and text"), IMAGES("Images"), LINUX("Linux and open-source software"),
    DATA("Data and research"), ANIME("Anime and East Asian media"), OTHER("Other")
}

@Serializable
data class SiteOverride(val title: String? = null, val description: String? = null, val category: Category? = null)

@Serializable
data class Listing(
    val torrentId: String,
    val title: String,
    val description: String,
    val category: Category = Category.OTHER,
    val images: List<String> = emptyList(),
    val overrides: Map<String, SiteOverride> = emptyMap(),
    val tags: List<String> = emptyList(),
)

@Serializable
data class Template(
    val id: String,
    val name: String,
    val title: String,
    val description: String,
    val category: Category = Category.OTHER,
    val tags: List<String> = emptyList(),
)

@Serializable
enum class SubStatus(val label: String) {
    QUEUED("Queued"), PUBLISHING("Publishing"), NEEDS_ATTENTION("Needs attention"),
    PENDING_MODERATION("Pending moderation"), PUBLISHED("Published"), FAILED("Failed")
}

@Serializable
data class Submission(
    val id: String,
    val torrentId: String,
    val siteId: String,
    val status: SubStatus = SubStatus.QUEUED,
    val listingUrl: String? = null,
    val message: String = "",
    val attempts: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val retryAt: Long = 0,
    val confirmedSeedingElsewhere: Boolean = false,
    val watchedAt: Long = 0,          // when the published page was last looked at
    val gone: Boolean = false,        // the published page has disappeared
)

@Serializable
data class SiteAccount(
    val siteId: String,
    val username: String = "",
    val savePassword: Boolean = false,
    val password: String = "",        // only kept when savePassword is on; whole store is encrypted
    val apiAccess: String = "",
    val apiSecret: String = "",
    val uploaderApproved: Boolean = false,
    val customUrl: String = "",
    val uploadsToday: Int = 0,
    val uploadsDay: Long = 0,
)

@Serializable
data class WatchFolder(
    val id: String,
    val path: String,
    val autoPublish: Boolean = false,
    val templateId: String? = null,
    val siteIds: List<String> = emptyList(),
    val seedHere: Boolean = true,
    val presetId: String? = null,
    val known: Map<String, Long> = emptyMap(),   // entry name -> size when processed
    val pending: Map<String, Long> = emptyMap(), // entry name -> size last seen (waiting to settle)
    val lastScan: Long = 0,
)

@Serializable
enum class BatterySaver(val label: String) { PAUSE("Pause seeding"), SLOW("Slow uploads to 50 KB/s"), IGNORE("Keep seeding normally") }

@Serializable
data class Settings(
    val onboarded: Boolean = false,
    val theme: Int = 0,                 // 0 dark, 1 light, 2 follow phone
    val defaultSeedHere: Boolean = true,
    val seedingEnabled: Boolean = true,
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val minBattery: Int = 0,
    val batterySaver: BatterySaver = BatterySaver.SLOW,
    val uploadLimitKb: Int = 0,
    val mobileUploadLimitKb: Int = 0,
    val mobileCapMb: Int = 0,
    val scheduleEnabled: Boolean = false,
    val scheduleStart: Int = 22 * 60,
    val scheduleEnd: Int = 7 * 60,
    val scheduleDays: Int = 0b1111111,
    val dhtOnly: Boolean = false,
    val customTrackers: List<String>? = null,
    val encryptionPreferred: Boolean = true,
    val portMapping: Boolean = true,
    val vpnOnly: Boolean = false,
    val formatDefault: Format = Format.V1,
    val superSeedDefault: Boolean = false,
    val startOnBoot: Boolean = false,
    val reduceMotion: Boolean = false,
    val mobileUsedBytes: Long = 0,
    val mobileMonth: Int = -1,
    val totalUploaded: Long = 0,
    val monitorEnabled: Boolean = false,
    val listenPort: Int = 0,            // 0 = pick a random port on first start
    val tourDone: Boolean = false,
    val vpnReminder: Boolean = true,
    val power: Power = Power.NORMAL,
    val ultraGuard: Boolean = true,     // Ultra only on Wi-Fi while charging
    val mobileDayCapMb: Int = 0,
    val mobileDayBytes: Long = 0,
    val mobileDay: Int = -1,
    val stamp: Boolean = false,         // put the app's name and the time in new torrents
    val clean: CleanMode = CleanMode.ASK,
    val neverInclude: List<String> = Excludes.DEFAULT,
    val sealStopped: Boolean = false,   // encrypt private copies while they aren't being seeded
    val copiesLimitMb: Int = 0,         // most space private copies may use; 0 = no limit
    val rememberSearches: Boolean = false,
    val compactList: Boolean = false,
    val torrentApp: String = "",        // preferred torrent app's package; empty = ask
    val forgetSites: Boolean = false,   // clear site sessions whenever the app locks
    val safeCopies: Int = 3,            // other full copies needed before a torrent counts as safe to stop
    val safeAlerts: Boolean = true,
    val heatGuard: Boolean = true,
    val publisher: String = "",         // name shown in release proofs and on the release page
    val watchListings: Boolean = true,
    val hideDetails: Boolean = true,    // keep names out of notifications
    val seedChecks: Boolean = true,     // ask trackers every half hour how many full copies there are
    val seedCountOnMobile: Boolean = false,
    val feedTitle: String = "",
    val feedUrl: String = "",
    val seedLocked: Boolean = true,     // keep seeding while the app is locked
)

/** One line in the seeding activity log: what changed and why. kind: 0 info, 1 waiting, 2 resumed, 3 paused by you */
@Serializable
data class SeedEvent(val at: Long, val text: String, val kind: Int = 0)

@Serializable
data class AppState(
    val settings: Settings = Settings(),
    val torrents: List<TorrentRecord> = emptyList(),
    val listings: List<Listing> = emptyList(),
    val templates: List<Template> = DefaultTemplates.all,
    val submissions: List<Submission> = emptyList(),
    val accounts: List<SiteAccount> = emptyList(),
    val watchFolders: List<WatchFolder> = emptyList(),
    val events: List<SeedEvent> = emptyList(),
    val searches: List<String> = emptyList(),
    val presets: List<Preset> = emptyList(),
    val stats: List<StatDay> = emptyList(),
    val remotes: List<Remote> = emptyList(),
    val ownSites: List<OwnSite> = emptyList(),
    val filters: List<SavedFilter> = emptyList(),
    val releaseKey: String = "",        // the private half of the release proof key (Base64), kept only in the encrypted library
)

/** File names that are never put in a torrent. A star stands for anything. */
object Excludes {
    val DEFAULT = listOf("Thumbs.db", "desktop.ini", ".DS_Store", "__MACOSX", "._*", ".nomedia", ".thumbnails", "*.part", "*.crdownload", "*.tmp")
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private fun regex(p: String) = cache.getOrPut(p) { Regex(p.split('*').joinToString(".*") { Regex.escape(it) }, RegexOption.IGNORE_CASE) }
    fun matches(name: String, patterns: List<String>) = patterns.any { it.isNotBlank() && regex(it.trim()).matches(name) }
}

object DefaultTemplates {
    val all = listOf(
        Template(
            id = "tpl-general", name = "General release",
            title = "{name}",
            description = "{name}\n\nSize: {size}\nFiles: {count}\n\n{media}\n\n{files}\n\n{licence}\n\n{proof}\n\nPlease keep seeding after you finish downloading.",
            category = Category.OTHER,
        ),
        Template(
            id = "tpl-linux", name = "Open-source software",
            title = "{name}",
            description = "{name}\n\nOpen-source release.\nSize: {size}\n\nContents:\n{files}\n\n{licence}\n\n{proof}\n\nInfo hash: {hash}",
            category = Category.LINUX,
        ),
        Template(
            id = "tpl-data", name = "Dataset or research",
            title = "{name} (dataset)",
            description = "Dataset: {name}\n\nTotal size: {size} in {count} files.\n\nFiles:\n{files}\n\n{licence}\n\n{proof}",
            category = Category.DATA,
        ),
    )
}

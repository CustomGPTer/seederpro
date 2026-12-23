// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.publish

import uk.jj.seederpro.data.Category
import uk.jj.seederpro.data.Markup
import uk.jj.seederpro.data.Store

enum class Support(val label: String, val blurb: String) {
    AUTOMATIC("Automatic", "Seeder Pro submits it for you through the site's own API."),
    ASSISTED("Assisted", "The upload page opens inside Seeder Pro with your details ready. You log in, do any check and press submit."),
    DISCOVERY("Discovery only", "Cannot be published to. May find your torrent on its own. Never counted as a listing."),
    UNSUPPORTED("Not supported", "Checked and left out, with the reason shown."),
}

data class Site(
    val id: String,
    val name: String,
    val domain: String,
    val support: Support,
    val home: String,
    val uploadUrl: String,
    val contentScope: String,
    val accountRule: String,
    val approvalRequired: Boolean,
    val allowed: Set<Category>? = null,  // null = any category
    val titleMax: Int = 200,
    val dailyLimit: Int = 0,
    val categoryNames: Map<Category, String> = emptyMap(),
    val detailPattern: Regex? = null,
    val moderated: Boolean = false,
    val blockedInUk: Boolean = false,
    val notes: String = "",
    val evidence: String = "",
    val verified: String = "28 Nov 2026",
    val markup: Markup = Markup.PLAIN,  // how the site writes bold text, headings and links
    val own: Boolean = false,           // added by the user
)

object Sites {
    private val general = mapOf(
        Category.VIDEO to "Video", Category.AUDIO to "Audio", Category.APPLICATIONS to "Applications",
        Category.GAMES to "Games", Category.BOOKS to "Other / E-books", Category.IMAGES to "Other / Pictures",
        Category.LINUX to "Applications / UNIX", Category.DATA to "Other / Other", Category.ANIME to "Video / Anime",
        Category.OTHER to "Other",
    )

    val all: List<Site> = listOf(
        Site(
            id = "archive", name = "Internet Archive", domain = "archive.org", support = Support.AUTOMATIC, markup = Markup.HTML,
            home = "https://archive.org", uploadUrl = "https://archive.org/upload",
            contentScope = "Things you have the right to share: your own work, public domain or openly licensed material.",
            accountRule = "Free account. Automatic publishing needs your archive.org API keys (archive.org/account/s3.php).",
            approvalRequired = false, titleMax = 255,
            categoryNames = mapOf(
                Category.VIDEO to "movies", Category.AUDIO to "audio", Category.BOOKS to "texts", Category.IMAGES to "image",
                Category.APPLICATIONS to "software", Category.GAMES to "software", Category.LINUX to "software",
                Category.DATA to "data", Category.ANIME to "movies", Category.OTHER to "data",
            ),
            detailPattern = Regex("archive\\.org/details/[A-Za-z0-9._-]+"), moderated = true,
            notes = "Seeder Pro uploads only the .torrent. Archive.org then downloads the files from your seed once and hosts them itself, so keep seeding until the item page shows your files.",
            evidence = "Archive.org help: a valid, seeded .torrent uploaded into an item is retrieved when the item is derived. IAS3 API documented at archive.org/developers.",
        ),
        Site(
            id = "tpb", name = "The Pirate Bay", domain = "thepiratebay.org", support = Support.ASSISTED,
            home = "https://thepiratebay.org", uploadUrl = "https://thepiratebay.org",
            contentScope = "General. You are responsible for having the right to share what you upload.",
            accountRule = "Uploader accounts are applied for on the SuprBay forum and approved by moderators by hand. New accounts can upload 50 torrents a day.",
            approvalRequired = true, dailyLimit = 50, categoryNames = general,
            detailPattern = Regex("description\\.php\\?id=\\d+"), blockedInUk = true,
            notes = "Log in, then tap Upload on the site. Seeder Pro fills in the form and attaches your .torrent when the site asks for a file.",
            evidence = "Registration moved to manual approval via SuprBay with a 50 uploads per day limit (reported 2023).",
        ),
        Site(
            id = "1337x", name = "1337x", domain = "1337x.to", support = Support.ASSISTED, markup = Markup.BBCODE,
            home = "https://1337x.to", uploadUrl = "https://1337x.to/upload",
            contentScope = "General. You are responsible for having the right to share what you upload.",
            accountRule = "Free account, then 1337x staff must give you trial uploader status before the upload page works.",
            approvalRequired = true, categoryNames = general,
            detailPattern = Regex("/torrent/\\d+/"), blockedInUk = true,
            evidence = "1337x's own upload guide: request and receive trial uploader status, then use 1337x.to/upload.",
        ),
        Site(
            id = "lime", name = "LimeTorrents", domain = "limetorrents.to", support = Support.ASSISTED,
            home = "https://www.limetorrents.to", uploadUrl = "https://www.limetorrents.to/upload/",
            contentScope = "General. You are responsible for having the right to share what you upload.",
            accountRule = "Free account. The upload page is switched off until you log in.",
            approvalRequired = false, categoryNames = general,
            detailPattern = Regex("-torrent-\\d+\\.html"), blockedInUk = true,
            notes = "Another address, limetorrent.in, also calls itself LimeTorrents. Seeder Pro uses limetorrents.to, where the upload page was checked. You can change the address on this site's page.",
            evidence = "limetorrents.to/upload shows 'Please login or create a FREE account to enable this page'.",
        ),
        Site(
            id = "nyaa", name = "Nyaa", domain = "nyaa.si", support = Support.ASSISTED, markup = Markup.MARKDOWN,
            home = "https://nyaa.si", uploadUrl = "https://nyaa.si/upload",
            contentScope = "Only media from China, Japan and Korea (anime, dramas, music, books, software).",
            accountRule = "New sign-ups are currently closed, so only existing Nyaa accounts can upload.",
            approvalRequired = true, allowed = setOf(Category.ANIME, Category.VIDEO, Category.AUDIO, Category.BOOKS, Category.APPLICATIONS, Category.GAMES, Category.IMAGES),
            categoryNames = mapOf(Category.ANIME to "Anime", Category.VIDEO to "Live Action", Category.AUDIO to "Audio", Category.BOOKS to "Literature", Category.APPLICATIONS to "Software", Category.GAMES to "Software - Games", Category.IMAGES to "Pictures"),
            detailPattern = Regex("nyaa\\.si/view/\\d+"),
            evidence = "Wikipedia lists Nyaa registration as currently closed; content rules limit it to East Asian media.",
        ),
        Site(
            id = "linuxtracker", name = "Linuxtracker", domain = "linuxtracker.org", support = Support.ASSISTED, markup = Markup.BBCODE,
            home = "https://linuxtracker.org", uploadUrl = "https://linuxtracker.org/index.php?page=upload",
            contentScope = "Linux distributions and other open-source software only.",
            accountRule = "Free account needed before uploading.",
            approvalRequired = false, allowed = setOf(Category.LINUX, Category.APPLICATIONS),
            categoryNames = mapOf(Category.LINUX to "Linux", Category.APPLICATIONS to "Linux"),
            detailPattern = Regex("page=torrent-details&id=[0-9a-f]{40}"),
            evidence = "Long-running legal tracker; distribution projects upload releases there with an account.",
        ),
        Site(
            id = "academic", name = "Academic Torrents", domain = "academictorrents.com", support = Support.ASSISTED,
            home = "https://academictorrents.com", uploadUrl = "https://academictorrents.com/upload.php",
            contentScope = "Research datasets, papers and course material.",
            accountRule = "Free account needed before uploading.",
            approvalRequired = false, allowed = setOf(Category.DATA, Category.BOOKS),
            categoryNames = mapOf(Category.DATA to "Dataset", Category.BOOKS to "Paper"),
            detailPattern = Regex("academictorrents\\.com/details/[0-9a-f]{40}"),
            notes = "Academic Torrents runs its own tracker. If its upload page asks for its tracker address, add it in Settings > Trackers before creating the torrent.",
            evidence = "Non-profit research data site with account sign-up for uploading; active.",
        ),
        Site(
            id = "rutracker", name = "RuTracker", domain = "rutracker.org", support = Support.ASSISTED, markup = Markup.BBCODE,
            home = "https://rutracker.org/forum/index.php", uploadUrl = "https://rutracker.org/forum/index.php",
            contentScope = "General, with strict per-section release rules. The site is in Russian.",
            accountRule = "Free registration. Each release is a new forum topic in the right section and is checked by moderators.",
            approvalRequired = false, categoryNames = general, moderated = true,
            detailPattern = Regex("viewtopic\\.php\\?t=\\d+"),
            notes = "RuTracker adds your personal tracker key to the torrent. After posting, download the .torrent from your topic and add it in Seeder Pro with Re-seed a torrent, otherwise your seeding is not counted.",
            evidence = "Online with free registration (16 million users, May 2026).",
        ),
        Site(
            id = "dht", name = "DHT network", domain = "DHT", support = Support.DISCOVERY,
            home = "", uploadUrl = "", contentScope = "Anything you seed.", accountRule = "None.", approvalRequired = false,
            notes = "Every torrent you seed is announced on the DHT. Search engines that crawl the DHT may list it, but none of them can be published to and none is guaranteed.",
        ),
        Site(
            id = "ext", name = "EXT", domain = "ext.to", support = Support.DISCOVERY,
            home = "https://ext.to", uploadUrl = "", contentScope = "Search engine.", accountRule = "None found.", approvalRequired = false,
            notes = "A search engine that relies mainly on magnet links. No upload route was found, so it is discovery only.",
        ),
        Site(
            id = "tgx", name = "TorrentGalaxy", domain = "torrentgalaxy.to", support = Support.UNSUPPORTED,
            home = "", uploadUrl = "", contentScope = "", accountRule = "", approvalRequired = false,
            notes = "Went dark in 2025. Its main address later became a page promoting a crypto token, so the original site is treated as abandoned.",
        ),
        Site(
            id = "groups", name = "YTS, EZTV and FitGirl", domain = "yts.bz, eztvx.to, fitgirl-repacks.site", support = Support.UNSUPPORTED,
            home = "", uploadUrl = "", contentScope = "", accountRule = "", approvalRequired = false,
            notes = "Popular, but they only publish their own group's releases. There is no public upload.",
        ),
        Site(
            id = "rarbg", name = "RARBG", domain = "rarbg.to", support = Support.UNSUPPORTED,
            home = "", uploadUrl = "", contentScope = "", accountRule = "", approvalRequired = false,
            notes = "Closed for good in 2023. Sites using the name now are copies and often carry malware.",
        ),
    )

    /** Sites the user added: a community or tracker of their own, opened and filled in like the assisted ones. */
    val own: List<Site> get() = Store.state.value.ownSites.map { o ->
        val host = runCatching { java.net.URI(o.uploadUrl).host.orEmpty().removePrefix("www.") }.getOrDefault("")
        Site(id = o.id, name = o.name, domain = host, support = Support.ASSISTED, home = "https://$host", uploadUrl = o.uploadUrl, contentScope = o.note.ifBlank { "A site you added." },
            accountRule = "Set by the site.", approvalRequired = false, titleMax = o.titleMax, categoryNames = general, markup = o.markup, own = true, verified = "Added by you")
    }
    val publishable get() = all.filter { it.support == Support.AUTOMATIC || it.support == Support.ASSISTED } + own
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: own.firstOrNull { it.id == id }
}

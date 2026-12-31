// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import uk.jj.seederpro.BuildConfig
import uk.jj.seederpro.data.Store
import uk.jj.seederpro.ui.Tour
import uk.jj.seederpro.ui.components.Card
import uk.jj.seederpro.ui.components.Expandable
import uk.jj.seederpro.ui.components.Gap
import uk.jj.seederpro.ui.components.HexMark
import uk.jj.seederpro.ui.components.SectionTitle
import uk.jj.seederpro.ui.theme.extra

/** The Help centre's content: topics, each with short questions and plain-English answers. */
object HelpContent {
    data class Article(val q: String, val a: String, val tags: String = "")
    data class Topic(val id: String, val title: String, val blurb: String, val icon: ImageVector, val articles: List<Article>)

    val topics = listOf(
        Topic("start", "Getting started", "What Seeder Pro does and your first torrent", Icons.Rounded.RocketLaunch, listOf(
            Article("What is Seeder Pro?", "Seeder Pro makes torrents from files on your phone, shares (seeds) them from your phone, and helps you list them on torrent sites so other people can find them. Everything happens on your phone. There's no account and no Seeder Pro server."),
            Article("What are a torrent, seeding and a magnet link?", "A torrent is a small file that describes your files: their names, sizes and a fingerprint of every piece. A magnet link is the same thing as a short line of text. When someone opens either in a torrent app, their app finds you and downloads the pieces straight from your phone. Seeding just means sharing: your phone sends the pieces to whoever asks.", "torrent magnet seed"),
            Article("Make and share your first torrent", "1. Tap Create on the home screen.\n2. Pick a folder, or one or more files.\n3. Choose whether to seed the original files where they are, or a private copy.\n4. Read what the check found, and tap Create torrent.\n5. Share the magnet link or QR code, or create a listing.", "create first quick start"),
            Article("Do I need to keep Seeder Pro open?", "No. Making torrents and seeding both carry on in the background, with a notification. You can also use the home-screen widget or the quick-settings tile. For it to keep going with the screen off, allow Seeder Pro to run unrestricted (see Troubleshooting).", "background notification widget tile"),
            Article("Create only: seed on another device", "Turn off \"Seed on this phone\" when creating. Then save or share the .torrent file, or tap Open in a torrent app. On a computer, open the .torrent in an app such as qBittorrent and point it at the same files. When publishing, tick \"I'm seeding this elsewhere\".", "elsewhere computer qbittorrent"),
            Article("Does it work with the free Seeder?", "They're separate apps and can be installed side by side. Seeder Pro starts empty and can't open a Seeder backup. To seed something here that you made in Seeder, use Create > Re-seed a .torrent.", "free seeder import move"),
            Article("Take the guided tour again", "Go to Settings > About > Guided tour, or tap Guided tour at the top of this Help centre.", "tour"),
        )),
        Topic("create", "Creating torrents", "Files, checks, presets and advanced choices", Icons.Rounded.AddCircle, listOf(
            Article("Original files or a private copy?", "Original files use no extra space, but seeding stops if you move, rename, edit or delete them. A private copy leaves your originals untouched and sits in Seeder Pro's own storage, where USB, file managers and other apps can't see it. It uses the same amount of space again and is deleted if you uninstall Seeder Pro. See, export and remove copies in Settings > Files > Private copies.", "copy original storage space usb"),
            Article("Why does it ask for All files access?", "Android only lets apps read files where they are, without copying them, if you allow All files access. It's needed for seeding originals, re-seeding, watched folders and finding moved files. Without it, Seeder Pro still works using private copies.", "permission all files"),
            Article("Many torrents at once", "Create > Many torrents at once. Pick a folder, and every file and folder directly inside it becomes a torrent of its own. Untick any you don't want. They're made one after another in the background, and you can watch or cancel them from the home screen.", "batch bulk multiple"),
            Article("Presets", "A preset remembers every choice on the Create screen: format, trackers, licence, seeding rules and listing template. Save one with \"Save these choices as a preset\" and tap it next time. Manage them in Settings > New torrents > Presets. A watched folder can use one too.", "preset save choices"),
            Article("v1, hybrid or v2 only?", "v1 works on every site and in every app, so it's the default. Hybrid adds the newer format as well, which some modern apps use to spot damaged data faster. v2 only leaves out the old format, and many apps and sites can't open it yet.", "format hybrid v2"),
            Article("Private torrents and source tags", "A private torrent can only be reached through the trackers inside it. It isn't announced on the DHT or shared between people. Private communities ask for these. The source tag is a word some of them want as well. It gives the torrent a different hash, so the same files can be listed in more than one place.\n\nSome trackers put your personal key in their address. Links, QR codes and lists you share leave those addresses out, and so does the copy Seeder Pro sends to a listing site. Other people get the torrent from the tracker's own site. The .torrent file you save or share yourself still holds the key, because the tracker needs it.", "private flag source"),
            Article("Web links to the same files", "If the files are also on a web server, add their address under Advanced. Torrent apps can then download from there too, so people can finish even when your phone is off. For a folder, the address must be the folder that holds the torrent's folder, and end with /.", "web seed http server"),
            Article("Piece size", "Torrents split files into pieces. Automatic picks a size that suits. Bigger pieces make a smaller .torrent for very large files. Smaller pieces suit small files.", "piece size"),
            Article("Licences", "A licence says what people may do with your work, such as CC BY (share and change it, with credit). It's added to your listing. Only pick one that's yours to give, or the one the work already has.", "licence creative commons"),
            Article("Files that are left out", "System leftovers such as Thumbs.db, .DS_Store and half-finished downloads are never put in a torrent. Change the list in Settings > Files > Never include.", "exclude ignore junk"),
            Article("Re-seed a .torrent made elsewhere", "Create > Re-seed a .torrent. Pick the .torrent, then the folder that holds its files. Seeder Pro checks every piece first and only seeds if they all match. This is also how you seed the .torrent a site gives back to you (for example RuTracker, which adds your personal key).", "reseed existing"),
            Article("Watched folders", "Settings > Files > Watched folders. Seeder Pro checks each folder about every 15 minutes. New files become torrents once they've stopped changing for a minute, so half-copied files are never used. If something holds personal details, Seeder Pro follows your setting for those or leaves it for you to look at. While Seeder Pro is locked, watching waits until you unlock it.", "watch folder automatic"),
        )),
        Topic("seeding", "Seeding", "Status, speed, turns, rules and safe to stop", Icons.Rounded.Timeline, listOf(
            Article("What do Seeding, Paused and Waiting mean?", "Seeding: your torrents are being shared.\nOn, nothing to seed yet: ready, but no torrents are set to seed.\nPaused by you: nothing is sent until you press Resume, even after a restart.\nWaiting: one of your rules says not now (for example Wi-Fi only while you're on mobile data). Seeding carries on by itself when that changes.\nLocked: the phone was restarted and seeding waits for you to unlock once.\nOff: tap Start.", "status paused waiting off locked"),
            Article("When is it safe to stop?", "Once enough other people have a full copy, your torrent lives on without you. Seeder Pro counts them from the people connected to you and from trackers, and says so when there are three (change the number in Settings > Seeding > Safe to stop). It also warns you before you stop the only full copy. Turn on \"Stop when it's safe\" for a torrent and it stops by itself once there have been enough for 10 minutes. The count is the best that can be seen, not a promise: people can leave too.", "safe stop copies enough"),
            Article("The five speeds", "Gentle, Normal, Fast, Extra fast and Ultra set how many people can connect and how many torrents run at once. Normal suits most phones. Ultra uses everything the phone can give, so unless you change it, it only runs on Wi-Fi while charging and drops to Extra fast at other times. To cap how fast data goes out, use Settings > Seeding > Limits.", "speed ultra gentle power"),
            Article("Why is a torrent \"In the queue\"?", "Your speed runs a certain number of torrents at once. If you have more, they take turns, starting with those that have the fewest other copies. High priority torrents always get a place and Low ones go last. Set the priority under Rules for this torrent.", "queue turns waiting priority"),
            Article("Rules for one torrent", "Open a torrent > Rules for this torrent. It can stop at a ratio or after some hours, and have its own speed limit, number of people, priority and seeding times. When a goal is reached Seeder Pro stops it and says why. Resume starts a fresh seeding period.", "ratio stop hours limit schedule"),
            Article("Heat guard", "If the phone gets warm, Seeder Pro slows down. If it gets hot, it pauses until the phone has cooled, which protects the battery. Turn it off in Settings > Seeding > Speed.", "heat hot temperature battery"),
            Article("Why did seeding pause?", "Tap the status line on the home screen to open Seeding activity. It lists every pause, resume and drop-out with the time and the reason. If it says \"Paused by you\", the Pause button was pressed in the app, the notification, the widget or the tile.", "why pause reason activity log"),
            Article("Short drop-outs are ignored", "Connections blink: a VPN reconnects, Wi-Fi hands over, a charger wobbles. Seeder Pro waits 15 seconds before pausing for a rule, so brief blips never cut people off. If you lose the internet altogether it simply carries on when you're back.", "blip drop out grace vpn reconnect"),
            Article("Seed anyway for 1 hour", "When Seeder Pro is waiting because of a rule, the home screen and the notification offer \"Seed anyway\". It sets your rules aside for one hour. It never overrides \"Seed only when a VPN is on\" or the heat guard.", "override anyway"),
            Article("Mobile data limits", "Settings > Seeding > Limits. Set a speed limit for mobile data, and daily and monthly limits. When one is used up, seeding waits until you're on Wi-Fi or it starts again.", "data allowance mobile daily monthly"),
            Article("What does Shared count?", "Shared and ratio count only your files' data that other people actually received. Ratio is shared divided by the torrent's size: 1.00 means you've sent one full copy.", "shared ratio counted total"),
            Article("Super-seeding", "When you're the only person with the whole file, super-seeding hands each piece to a different person first, so the complete file exists among downloaders sooner and you upload less in total. Turn it off once others are seeding too.", "super seeding"),
            Article("It says my files have changed or moved", "If the files are moved, renamed, edited or deleted, Seeder Pro stops that torrent so nobody receives damaged data. If you moved them, open the torrent and tap Find the moved files. If they changed, put them back as they were and tap Check again, or make a new torrent.", "changed moved missing damaged find"),
        )),
        Topic("computer", "Handing over to a computer", "Let qBittorrent or Transmission take over", Icons.Rounded.Computer, listOf(
            Article("What does handing over do?", "Seeder Pro sends the torrent to the torrent app on your computer. The computer downloads the files from your phone and seeds them. When it has everything, seeding on the phone can stop by itself. Your computer can then stay on while your phone rests.", "handover computer remote"),
            Article("Set up qBittorrent", "1. On the computer, open qBittorrent > Tools > Options > Web UI and tick Web User Interface.\n2. Set a user name and a strong password.\n3. Tick \"Use HTTPS instead of HTTP\" and choose a certificate and key file. qBittorrent's own help explains how to make them.\n4. In Seeder Pro, open Settings > Network > My computers > Add. The address looks like https://192.168.1.20:8080, using your computer's address on your network.\n5. If the computer made its own certificate, compare the fingerprint shown and tap It matches.", "qbittorrent web ui https certificate"),
            Article("Set up Transmission", "Transmission doesn't offer HTTPS by itself, so it needs a small web server in front of it (a reverse proxy such as Caddy or nginx) that does. Add that https:// address in Seeder Pro. If you haven't set one up before, qBittorrent is easier.", "transmission proxy https"),
            Article("Why only HTTPS?", "Without it, anyone on the same network could read your password and see your torrents. If the computer uses a certificate it made itself, Seeder Pro remembers that exact one and refuses any other.", "https http secure"),
            Article("It can't connect", "Check that the computer is on and on the same network, that the web access is switched on, and that the computer's firewall allows it. If you see \"certificate has changed\" and you didn't change it, don't carry on. If you did, remove the computer and add it again.", "refused connect firewall"),
        )),
        Topic("connections", "Connections and VPNs", "Who can reach you, trackers, ports and VPNs", Icons.Rounded.Router, listOf(
            Article("Can people reach me?", "People can download from you in two ways: you connect out to them, or they connect in to you. Connecting out always works. Connecting in depends on your network. Home Wi-Fi with \"Open a port on my router\" usually allows it. Mobile networks and most VPNs don't. Seeding still works without it, just more slowly. Tap the connection card on the home screen for the full check.", "reach incoming connect card"),
            Article("Using a VPN", "A VPN changes the internet address other people see to the VPN's. Seeder Pro reminds you when none is on; dismiss it, or turn the reminder off in Settings > Privacy. Most VPNs block incoming connections, so fewer people reach you directly. If yours offers port forwarding, set that port as the listening port.", "vpn proton nord mullvad reminder"),
            Article("Seed only when a VPN is on", "Settings > Privacy. With this on, Seeder Pro locks all its connections to your VPN. If the VPN drops, nothing can go out over your normal connection, and after 15 seconds Seeder Pro pauses and waits. When the VPN is back it carries on by itself.", "vpn only kill switch leak lock"),
            Article("VPN port forwarding", "Some VPNs (for example Proton VPN on paid plans) can forward a port to you so people can connect in. Turn it on in your VPN app, note the port number, then enter it in Settings > Network > Listening port. If the VPN gives you a new port next time, update it there.", "port forwarding forward"),
            Article("Tracker doctor", "Trackers tell people who has your torrent, but they come and go. Settings > Network > Tracker doctor tests every one you use and swaps those that no longer answer. The torrents and their hashes stay the same, so magnet links you've already shared still work. Private torrents are left alone.", "tracker dead test fix"),
            Article("Trackers and DHT only", "The DHT does a tracker's job without any server, using an address book shared by everyone's torrent apps. DHT only leaves trackers out of new torrents. It works, but it's slower to start and some sites show 0 seeders at first.", "tracker dht only"),
            Article("Listening port", "The number other torrent apps use to connect in to your phone. Seeder Pro picks a random one the first time, because the old default (6881) is often slowed or blocked. If it says \"Can't accept connections\", another app is probably using it: pick a new one in Settings > Network.", "port 6881 listening cant accept"),
        )),
        Topic("publishing", "Publishing listings", "Sites, previews, templates and your release page", Icons.Rounded.CloudUpload, listOf(
            Article("How do people find my files?", "A site only shows your listing and its magnet link. When someone opens it, their torrent app asks the trackers and the DHT who has that torrent and connects straight to you. So keep seeding after you publish, or the listing shows no seeders.", "find listing"),
            Article("Automatic and assisted sites", "Automatic: Seeder Pro publishes for you using the site's official upload service (the Internet Archive). Assisted: Seeder Pro opens the real upload page inside the app with your details filled in. You log in, complete any check and press submit yourself, and Seeder Pro keeps track of it.", "automatic assisted sites"),
            Article("Add a site of your own", "Settings > Publishing > Sites and accounts > Add my own. Give it a name, the https:// address of its upload page, and how it writes descriptions (most forums use BBCode). It then works like an assisted site.", "own custom site tracker community"),
            Article("Writing a listing", "Start a line with # for a heading, put ** around words to make them bold, and start list lines with •. Seeder Pro turns that into each site's own format, and the preview shows how it will look. \"Add video and audio details\" fills in length, resolution and formats. Hidden details such as location are taken out of listing images.", "format bbcode markdown html preview media"),
            Article("Templates", "Write a title and description once and reuse it. Placeholders are filled in for you: {name}, {size}, {count}, {files}, {media}, {licence}, {proof}, {hash}, {magnet} and {date}. Manage them in Settings > Publishing > Listing templates.", "template placeholder"),
            Article("Setting up the Internet Archive", "Make a free account at archive.org, then open archive.org/account/s3.php to get your two API keys. Enter them in Settings > Publishing > Sites and accounts > Internet Archive. Seeder Pro uploads your .torrent and the Internet Archive fetches the files from your phone, so keep seeding until it shows Published.", "archive.org internet archive api keys"),
            Article("What does Needs attention mean?", "The site needs something only you can do: log in, complete a check, get uploader approval, or fix a field. Open it, do the step and carry on. Nothing is ever posted twice.", "needs attention captcha login"),
            Article("Watching your listings", "About once a day on Wi-Fi, Seeder Pro looks at the pages you've published and tells you if one has gone. It only reads the page. Turn it off in Settings > Publishing.", "watch gone removed deleted"),
            Article("Your own release page", "Settings > Publishing > Release page makes a web page of your releases, with an RSS feed that torrent apps can follow. You save it as a zip and put it on any web space you have. Private torrents are never included.", "rss feed web page website"),
        )),
        Topic("proof", "Release proof", "Show that files really came from you", Icons.Rounded.VerifiedUser, listOf(
            Article("What is it?", "A list of every file with its checksum, signed with a key only you have. People can check that the files came from you and nobody changed them on the way. It's optional and off by default, because everything signed with the same key can be linked together.", "signature sign key minisign checksum"),
            Article("How do I use it?", "Turn on Release proof when you create a torrent. Your key is made the first time. Share your public key somewhere people already trust, such as your website. Then share the proof from the torrent's page, or put it on your release page.", "public key share"),
            Article("How do people check it?", "In Seeder Pro: Settings > New torrents > Release proof > Check a release. On a computer, with the free minisign tool:\nminisign -Vm SHA256SUMS -P YOUR_PUBLIC_KEY\nsha256sum -c SHA256SUMS", "verify check"),
            Article("What if I lose my key?", "It's in your encrypted backup. Without a backup it can't be brought back, and you'd need to make a new one and tell people about it.", "lost key"),
        )),
        Topic("privacy", "Privacy and security", "The lock, encryption and what others can see", Icons.Rounded.Shield, listOf(
            Article("What other people can see", "Everyone downloading the same torrent can see your internet address and port, and which torrents you share. Your address shows roughly where you are and who your internet provider is. Seeder Pro appears to them as a standard libtorrent app. It doesn't make you anonymous. A VPN replaces your address with the VPN's.", "ip address see anonymous"),
            Article("Personal details in files", "Photos can hold where they were taken, and documents can hold your name. Seeder Pro looks through your files before making a torrent and offers to clean a private copy. Your originals are never changed. It covers common photo, video, PDF and Office files. It can't see what's in a picture or written in a document, so look for yourself too. Choose what happens in Settings > Files.", "exif location gps metadata clean"),
            Article("Anonymous torrents", "Most apps write their name and the time into every torrent. Seeder Pro doesn't, unless you switch it on in Settings > New torrents.", "created by stamp date anonymous"),
            Article("The lock", "Settings > Security. Set a PIN of 4 to 12 digits or a password of 8 or more characters. Your library is then sealed with it, so it can't be opened without it, even by someone who takes the phone apart. Wrong tries make you wait longer each time. You can add your fingerprint or face, choose when it locks, and have everything erased after 10 wrong tries.", "pin password lock fingerprint face erase"),
            Article("What if I forget my PIN or password?", "Nobody can recover it, including us. The only way back in is to clear Seeder Pro's storage in Android's Settings > Apps, then restore an encrypted backup. Files you seeded from their original place aren't affected. So make a backup, and keep its passphrase somewhere safe.", "forgot forgotten reset"),
            Article("Does seeding stop when it locks?", "No, unless you switch off \"Keep seeding while it's locked\" in Settings > Security. When the app locks, your library is closed and its key is wiped from memory. Seeding keeps only what it needs: the torrents being seeded and their totals. What's counted meanwhile is encrypted, and joins your library when you next unlock.\n\nThe files being shared still have to be readable, or nobody could download them.\n\nAfter the phone restarts, seeding waits until you've unlocked Seeder Pro once.", "locked restart seeding"),
            Article("Encrypting copies that aren't seeding", "Your library is always encrypted. Files being seeded have to be readable while they're shared. Turn on \"Encrypt copies that aren't seeding\" in Settings > Files and a private copy is encrypted whenever its torrent is stopped. Resuming decrypts it first, which takes a while for big files. Originals are never encrypted.", "encrypt copies files"),
            Article("Encrypted backup", "Settings > Library > Encrypted backup. It holds your .torrent files, listings, templates, presets, history, statistics, release key and settings, locked with a passphrase of its own. Passwords for sites and computers aren't included, and neither are the files you share.", "backup restore"),
            Article("No adverts, analytics or tracking", "None of them, and no crash reporting. The publishing browser blocks common advert and tracking networks. Seeder Pro's code is public, so anyone can check.", "ads tracking open source"),
            Article("Share legally", "Only share files you own or have permission to share. In the UK, sharing copyrighted material without permission is unlawful under the Copyright, Designs and Patents Act 1988.", "legal copyright law"),
        )),
        Topic("library", "Your library", "Searching, tags, statistics and export", Icons.Rounded.Hive, listOf(
            Article("Find a torrent", "The Torrents tab searches names, tags, comments and hashes. Use the chips to show only some, and the sort button to change the order. Compact list fits more on the screen.", "search sort filter"),
            Article("Tags and saved views", "Give torrents tags when you make them or on their page. Set up a search, filter and order you like, then choose Save this view from the sort menu. It appears as a chip at the start of the row.", "tag saved view filter"),
            Article("Do something to several at once", "Hold a torrent to start selecting, then tap others. You can resume, pause, stop, tag, copy links or remove them together.", "select multiple bulk"),
            Article("Statistics", "Settings > Library > Statistics shows what you've shared by day and which torrents shared most. They're totals only. Seeder Pro never records who connected to you.", "statistics totals chart"),
            Article("Export your list", "Settings > Library > Export saves a web page, a spreadsheet or a list of magnet links. An export isn't encrypted, so be careful where you keep it.", "export csv spreadsheet html"),
        )),
        Topic("trouble", "Troubleshooting", "Fixes for the most common problems", Icons.Rounded.Build, listOf(
            Article("Seeding keeps pausing", "Open Seeding activity (tap the status line on the home screen). Each pause shows its reason. If it's a rule, change it in Settings, or use \"Seed anyway\" for an hour. If it says \"Paused by you\", the Pause button was pressed in the app, the notification, the widget or the tile.", "keeps pausing pause stops"),
            Article("Seeding stops when the screen is off", "Settings > Running in the background > Battery restrictions, and allow Seeder Pro to run unrestricted. On Samsung phones also go to Settings > Apps > Seeder Pro > Battery > Unrestricted, and add Seeder Pro to Never sleeping apps.", "screen off battery samsung killed"),
            Article("Nobody is downloading (0 KB/s)", "Upload only happens when someone is downloading. Check that the torrent says Seeding, the connection check is healthy, and your listing or magnet link has actually been shared. New torrents can take a few minutes to be found through the DHT. If it's an old one, run the Tracker doctor.", "0 kb nobody peers zero"),
            Article("The notification is missing", "Android 13 and later need permission for notifications. Settings > Running in the background > Notifications, and allow them. Seeding works without it, but the notification is the easiest way to see and control it.", "notification permission"),
            Article("The library couldn't be opened", "This is rare. It happens if the phone's secure storage was reset or the library was damaged. The screen says what went wrong. If trying again doesn't help, erase Seeder Pro and restore your latest encrypted backup. Settings > Library > Diagnostics checks the library's health.", "failed damaged corrupt open"),
            Article("Getting updates", "Settings > About shows when an update is available and opens Seeder Pro's page on torusapps.com. The Torus Apps app can update it for you. Seeder Pro never installs anything by itself.", "update new version"),
        )),
        Topic("glossary", "Glossary", "Torrent words in plain English", Icons.AutoMirrored.Rounded.MenuBook, listOf(
            Article("Peer", "Any other torrent app connected to you for the same torrent."),
            Article("Seeder and leecher", "A seeder has the whole file and shares it. A leecher (or downloader) is still downloading. Leechers share the pieces they already have too."),
            Article("Swarm", "Everyone sharing or downloading the same torrent."),
            Article("Full copies", "How many other people have every piece. Once there are enough, the torrent lives on without you."),
            Article("Piece", "Torrents split files into equal pieces. Each piece is checked with its fingerprint, so damaged data is always spotted."),
            Article("Info hash", "The torrent's unique fingerprint. It's what a magnet link points to."),
            Article("Ratio", "How much you've shared divided by the torrent's size. 2.00 means you've sent two full copies."),
            Article("Tracker", "A matchmaking server that tells people who has a torrent."),
            Article("DHT", "A shared address book run by everyone's torrent apps. It finds people without any tracker. The nodes shown on the home screen are the apps your phone is in touch with. A few dozen or more is healthy."),
            Article("Port", "The numbered door other apps use to connect in to your phone."),
            Article("UPnP and NAT-PMP", "Ways an app can ask your home router to open a port. Seeder Pro uses them when \"Open a port on my router\" is on."),
        )),
    )

    fun search(q: String): List<Pair<Topic, Article>> {
        val words = q.lowercase().split(' ', ',', '?').filter { it.length > 1 }
        if (words.isEmpty()) return emptyList()
        return topics.flatMap { t -> t.articles.map { t to it } }
            .map { (t, a) ->
                val hay = (a.q + " " + a.a + " " + a.tags + " " + t.title).lowercase()
                val title = a.q.lowercase()
                Triple(t, a, words.sumOf { w -> (if (w in title) 3 else 0) + (if (w in hay) 1 else 0) + (if (a.tags.contains(w)) 2 else 0) } to words.all { it in hay })
            }
            .filter { it.third.second }
            .sortedByDescending { it.third.first }
            .map { it.first to it.second }
    }
}

@Composable
fun HelpScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    val results = remember(q) { HelpContent.search(q) }
    Page("Help centre", nav) {
        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HexMark(Modifier.size(40.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("How can we help?", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        Text("Search, or browse the topics below.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
                Gap(14)
                OutlinedTextField(
                    q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("For example: why did it pause?") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = extra.stroke),
                )
            }
        }
        if (q.isNotBlank()) {
            item { SectionTitle(if (results.isEmpty()) "No results" else "${results.size} result${if (results.size == 1) "" else "s"}") }
            if (results.isEmpty()) item {
                Card {
                    Text("Nothing matches \"${q.trim()}\"", style = MaterialTheme.typography.titleSmall)
                    Text("Try fewer or different words, browse the topics, or email us using the button at the bottom.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
            results.take(25).forEach { (t, a) ->
                item(key = "r" + t.id + a.q) { Card { Text(t.title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary); Expandable(a.q) { Text(a.a, style = MaterialTheme.typography.bodyMedium, color = extra.muted) } } }
            }
        } else {
            item { SectionTitle("Quick help") }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile("Guided tour", Icons.Rounded.Explore, Modifier.weight(1f)) {
                        Store.settings { it.copy(tourDone = false) }
                        nav.navigate("home") { popUpTo("home") { inclusive = false }; launchSingleTop = true }
                        Tour.start()
                    }
                    QuickTile("Connection check", Icons.Rounded.Wifi, Modifier.weight(1f)) { nav.navigate("connection") }
                    QuickTile("Seeding activity", Icons.Rounded.Timeline, Modifier.weight(1f)) { nav.navigate("activity") }
                }
            }
            item { SectionTitle("Topics") }
            HelpContent.topics.forEach { t ->
                item(key = t.id) {
                    Card(onClick = { nav.navigate("helptopic/${t.id}") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                                Icon(t.icon, null, tint = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.title, style = MaterialTheme.typography.titleMedium)
                                Text("${t.blurb} · ${t.articles.size} articles", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = extra.muted)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Still need help?") }
        item {
            Card(onClick = {
                val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:hello@torusapps.com"))
                    .putExtra(Intent.EXTRA_SUBJECT, "Seeder Pro ${BuildConfig.VERSION_NAME}: help")
                runCatching { ctx.startActivity(i) }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Mail, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Email hello@torusapps.com", style = MaterialTheme.typography.titleSmall)
                        Text("Say what you were doing and what you expected. Never send passwords or private files.", style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
                Text("Seeder Pro ${BuildConfig.VERSION_NAME} · Developed by Jonathan Jackson", style = MaterialTheme.typography.labelMedium, color = extra.muted,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { openUrl(ctx, SITE_APP) }.padding(6.dp))
            }
        }
    }
}

@Composable
private fun QuickTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier, onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(vertical = 16.dp, horizontal = 10.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
fun HelpTopicScreen(nav: NavHostController, id: String) {
    val t = HelpContent.topics.firstOrNull { it.id == id } ?: HelpContent.topics.first()
    Page(t.title, nav) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                Icon(t.icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(t.blurb, style = MaterialTheme.typography.bodyMedium, color = extra.muted)
            }
        }
        t.articles.forEachIndexed { i, a ->
            item(key = a.q) { Card { Expandable(a.q, initially = i == 0) { Text(a.a, style = MaterialTheme.typography.bodyMedium, color = extra.muted) } } }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                androidx.compose.material3.TextButton(onClick = { nav.popBackStack() }) { Text("All help topics") }
            }
        }
    }
}

@Composable
private fun <T> remember(key: Any?, calc: () -> T): T = androidx.compose.runtime.remember(key) { calc() }

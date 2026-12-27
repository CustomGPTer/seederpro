<p align="center"><img src="screens/seederpro-icon.svg" width="96" height="96" alt="Seeder Pro icon"></p>

<h1 align="center">Seeder Pro</h1>

<p align="center"><b>Make, seed and publish torrents, with a privacy check and an encrypted library.</b><br>A free Android app. No adverts, no tracking.</p>

<p align="center"><a href="https://torusapps.com/seederpro/"><b>Download Seeder Pro APK</b></a> &nbsp;·&nbsp; <a href="https://torusapps.com/apps/">All Torus apps</a> &nbsp;·&nbsp; <a href="https://torusapps.com/seederpro/privacy/">Privacy policy</a></p>

<p align="center"><img src="screens/seederpro-1.webp" width="220" alt="Seeder Pro home screen"> <img src="screens/seederpro-2.webp" width="220" alt="Seeder Pro finding personal details before sharing"> <img src="screens/seederpro-3.webp" width="220" alt="One torrent in Seeder Pro, marked safe to stop"></p>

## Security and privacy at a glance

- **Always encrypted.** Your torrents, listings, logins, statistics and settings are in one library encrypted with AES-256 (SQLCipher), whether you set a lock or not.
- **Useless if it's copied.** The key is sealed by your phone, so a library file taken off the phone can't be opened.
- **PIN or password.** Optional, and it protects the key itself with Argon2id, not just the screen. Wrong guesses mean longer and longer waits, with an optional erase after 10, and fingerprint or face unlock.
- **No key in memory while locked.** When the app locks, the library is closed and its key is wiped. Seeding carries on with only what it needs.
- **Checked before you share.** Location, names and serial numbers are found in common photo, video, PDF and Office files, and cleaned from a private copy. Your originals are never changed.
- **Nothing added to your torrents.** They don't carry the app's name or the time you made them, unless you switch that on.
- **VPN lock.** Optional. If the VPN drops, nothing goes out another way.
- **Safe to pass on.** Links, QR codes and exports leave out your private tracker keys, and secure trackers are always checked.
- **Checked, not claimed.** No adverts, no trackers, no analytics, no account. The [X-ray on torusapps.com](https://torusapps.com/seederpro/) lists every permission, every release is checked against this code, and [SECURITY.md](SECURITY.md) says what is protected and what isn't.

## Open source

Seeder Pro is free and open source under the [GNU GPL version 3](LICENSE), with the additional terms in [NOTICE](NOTICE). Anyone can read the code, check what it does and build it themselves.

- **Source code:** the [`SeederPro/`](SeederPro/) folder.
- **How it is secured:** [SECURITY.md](SECURITY.md) explains what it protects against and how.
- **Every release is checked:** the [Verify release](../../actions/workflows/verify.yml) workflow builds Seeder Pro from this code and confirms the published APK matches it file for file (apart from its signature).
- **Forks are welcome,** but they must keep the credit "Based on Seeder Pro by Jonathan Jackson – torusapps.com" in their About screen, use their own name and icon, and stay under GPL-3.0.
- **Questions and ideas:** [Torus Apps community](https://github.com/CustomGPTer/torus-community/discussions).

### Build it yourself

JDK 17 or 21 and the Android SDK (platform 36, build tools 35.0.0):

```
cd SeederPro
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease
python3 ../.github/verify_apk.py SeederPro.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Without a `keystore.properties` file the build is left unsigned. The last line compares your build with an APK downloaded from torusapps.com or the Releases page.

## About Seeder Pro

Everything in Seeder, and far more: it tells you when a torrent is safe to stop, takes location and names out of your files before you share, hands seeding over to your computer, and keeps your library encrypted behind an optional PIN or password.

### Before you share

- **Personal details check:** Looks through common photo, video, PDF and Office files and offers to clean a private copy. Your originals are never changed.
- **Nothing added:** New torrents don't carry the app's name or the time, unless you switch that on.
- **Junk left out:** Thumbs.db, .DS_Store and part-finished downloads are left out for you. Add names of your own.
- **Licences:** Say what people may do with your work.

### Creating

- **Many at once:** Every item in a folder becomes its own torrent, made one after another in the background.
- **Every format:** v1, hybrid v1+v2 or v2 only, private torrents, web seeds, your own trackers and piece size.
- **Presets:** Save your choices once and pick them next time.
- **Release proof:** Optional. A signed list of every file, in formats free tools can check.

### Seeding

- **Safe to stop:** Shows how many other people have a full copy, and says when you can stop without the torrent dying.
- **Five speeds:** Gentle, Normal, Fast, Extra fast and Ultra, which keeps to Wi-Fi while charging unless you say otherwise.
- **Automatic turns:** The torrents that need you most go first and the rest take turns.
- **Rules, for everything or one torrent:** Wi-Fi only, charging, battery, seeding times, speed, data limits, priority and stopping points.
- **Heat guard:** Slows down when the phone gets warm and pauses if it gets hot.
- **Find moved files, and a tracker doctor:** Puts right the two things that most often stop a torrent working.
- **Hand over to a computer:** qBittorrent or Transmission takes over seeding, over HTTPS only.

### Publishing

- **Eight sites, and your own:** Automatic on the Internet Archive, assisted on seven other sites and any you add.
- **See it first:** Write once and preview it in each site's own format.
- **Your own release page:** A web page and an RSS feed of your releases to put on any web space.
- **Watches your listings:** Looks once a day and tells you if a page has gone.

## Download the Seeder Pro APK

- **Official download:** [torusapps.com/seederpro](https://torusapps.com/seederpro/), where you confirm you have read the note about using it within the law before the APK downloads.
- **Needs:** Android 10 or later. **Works on:** phones, tablets, foldables.
- **Updates:** the free [Torus Apps](https://torusapps.com/torusapps/) app installs every Torus app and keeps them up to date.

## Privacy

| Adverts | Trackers | Internet access |
| :---: | :---: | :---: |
| None | None | Yes |

BitTorrent is public: people sharing a torrent with you can see your internet address. Full details: [privacy policy](https://torusapps.com/seederpro/privacy/) and [terms of use](https://torusapps.com/seederpro/terms/).

---

Seeder Pro is developed by Jonathan Jackson, is open source under GPL-3.0, and is one of the free Android apps at [Torus Apps](https://torusapps.com/), all with no adverts and no tracking. Questions: [hello@torusapps.com](mailto:hello@torusapps.com).

If it's useful to you, you can [buy me a coffee](https://torusapps.com/coffee?from=github). Even one helps, and nothing is ever locked.

# Seeder Pro security notes

These notes describe Seeder Pro 1.0.4: what it protects, how, and what it can't protect.

## The library

Everything Seeder Pro knows (torrents, .torrent files, listings, images, site logins, statistics, settings and your release key) is kept in one SQLCipher database, encrypted with AES-256. The key is 32 random bytes made on the phone. It's stored in `library.key`, sealed with a key held by Android Keystore, in the phone's security chip where there is one. Copying the files off the phone isn't enough to open them.

**The lock** is optional. With it on, the library key is first wrapped with a key made from your PIN (4 to 12 digits) or password (8 to 64 characters) by Argon2id (64 MB, 3 passes; 32 MB and 4 passes on a phone short of memory), then sealed by Keystore. Without the PIN or password the library can't be opened, even by the app.

- After three wrong tries there's a wait before the next: 30 seconds, 1 minute, 5, 15, 30, 1 hour, then 3 hours each. Waits are timed with a clock the user can't change, and a restart begins the wait again.
- Erasing everything after 10 wrong tries is optional and off by default.
- Fingerprint or face unlock is optional and uses a separate Keystore key that needs a strong biometric check.
- Screens are hidden from screenshots and Recents while the lock is on.
- There is no recovery code. A backup is the only way back.

**Seeding while locked.** When the app locks, the library is closed and its key is wiped from memory, whether or not anything is seeding. Seeding then has only what it needs, in memory: the torrents being seeded, their totals, the seeding settings and, if a computer is taking over a torrent at that moment, that computer's login. Listings, site logins, your release key, other torrents and history are gone from memory. The `.torrent` files the engine may need again are encrypted with a key that only exists in memory. What changes meanwhile is written every 20 seconds or so to a holding file, encrypted with AES-256-GCM under a one-off key that was put inside the library just before it closed, and padded so its size says little. At the next unlock it's merged into the library and deleted. A holding file that has been altered, or one from an earlier lock, isn't used. Notifications never show names while the app is locked. The files being shared have to stay readable, or nobody could download them.

Work you start yourself (making torrents, publishing) keeps the library open until it finishes, then it's closed. "Keep seeding while it's locked" can be switched off, and then nothing is seeded until you unlock. After the phone restarts, or if Android closes the app, seeding waits until you've unlocked once.

## Files being shared

- **Original files** stay where they are and are not encrypted by Seeder Pro.
- **Private copies** are kept in the app's own storage, which USB, file managers and other apps can't read. They have to be readable while they're seeded. With "Encrypt copies that aren't seeding" on, a stopped torrent's copy is encrypted (AES-256-GCM in 1 MB chunks, with file names) and the plain copy is removed after the encrypted one has been read back and compared. Deleting a file doesn't prove that every trace has gone from flash storage.

## Before sharing

Files are checked for location, names and camera serial numbers in common photo, video, PDF and Office formats. Cleaning always works on a private copy, never the original. It can't see what's in a picture or written in a document, and it doesn't cover every format. Artist and album tags in music and video are left, because they describe the work.

New torrents don't contain the app's name or the time unless you switch that on.

## Network

- BitTorrent is public. People sharing a torrent with you, its trackers and the DHT can see the internet address you use. Seeder Pro doesn't make you anonymous. A VPN changes the address they see.
- **Trackers** in a torrent are each told about it, so people can find you. They see your internet address and which torrent it is. A torrent made elsewhere is only announced once your files have been checked against it. Private torrents are only announced to their own trackers, never on the DHT.
- **Secure trackers** (`https://`) are checked against the certificate authorities Android trusts. The check can't be switched off, and a tracker that fails it is refused.
- **Your private tracker key stays with you.** Private trackers put a member's own key in their address. Magnet links, QR codes, listings, exports, the release page and the .torrent sent to a listing site leave those addresses out. The .torrent file you save or share yourself still holds the key, because the tracker needs it, and Seeder Pro says so. Encrypted backups hold it too, so restored torrents can seed.
- **Seed only when a VPN is on** binds the app's connections to the VPN's network. If the VPN drops, they fail instead of going another way. How a VPN treats your traffic is up to its provider.
- **Handing over to a computer** works over HTTPS only. A certificate the computer made itself has to be confirmed by its fingerprint once, and from then on only that exact one is accepted.
- **Assisted publishing** opens the site's real page in a WebView with third-party cookies off and common advert and tracking hosts blocked. A saved login is only filled in on that site's own address.
- Opening Settings checks for a newer version by reading a signed catalogue from torusapps.com. Nothing is installed by the app.
- There are no adverts, analytics, crash reports or accounts, and no Seeder Pro server.

Statistics are totals only. No other person's address is ever saved. To count full copies, the engine remembers who finished downloading for up to an hour, as scrambled numbers in memory.

## Backups and exports

Encrypted backups use a passphrase of their own (Argon2id, then AES-256-GCM in chunks that can't be cut, swapped or altered without being noticed). They never include site or computer passwords, API keys or the files you share. They do include your release key. Exports (web page, spreadsheet, magnet links) and the release page are not encrypted. Android's cloud backup and device transfer are switched off.

## Release proof

File lists use `sha256sum` format and are signed with Ed25519 in minisign's format, so they can be checked without Seeder Pro. The private key stays in the encrypted library. Releases signed with the same key can be linked to each other.

## Check the APK matches this code

Every release is checked: the **Verify release** workflow builds Seeder Pro from this source and compares every file inside the published APK with its own build. The only files allowed to differ are the signature files, which only the original signing key can make. You can run the same check yourself with `.github/verify_apk.py`. Two small files of start-up hints (`assets/dexopt/baseline.prof` and `.profm`) are stored compressed, and the same hints compress differently on different computers, so for those the unpacked contents are compared.

SQLCipher and the Java half of the torrent engine (libtorrent4j) come as published libraries from Maven Central, at the versions in `SeederPro/app/build.gradle.kts`. The native half is included ready-built. It is libtorrent4j's own source and settings plus one small file, and [BUILD.md](SeederPro/native/BUILD.md) shows how to build it yourself.

## Reporting a problem

Please email **hello@torusapps.com** with "Seeder Pro security" in the subject, rather than opening a public issue. Leave out passwords, backups and private files. Confirmed issues are fixed and credited (with your permission) on torusapps.com.

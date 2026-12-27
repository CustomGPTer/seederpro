# Seeder Pro 1.0.2

Developed by Jonathan Jackson © 2026 · [torusapps.com](https://torusapps.com/seederpro/)

Version code 3, application ID `uk.jj.seederpro`. Android 10 and later. The application ID and signing certificate must stay the same for updates to install.

## Building

JDK 17 or 21, Android SDK platform 36 and build tools 35.0.0. Put the SDK's path in `local.properties` (`sdk.dir=/path/to/android-sdk`) or open the folder in Android Studio.

```
./gradlew assembleRelease
```

Without a `keystore.properties` file the release is left unsigned. To sign your own build, copy `keystore.properties.example` to `keystore.properties` and fill it in. Never commit it, or the key.

Unused code is removed but nothing is renamed, so the same source gives the same files. `../.github/verify_apk.py` compares two APKs.

## Tests

```
./gradlew testDebugUnitTest
```

The tests run the real torrent engine on the computer (Linux x86_64). They cover the lock, key and backup formats, creating and seeding every torrent format to another client, the cleaner on files made by real programs, release proofs, the queue and rules, publishing formats, computers with their own certificates, and every screen.

## Layout

| Folder | What's in it |
| --- | --- |
| `security/` | Library key, lock, Argon2id, biometrics, encrypted streams and copies |
| `data/` | Models, the encrypted library, backups |
| `engine/` | Creating, checking, cleaning, seeding, queue, trackers, computers, proofs |
| `publish/` | Sites, listings, exports, the release page and listing watch |
| `service/` | Background services, seeding rules, alerts, widget and tile |
| `check/` | Password strength meter |
| `ui/` | Screens, tour and Help centre |
| `native/` | How the torrent engine in `app/src/main/jniLibs` is built |

## Licences

GPL-3.0-only with the terms in `NOTICE`. Uses libtorrent and Boost, libtorrent4j (MIT), SQLCipher (BSD-style), zxcvbn4j (MIT), ZXing (Apache 2.0), AndroidX, Jetpack Compose and Kotlin (Apache 2.0), and the EFF large wordlist (CC BY 3.0).

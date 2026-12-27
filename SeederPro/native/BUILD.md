# Seeder Pro native engine

`app/src/main/jniLibs` holds libtorrent4j 2.1.0-39 for each kind of phone, built from its own source with its own settings and versions: NDK r29, Boost 1.90.0, OpenSSL 3.5.5 and libtorrent at 24a3adf35d3e689bde700371337aad61b160bafa. It takes the place of the generic `libtorrent4j-android-*` packages, so don't add those as well. Tests on a computer use the generic Linux one.

There is one addition, `engine_trust.cpp`. libtorrent4j's OpenSSL is built without file access, so it can't read a certificate list by itself. Seeder Pro hands it the certificate authorities Android trusts (`com.torusapps.engine.TrustedRoots`), and `build-engine.sh` adds one line to `session_impl.cpp` that puts them in the session's TLS settings. Certificate and host name checks are always on. With no list, https trackers are refused.

## Rebuilding

On Linux x86-64 with CMake 3.31, make, Perl, Python 3, git and curl:

```
export ANDROID_NDK_HOME=/path/to/android-ndk-r29
bash native/build-engine.sh arm64-v8a      # then armeabi-v7a and x86_64
```

Each takes about five minutes on four cores and writes to `app/src/main/jniLibs`. `ENGINE.sha256` lists the files in this release. The script stops if the source it patches has changed. libtorrent, libtorrent4j, Boost, OpenSSL, libdatachannel, libjuice, usrsctp and plog keep their own licences (see [NOTICE](../../NOTICE)).

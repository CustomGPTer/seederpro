#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
# build-engine.sh <arm64-v8a|armeabi-v7a|x86_64|x86> : libtorrent4j 2.1.0-39 with its own build settings and versions,
# plus engine_trust.cpp. Linux x86-64, about 20 minutes. See BUILD.md.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; abi="$1"; : "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Linux NDK r29}"
W="$(mktemp -d)"; echo "Building $abi in $W"; cd "$W"
T="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
case "$abi" in
  arm64-v8a) triple=aarch64-linux-android28; ssl="linux-aarch64"; sslx="-march=armv8-a+crypto"; jam=android-arm64; tool=clang-arm64;;
  armeabi-v7a) triple=armv7a-linux-androideabi28; ssl="linux-armv4"; sslx="-march=armv7-a -mfpu=neon"; jam=android-arm; tool=clang-linux-arm;;
  x86_64) triple=x86_64-linux-android28; ssl="linux-x86_64"; sslx=""; jam=android-x86_64; tool=clang-x86_64;;
  x86) triple=i686-linux-android28; ssl="linux-elf"; sslx=""; jam=android-x86; tool=clang-x86;;
  *) echo "Unknown type $abi"; exit 1;;
esac
git clone -q https://github.com/aldenml/libtorrent4j lt4j; git -C lt4j checkout -q v2.1.0-39
git -C lt4j submodule update -q --init --recursive
test "$(git -C lt4j/swig/deps/libtorrent rev-parse HEAD)" = 24a3adf35d3e689bde700371337aad61b160bafa
curl -fsSL --retry 3 https://archives.boost.io/release/1.90.0/source/boost_1_90_0.tar.gz | tar -xz
curl -fsSL --retry 3 https://github.com/openssl/openssl/releases/download/openssl-3.5.5/openssl-3.5.5.tar.gz | tar -xz
(cd boost_1_90_0 && ./bootstrap.sh > bootstrap.txt)
export CC="$T/bin/$triple-clang" CXX="$T/bin/$triple-clang++" AR="$T/bin/llvm-ar" LD="$T/bin/ld" RANLIB="$T/bin/llvm-ranlib"
(cd openssl-3.5.5
 ./Configure $ssl no-deprecated no-shared no-makedepend no-static-engine no-stdio no-posix-io no-threads no-ui-console no-zlib no-zlib-dynamic no-apps no-tests -fno-strict-aliasing -fvisibility=hidden -O3 -fPIC $sslx --prefix="$W/ssl" --libdir=lib > configure.txt
 make -j"$(nproc)" build_libs > make.txt 2>&1 && make install_dev > install.txt 2>&1)
cd lt4j/swig
cp "$here/engine_trust.cpp" .
python3 - <<'P'
from pathlib import Path
def change(p, a, b):
    s = Path(p).read_text()
    if s.count(a) != 1: raise SystemExit(f"{p} has changed: {a!r} found {s.count(a)} times")
    Path(p).write_text(s.replace(a, b))
change("Jamfile", "\t libtorrent_jni.cpp\n", "\t libtorrent_jni.cpp engine_trust.cpp\n")
change("Jamfile", "    <include>.\n\n    : # default build", "    <include>.\n    <include>$(OPENSSL_ROOT)/include\n\n    : # default build")
p = "deps/libtorrent/src/session_impl.cpp"
change(p, "\t\tm_ssl_ctx.set_default_verify_paths(ec);\n", "\t\tm_ssl_ctx.set_default_verify_paths(ec);\n\t\ttorus_trust(m_ssl_ctx.native_handle());\n")
s = Path(p).read_text(); Path(p).write_text("struct ssl_ctx_st;\nextern void torus_trust(ssl_ctx_st*);\n" + s)
P
export ANDROID_TOOLCHAIN="$T" BOOST_ROOT="$W/boost_1_90_0" OPENSSL_ROOT="$W/ssl" LIBTORRENT_ROOT="$PWD/deps/libtorrent"
out="$here/../app/src/main/jniLibs/$abi"; mkdir -p "$out"
"$BOOST_ROOT/b2" -j"$(nproc)" --user-config=config/$jam-config.jam variant=release toolset=$tool target-os=android location=bin/out
"$T/bin/llvm-strip" --strip-unneeded -x -g bin/out/libtorrent4j.so
cp bin/out/libtorrent4j.so "$out/"; sha256sum "$out/libtorrent4j.so"

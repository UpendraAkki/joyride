#!/usr/bin/env bash
# Builds libspeech.so for phones (arm64) into app/src/main/jniLibs, and for emulators (x86_64) into debug builds only. Needs Rust and the NDK; the
# "Speech engine" workflow runs it, and what it builds is committed, so building the app needs neither.
set -euo pipefail
cd "$(dirname "$0")"
bin="${ANDROID_NDK_HOME:?}/toolchains/llvm/prebuilt/linux-x86_64/bin"
# 16 KB pages: Google Play asks for them from Android 15 on.
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android30-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$bin/x86_64-linux-android30-clang"
rustup target add aarch64-linux-android x86_64-linux-android
for pair in aarch64-linux-android:main/jniLibs/arm64-v8a x86_64-linux-android:debug/jniLibs/x86_64; do
  target="${pair%%:*}" to="../../app/src/${pair##*:}"
  cargo build --release --locked --lib --target "$target"
  mkdir -p "$to"
  cp "target/$target/release/libspeech.so" "$to/"
done
cargo build --release --locked --example bench --target aarch64-linux-android
ls -l ../../app/src/*/jniLibs/*/libspeech.so

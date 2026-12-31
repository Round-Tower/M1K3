#!/usr/bin/env bash
# Builds libm1k3ear.so (tinyasr + m1k3_ear.c) for the two ABIs the app has, into jniLibs, and records what they
# were built from. Needs a rustup Rust with the aarch64-linux-android and x86_64-linux-android targets (Homebrew's
# has no Android targets; point CARGO at the right one) and the NDK pinned in gradle/libs.versions.toml.
# Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8.
set -euo pipefail
app="$(cd "$(dirname "$0")/../.." && pwd)"
src="$app/third_party/tinyasr"
out="$app/composeApp/src/androidMain/jniLibs"
ndk="${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/$(sed -n 's/^ndk = "\(.*\)"/\1/p' "$app/gradle/libs.versions.toml")"
bin="$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin)"
cargo="${CARGO:-cargo}"
target="${CARGO_TARGET_DIR:-$app/build/ear}"
api="$(sed -n 's/^android-minSdk = "\(.*\)"/\1/p' "$app/gradle/libs.versions.toml")"
[ -x "$bin/llvm-strip" ] && [ -n "$api" ] || { echo "error: no NDK at $ndk, or no minSdk" >&2; exit 1; }

build() { # rust target, clang target, abi
  (cd "$src" && RUSTFLAGS="--remap-path-prefix=$src=tinyasr --remap-path-prefix=$HOME=~" \
    "$cargo" build --quiet --release --features c-api --target "$1" --target-dir "$target")
  mkdir -p "$out/$3"
  "$bin/$2$api-clang" -std=c11 -O2 -Wall -Wextra -Werror -fPIC -shared -fvisibility=hidden -I"$src/include" \
    "$app/tools/ear/m1k3_ear.c" "$target/$1/release/libtinyasr.a" -lm -ldl \
    -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-soname,libm1k3ear.so \
    -Wl,-z,relro,-z,now -Wl,--build-id=none -s -o "$out/$3/libm1k3ear.so"
}
build aarch64-linux-android aarch64-linux-android arm64-v8a
build x86_64-linux-android x86_64-linux-android x86_64
rm -f "$src/Cargo.lock"

# EarLibraryTest reads this: a source changed without a rebuild, or a library swapped by hand, fails there.
cd "$app"
{ find third_party/tinyasr/src third_party/tinyasr/include -type f; echo third_party/tinyasr/Cargo.toml; echo tools/ear/m1k3_ear.c
  find composeApp/src/androidMain/jniLibs -name libm1k3ear.so; } | LC_ALL=C sort | xargs shasum -a 256 > tools/ear/built.sha256
ls -l composeApp/src/androidMain/jniLibs/*/libm1k3ear.so

#!/usr/bin/env bash
# Bygger native/pixels.rs uden cargo og uden netværk. Argumenter: mappe til Android-udgaverne, mappe til computerens
# (tests), og derefter de Android-udgaver, der skal bygges (arm64-v8a, armeabi-v7a, x86_64).
# Stier kan overskrives: SOULS_TOOLS (cache), RUSTUP_HOME, RUSTC, ANDROID_NDK_HOME/ANDROID_NDK_ROOT, SOULS_ANDROID_API.
set -eu
src=$(cd "$(dirname "$0")" && pwd)/pixels.rs
android=${1:?mangler mappe til Android-udgaverne}
host=${2:?mangler mappe til computerens udgave}
shift 2
cache=${SOULS_TOOLS:-$(dirname "$src")/../../../_tools-cache}

case "$(uname -s)" in
    Darwin) os=apple-darwin ;;
    *) os=unknown-linux-gnu ;;
esac
case "$(uname -m)" in
    x86_64|amd64) cpu=x86_64 ;;
    aarch64|arm64) cpu=aarch64 ;;
    *) cpu=$(uname -m) ;;
esac
host_triple="$cpu-$os"

if [ -z "${RUSTUP_HOME:-}" ] && [ -d "$cache/sdks/rustup" ]; then export RUSTUP_HOME="$cache/sdks/rustup"; fi
rustup_home=${RUSTUP_HOME:-$HOME/.rustup}
if [ -n "${RUSTC:-}" ]; then
    rustc=$RUSTC
elif [ -x "$rustup_home/toolchains/stable-$host_triple/bin/rustc" ]; then
    rustc="$rustup_home/toolchains/stable-$host_triple/bin/rustc"
elif command -v rustc >/dev/null 2>&1; then
    rustc=$(command -v rustc)
else
    echo "build.sh: rustc blev ikke fundet. Sæt RUSTC, eller RUSTUP_HOME/SOULS_TOOLS så værktøjskæden findes." >&2
    exit 1
fi

ndk=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}
for base in "$cache/sdks/ndk" "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/ndk"; do
    if [ -n "$ndk" ]; then break; fi
    if [ -d "$base/toolchains/llvm" ]; then ndk=$base; break; fi
    if [ -d "$base" ]; then
        for version in "$base"/*; do
            if [ -d "$version/toolchains/llvm" ]; then ndk=$version; fi
        done
    fi
done
if [ -z "$ndk" ] || [ ! -d "$ndk" ]; then
    echo "build.sh: Android NDK blev ikke fundet. Sæt ANDROID_NDK_HOME (eller læg den i \$SOULS_TOOLS/sdks/ndk)." >&2
    exit 1
fi
clang=
for dir in "$ndk"/toolchains/llvm/prebuilt/*/bin; do
    if [ -d "$dir" ]; then clang=$dir; break; fi
done
if [ -z "$clang" ]; then
    echo "build.sh: clang til Android blev ikke fundet i NDK'et ($ndk)." >&2
    exit 1
fi
api=${SOULS_ANDROID_API:-30}
flags=(--edition 2021 --crate-type cdylib --crate-name souls_pixels -Dwarnings -C opt-level=3 -C panic=abort -C strip=symbols -C codegen-units=1)

mkdir -p "$host"
"$rustc" "${flags[@]}" "$src" -o "$host/libsouls_pixels.so"
for abi in "$@"; do
    case "$abi" in
        arm64-v8a) target=aarch64-linux-android; linker=$target ;;
        x86_64) target=x86_64-linux-android; linker=$target ;;
        armeabi-v7a) target=armv7-linux-androideabi; linker=armv7a-linux-androideabi ;;
        *) echo "build.sh: ukendt udgave: $abi" >&2; exit 1 ;;
    esac
    out=$android/$abi
    mkdir -p "$out"
    "$rustc" "${flags[@]}" --target "$target" -C linker="$clang/$linker$api-clang" \
        -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-soname,libsouls_pixels.so "$src" -o "$out/libsouls_pixels.so"
done

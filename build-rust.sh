#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME ke folder NDK r28c atau versi yang lebih baru}"
export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
function compile_engine() {
    local target="$1" abi="$2" cc="$3" env_name
    env_name=$(printf '%s' "$target" | tr 'a-z-' 'A-Z_')
    env "CARGO_TARGET_${env_name}_LINKER=${cc}26-clang" CARGO_TARGET_DIR=engine/target cargo build --locked --manifest-path engine/Cargo.toml --release --target "$target"
    mkdir -p "app/src/main/jniLibs/$abi"
    cp "engine/target/$target/release/libbluesic.so" "app/src/main/jniLibs/$abi/"
}
compile_engine aarch64-linux-android arm64-v8a aarch64-linux-android
compile_engine armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi
compile_engine x86_64-linux-android x86_64 x86_64-linux-android

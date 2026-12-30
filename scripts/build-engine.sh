#!/usr/bin/env bash
# Builds the tinyasr JNI library for the phone: app/src/main/jniLibs/arm64-v8a/libkoebako.so
set -euo pipefail
cd "$(dirname "$0")/../engine"
: "${ANDROID_NDK_HOME:=/opt/data/.local/android/sdk/ndk/android-ndk-r27c}"
export ANDROID_NDK_HOME
cargo ndk -t arm64-v8a -P 26 -o ../app/src/main/jniLibs build --release

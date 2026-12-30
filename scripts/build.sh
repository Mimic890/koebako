#!/usr/bin/env bash
# Full build: engine (.so) + debug APK.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-/opt/data/.local/android/sdk}"
export JAVA_HOME="${JAVA_HOME:-/opt/data/.local/android/jdk}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
scripts/fetch-models.sh
scripts/build-engine.sh
./gradlew assembleDebug
ls -la app/build/outputs/apk/debug/app-debug.apk

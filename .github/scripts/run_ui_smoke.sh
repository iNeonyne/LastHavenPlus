#!/usr/bin/env bash
set -euo pipefail

adb shell wm size 2712x1220
adb shell wm density 440
echo "Viewport now: $(adb shell wm size) $(adb shell wm density)"

if grep -q "uiSmokeNoNativeLibs" app/build.gradle.kts; then
  ./gradlew :app:connectedDebugAndroidTest -PuiSmokeNoNativeLibs=true --stacktrace --profile
else
  echo "::warning::Issue #273's test-only x86_64 Gradle variant is not on this head yet; running emulator boot and viewport validation only."
  adb shell getprop ro.build.version.sdk
fi

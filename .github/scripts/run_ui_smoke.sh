#!/usr/bin/env bash
set -euo pipefail

adb shell wm size 2712x1220
adb shell wm density 440
echo "Viewport now: $(adb shell wm size) $(adb shell wm density)"

if grep -q "uiSmokeNoNativeLibs" app/build.gradle.kts; then
  if [ -f "$RUNNER_TEMP/smoke-build.pid" ]; then
    pid="$(cat "$RUNNER_TEMP/smoke-build.pid")"
    echo "Waiting for pre-started androidTest build (pid $pid)..."
    while [ ! -f "$RUNNER_TEMP/smoke-build-status" ]; do
      if ! kill -0 "$pid" 2>/dev/null; then
        echo "::error::Background androidTest build process (pid $pid) exited without writing a status file."
        tail -40 "$RUNNER_TEMP/smoke-build.log" || true
        exit 1
      fi
      sleep 5
    done
    status="$(cat "$RUNNER_TEMP/smoke-build-status")"
    if [ "$status" != "0" ]; then
      echo "::error::Background androidTest build failed with status $status."
      echo "Relevant compiler/build diagnostics:"
      grep -n -E '(^e: |error:|Exception|OutOfMemory|FAILURE:|What went wrong)' "$RUNNER_TEMP/smoke-build.log" | tail -80 || true
      echo "Background Gradle build log (last 160 lines):"
      tail -160 "$RUNNER_TEMP/smoke-build.log" || true
      mkdir -p app/build/reports/androidTests
      cp "$RUNNER_TEMP/smoke-build.log" app/build/reports/androidTests/smoke-build.log || true
      exit 1
    fi
    echo "Background androidTest build finished successfully; APKs should be up to date."
  fi
  ./gradlew :app:connectedDebugAndroidTest -PuiSmokeNoNativeLibs=true --stacktrace --profile
else
  echo "::warning::Issue #273's test-only x86_64 Gradle variant is not on this head yet; running emulator boot and viewport validation only."
  adb shell getprop ro.build.version.sdk
fi

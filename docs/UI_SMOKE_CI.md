# Android UI smoke CI (emulator)

What the `Android UI smoke (Poco X6 Pro landscape profile)` job in
[`.github/workflows/android.yml`](../.github/workflows/android.yml) validates on every pull request
that touches buildable sources. This documents the CI infrastructure from issue #272; the
instrumentation test cases themselves belong to issue #273.

## What the job does

1. Boots a headless **x86_64 API 35 (Android 15, google_apis)** emulator on the GitHub runner, with
   KVM acceleration when available (`/dev/kvm` permissions are fixed up by the job; software TCG
   emulation is enabled as a fallback via `ANDROID_I_WANT_MY_TCG`).
2. Applies a **logical display profile** imitating the POCO X6 Pro in landscape:
   `wm size 2712x1220`, `wm density 440`. This is a viewport configuration, **not** POCO hardware
   emulation — no Xiaomi firmware, GPU, touch controller or device-specific behavior is involved.
3. Runs the instrumentation suite through `:app:connectedDebugAndroidTest
   -PuiSmokeNoNativeLibs=true`, the test-only x86_64 variant owned by #273. The debug variant of
   the production app is ARM64-only and cannot install on an x86_64 emulator; the test-only
   variant omits native libraries so the launcher's Compose surfaces can be exercised.
4. Uploads instrumentation reports as artifacts even when tests fail.

## What the emulator does validate

- Real Compose composition, layout, and semantics trees at the configured landscape viewport,
  including the launcher's window-width breakpoints and responsive navigation rail.
- Real dialog, overflow-menu, toggle and content-description behavior (the accessibility surface).
- Real Android framework resource resolution and text rendering on API 35.

## What the emulator does NOT validate

- **No physical-device behavior.** This project performs no physical-device testing; a green smoke
  run says nothing about a physical POCO X6 Pro or any other handset.
- **No ARM64 rendering or performance.** The emulator is x86_64 with SwiftShader software GL; the
  production APK remains ARM64-only (`arm64-v8a`) and is unchanged by this job.
- **No game or GeckoView gameplay validation.** The test-only variant omits GeckoView native
  libraries; the game session, browser runtime and addon runtime behavior are out of scope.
- **No real display hardware properties** (brightness, touch latency, refresh rate, DPI quirks).

## Guarded wiring for #273

Until #273's test-only Gradle variant lands on a branch, the job validates emulator boot plus the
viewport configuration and emits a warning instead of invoking a target that cannot install. Once
`uiSmokeNoNativeLibs` exists in `app/build.gradle.kts`, the same job automatically runs the
instrumentation suite with no further workflow change.

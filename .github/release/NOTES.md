# LastHavenPlus v2.7.0 — Addon runtime reliability

This release strengthens the addon worker resource bridge, improves local startup diagnostics and expands automated Android UI verification.

## Addon runtime improvements

- **Aggregate worker backpressure:** Coordinate addon file-request admission across intercepted pthread workers, with bounded queuing and pressure accounting.
- **Shared addon masks:** Reuse one immutable mask buffer across workers when SharedArrayBuffer is available; retain the validated per-worker transfer fallback.
- **Binary worker transfers:** Send worker-file response bodies as transferable ArrayBuffers rather than Base64 strings.
- **Safer worker cleanup:** Close message ports and release worker resources, timers and Blob URLs across construction, boot-transfer and teardown failures.

## Diagnostics and UI verification

- Add privacy-bounded startup diagnostics for game and addon-bridge startup, including useful timing/correlation context in local logs and redacted exports.
- Add Compose instrumentation smoke tests for launcher navigation, settings and dialogs at the landscape emulator viewport.
- Run lightweight PR checks and Android UI smoke concurrently with the Android build.

## Release and compatibility

- Android 10 (API 29) or newer.
- ARM64 devices only (`arm64-v8a`).
- Mozilla GeckoView 161.
- Existing application ID and established release-signing identity are preserved.
- Production APKs remain ARM64-only. The x86_64 emulator variant is test-only and omits production native libraries.

## Validation and limitations

- The beta candidate passed its signed ARM64 build, unit tests, lint/format checks and release signing/ABI verification on commit `93396ca3b202dd4cbfd27e895a36cd1cb436dd40`.
- Independent unsigned APK reproducibility passed on the same commit.
- PR CI includes Android emulator UI smoke coverage; this is a logical landscape viewport, not physical-device testing.
- Synthetic worker tests do not establish actual in-game Lua initialization, addon compatibility or high-concurrency behavior on physical devices.
- CI does not claim physical-device gameplay or real update-installation verification.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [the addon security trust model](https://github.com/iNeonyne/LastHavenPlus/blob/main/docs/ADDON_SECURITY.md).
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.

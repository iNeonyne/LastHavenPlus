# LastHavenPlus v2.8.0 — Settings, session reliability and diagnostics

This release delivers the redesigned launcher Settings experience and strengthens GeckoView session recovery, while adding connectivity and worker diagnostics.

## Settings and launcher experience

- Introduce a searchable six-section Settings centre with responsive right-side navigation.
- Add selectable launcher themes and accent options, plus persisted appearance, performance, storage and gaming preferences.
- Apply selected themes and haptic preferences across launcher-owned screens.
- Confirm game-server changes and imported-addon enablement.
- Move Addon Manager under Settings and preserve the active game session when returning from it.

## GeckoView session reliability

- Correlate navigation attempts and callbacks to prevent stale events from changing current session state.
- Bound navigation and bridge-preparation waits and handle safe first-party redirects.
- Recover from GeckoView content-process termination with bounded session recreation and ignore late callbacks from previous session generations.
- Keep requested navigation URLs out of crash diagnostics.

## Diagnostics

- Add a user-triggered connection check.
- Add debug-build-only, read-only worker lifecycle and resource-pressure diagnostics.

## Release and compatibility

- Android 10 (API 29) or newer.
- ARM64 devices only (`arm64-v8a`).
- Mozilla GeckoView 161.
- Existing application ID and established release-signing identity are preserved.
- Production APKs remain ARM64-only; the x86_64 emulator variant is test-only.

## Validation and limitations

- The release candidate is subject to the full stable-branch pull-request validation and signed ARM64 release pipeline.
- Emulator UI smoke is a logical landscape viewport, not physical-device testing or ARM64 rendering/performance validation.
- CI does not establish physical-device gameplay, GeckoView session behavior under real game conditions, actual in-game Lua initialization, addon compatibility or real update installation.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [the addon security trust model](https://github.com/iNeonyne/LastHavenPlus/blob/main/docs/ADDON_SECURITY.md).

# LastHavenPlus v2.6.0 — Addon runtime and updater reliability

This release brings the complete beta development line to stable, with further GeckoView addon-runtime integration, a compact landscape UI, stronger session lifecycle handling and updater/release hardening.

## New features

- **Addon runtime integration:** Validate addon TOC load entries and expose supported addon resources through the game's manifest and WebVFS request paths.
- **Page and worker resource delivery:** Support bounded fetch() and XHR interception, including revision-bound worker reads and compatibility with the game's pthread worker contract.
- **Safer addon bridge:** Add startup handshake and reconnect recovery, bounded native messages, safe addon folder/path validation, and clearer runtime availability diagnostics.
- **Landscape UI:** Redesign launcher and settings surfaces for compact wide layouts.
- **Diagnostics and usage:** Improve network/storage usage visibility, move diagnostics log I/O off the Compose main thread, and redact URL user-info and standalone bearer credentials.
- **Game session reliability:** Ignore callbacks from replaced GeckoView sessions and improve explicit reload completion behavior.

## Updater and release reliability

- Add storage preflight and clearer actionable low-storage feedback.
- Improve installer handoff recovery and safe cleanup of obsolete verified APKs.
- Harden update-manifest diagnostics and verify full APK downloads while streaming.
- Publish exactly one version-qualified ARM64 APK; the update manifest references that same asset.
- Existing v2.5.0 updater clients that require the historical fixed filename must install this transition release manually once; subsequent updates use the versioned manifest lookup.
- Keep the full signed APK mandatory; differential updates remain optional and fall back to the full APK if patch validation or generation fails.

## Compatibility

- Android 10 (API 29) or newer.
- ARM64 devices only (arm64-v8a).
- Mozilla GeckoView 161.
- Existing application ID com.neonyne.lasthavenlauncher and established release-signing identity are preserved.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.

## Known limitations

- Addon resource bridge tests validate supported page/worker request paths, but actual in-game Lua initialization and addon functionality have not been verified on a physical ARM64 device.
- No physical-device gameplay, rendering, accessibility or real update-installation test is claimed by CI alone.
- Addon code runs with the capabilities of its game-page context; importing and enabling third-party addons is a trust decision. See [ADDON_SECURITY.md](https://github.com/iNeonyne/LastHavenPlus/blob/main/docs/ADDON_SECURITY.md).

# LastHavenPlus v2.9.1 — Addon reliability and diagnostics

This maintenance release hardens addon import and archive validation, improves diagnostic reliability and privacy, and makes the Android Back menu entry point easier to discover.

## Addon reliability and safety
- Stage addon replacement imports before the final library transaction so library reads are not blocked while replacement confirmation is pending.
- Reject DEL and C1 control characters in addon archive paths, keeping native and page-side path validation consistent.

## Diagnostics
- Serialize diagnostic writes, reads, clears and exports on a dedicated writer thread.
- Require confirmation before clearing local diagnostic logs.
- Record the pinned GeckoView runtime version at startup.
- Include bounded, sanitized JavaScript error stack frames using only allowlisted script basenames and line/column numbers. Exception messages, function names, full paths and URLs are not recorded.

## Gameplay usability and verification
- Add a dismissible Android Back hint that teaches users how to open the launcher menu without adding persistent gameplay chrome.
- Expand regression coverage for addon import concurrency, archive-path validation, diagnostic ordering/redaction, page-error parsing and Back-hint behavior.

## Release and compatibility
- Android 10 (API 29) or newer.
- ARM64 devices only (`arm64-v8a`).
- Mozilla GeckoView 161.
- Existing application ID and established release-signing identity are preserved.
- Production APKs remain ARM64-only; x86_64 is test-only.

## Validation and limitations
- The release is subject to the full stable-branch PR validation and signed ARM64 release pipeline.
- Emulator UI smoke is a logical landscape viewport, not physical-device testing or ARM64 rendering/performance validation.
- CI does not establish physical-device gameplay, actual in-game Lua initialization, addon compatibility or real update installation.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [the addon security trust model](https://github.com/iNeonyne/LastHavenPlus/blob/main/docs/ADDON_SECURITY.md).

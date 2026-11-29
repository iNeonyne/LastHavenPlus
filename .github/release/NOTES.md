# LastHavenPlus v2.9.0 — Immersive launcher, navigation and settings backup

This release makes the launcher window policy consistent, improves navigation failure handling, polishes Settings and diagnostics, and adds portable backups for allowlisted launcher preferences.

## Launcher experience
- Apply immersive landscape mode as an app-wide invariant, including before the first Compose frame.
- Polish Settings navigation and live diagnostics surfaces.
- Add versioned export and import of allowlisted launcher preferences, with validation and confirmation before applying a backup.
- Exclude credentials, cookies, game data and addon contents from settings backups.

## Navigation and session reliability
- Allow GeckoView and Android to handle supported navigation destinations without application-level scheme, host, port or destination filtering.
- Fail wedged navigation attempts when page loads report errors.
- Pass explicit validated return destinations when opening Diagnostics.
- Preserve session correlation so stale callbacks cannot overwrite the current game-session state.

## Localization and verification
- Audit locale resource coverage and right-to-left layouts. Existing translated overlays remain partial and fall back to English for untranslated strings.
- Expand cold-launch immersive-window regression coverage and retain the test-only landscape emulator profile.

## Release and compatibility
- Android 10 (API 29) or newer.
- ARM64 devices only (`arm64-v8a`).
- Mozilla GeckoView 161.
- Existing application ID and established release-signing identity are preserved.
- Production APKs remain ARM64-only; x86_64 is test-only.
- HTTP cleartext traffic is enabled; HTTP connections are unencrypted. GeckoView and Android determine which navigation destinations and schemes they support.

## Validation and limitations
- The release is subject to the full stable-branch PR validation and signed ARM64 release pipeline.
- Emulator UI smoke is a logical landscape viewport, not physical-device testing or ARM64 rendering/performance validation.
- CI does not establish physical-device gameplay, actual in-game Lua initialization, addon compatibility or real update installation.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [the addon security trust model](https://github.com/iNeonyne/LastHavenPlus/blob/main/docs/ADDON_SECURITY.md).

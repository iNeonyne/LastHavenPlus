## v2.9.1 — 2026-11-30

### Addon reliability and safety
- Stage addon replacements before the final library transaction, allowing library reads to continue while the user confirms a replacement.
- Reject DEL and C1 control characters in addon archive paths, matching the page-side bridge validators and preventing runtime bundle validation mismatches.

### Diagnostics
- Serialize diagnostic writes, reads, clears and exports on a dedicated writer thread so disk I/O does not block the UI thread.
- Require explicit confirmation before clearing local diagnostic logs.
- Record the pinned GeckoView runtime version at startup.
- Relay uncaught page JavaScript errors as a bounded error kind and sanitized script basename/line/column frames; exception messages, function names, full paths and URLs are discarded.

### Gameplay usability and verification
- Add a dismissible Android Back discovery hint for opening the launcher menu without adding persistent gameplay chrome.
- Expand regression coverage for addon import concurrency, archive-path parity, diagnostic ordering and redaction, page-error parsing, and Back-hint behavior.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (`arm64-v8a`) and Mozilla GeckoView 161.
- Preserve application ID `com.neonyne.lasthavenlauncher` and the established release-signing identity.
- Emulator UI smoke is a logical landscape viewport, not physical-device or ARM64 hardware testing.
- CI does not establish physical-device gameplay, actual in-game Lua initialization, addon compatibility or real update installation.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [ADDON_SECURITY.md](docs/ADDON_SECURITY.md).

## v2.9.0 — 2026-11-30

### Launcher experience
- Apply an app-wide immersive landscape window policy consistently, including before the first Compose frame.
- Polish Settings navigation and live diagnostics surfaces.
- Add versioned export and import of allowlisted launcher preferences, with validation and confirmation; backups exclude credentials, cookies, game data and addon contents.

### Navigation and session reliability
- Allow GeckoView to handle supported navigation destinations without application-level scheme, host, port or destination filtering.
- Fail wedged navigation attempts on load errors and pass explicit validated return destinations when opening Diagnostics.
- Preserve correlation and session-state protections so stale navigation callbacks cannot overwrite the active game session.

### Localization and verification
- Audit locale resource coverage and right-to-left layouts, documenting partial translations and English fallback behavior.
- Expand cold-launch immersive-window regression coverage and maintain the test-only landscape emulator profile.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (`arm64-v8a`) and Mozilla GeckoView 161.
- Preserve application ID `com.neonyne.lasthavenlauncher` and the established release-signing identity.
- HTTP cleartext traffic is enabled; HTTP connections are unencrypted. GeckoView and Android determine which navigation destinations and schemes they support.
- Emulator UI smoke is a logical landscape viewport, not physical-device or ARM64 hardware testing.
- CI does not establish physical-device gameplay, actual in-game Lua initialization, addon compatibility or real update installation.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [ADDON_SECURITY.md](docs/ADDON_SECURITY.md).

## v2.8.0 — 2026-11-29

### Settings and launcher experience
- Replace the settings dialog with a searchable six-section Settings centre and responsive right-side navigation.
- Add selectable launcher themes and accent options, with persisted appearance, performance, storage and gaming preferences.
- Apply theme and haptic preferences consistently across launcher, game-loading and Addon Manager surfaces.
- Add confirmation for game-server changes and imported-addon enablement; place Addon Manager under Settings and return to Settings without discarding the active game session.

### GeckoView session reliability
- Correlate navigation attempts and callbacks so stale events cannot overwrite the current game-session state.
- Bound navigation and bridge-preparation waits, handle safe first-party redirects, and stop superseded navigation before server changes.
- Recover from content-process termination with bounded recreation behavior and ignore late callbacks from prior session generations.
- Keep requested navigation URLs out of crash diagnostics.

### Diagnostics and connectivity
- Add a user-triggered connection check with a dedicated results surface.
- Add debug-build-only, read-only worker diagnostics for lifecycle and resource-pressure inspection, with bounded parsing and lifecycle-aware polling.

### Release engineering and verification
- Expand Compose UI smoke coverage for Settings navigation, themes, dialogs, preferences and responsive layouts.
- Improve CI execution and reproducible-build checks; test release asset lookup by exact release ID and exercise optional differential-update fallback paths.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (`arm64-v8a`) and Mozilla GeckoView 161.
- Preserve application ID `com.neonyne.lasthavenlauncher` and the established release-signing identity.
- Emulator UI smoke uses an x86_64 test-only variant and does not establish physical-device rendering, ARM64 performance, GeckoView gameplay, addon compatibility or real update installation.
- GeckoView uses a separate browser profile; a fresh game login may be required after upgrading.
- Addon code runs with the capabilities of the game page. Only install addons from sources you trust; see [ADDON_SECURITY.md](docs/ADDON_SECURITY.md).

## v2.7.0 — 2026-11-29

### Addon runtime reliability and performance
- Add aggregate admission control across intercepted pthread workers, with bounded queuing and request-pressure accounting to prevent unbounded concurrent addon file requests.
- Share the compact addon mask buffer across workers when SharedArrayBuffer is available, while retaining a validated per-worker transfer fallback.
- Transfer worker-file responses as binary ArrayBuffers instead of Base64 strings, reducing encoding and copying overhead.
- Harden worker construction, boot-transfer and teardown failure paths so workers, message ports, timers and Blob URLs are released reliably.

### Diagnostics and Android UI verification
- Add privacy-bounded startup diagnostics for game and addon-bridge startup events, with correlation/timing context and redacted local export.
- Add Compose instrumentation smoke coverage for launcher navigation, settings and dialogs at the landscape emulator viewport.
- Preserve ARM64-only production packaging; the x86_64 emulator variant is test-only and does not include production native libraries.

### CI and release verification
- Run lightweight PR checks and Android UI smoke concurrently with the Android build.
- Make release-verification tasks compatible with Gradle configuration-cache storage and reuse.
- Retain signed ARM64 release verification, third-party notice checks, independent unsigned APK reproducibility and differential-update validation.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (`arm64-v8a`) and Mozilla GeckoView 161.
- Preserve application ID `com.neonyne.lasthavenlauncher` and the established release-signing identity.
- Worker limits and synthetic tests do not guarantee high-concurrency gameplay behavior on every device. No physical-device gameplay or real update-installation test is claimed.
- Addon code runs with the capabilities of the game page; importing and enabling third-party addons remains a trust decision. See [ADDON_SECURITY.md](docs/ADDON_SECURITY.md).
- GeckoView uses a separate browser profile; a fresh game login may be required.

## v2.6.1 — 2026-11-29

### Fixes
- Raise the intercepted pthread Worker-object ceiling to 512 while retaining on-demand creation.
- Preserve XPI compatibility and validated multi-URL worker interception.
- Show a safe GeckoView load-error category and numeric code without exposing sensitive load-error URLs or certificate details.

### Validation and limitations
- CI validates Android build, lint/format checks, unit tests, worker interception regressions and independent unsigned APK reproducibility.
- The worker ceiling is a hard interception bound, not a recommendation or guarantee of 512 simultaneous workers.
- Physical-device gameplay, high-worker-count memory behavior and real update installation are not claimed as tested by CI alone.

## v2.6.0 — 2026-11-29

### New features
- Validate addon TOC load entries and expose supported addon resources through the game's manifest and WebVFS request paths.
- Add bounded page and worker fetch()/XHR resource delivery, revision-bound worker reads and compatibility with the game's pthread worker contract.
- Improve addon bridge startup handshake and reconnect recovery, bound native messages, validate addon folder/path names, and show runtime availability diagnostics.
- Redesign launcher and settings surfaces for compact landscape layouts.
- Improve network/storage usage visibility and move diagnostics log I/O off the Compose main thread.
- Redact URL user-info and standalone bearer credentials from diagnostics.

### Updater and release reliability
- Add storage preflight and clearer low-storage feedback.
- Improve installer handoff recovery and safe cleanup of obsolete verified APKs.
- Harden update-manifest diagnostics and verify full APK downloads while streaming.
- Publish exactly one version-qualified ARM64 APK per stable release and require the update manifest to reference that single asset.
- Retire the duplicate legacy APK alias; v2.5.0 clients that require the old fixed filename must install the transition release manually once.
- Keep the full signed APK mandatory and differential updates optional, with full-APK fallback when patch generation or validation fails.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (arm64-v8a) and Mozilla GeckoView 161.
- Preserve application ID com.neonyne.lasthavenlauncher and the established release signing identity.
- Automated page/worker bridge tests do not establish actual in-game Lua initialization or addon compatibility. No physical ARM64 device testing is claimed.
- GeckoView uses a separate browser profile; a fresh game login may be required.

## v2.5.0 — 2026-11-28

### New features
- Integrate Addon Manager Phase B into the in-game overlay while preserving the active GeckoSession.
- Add a bounded GeckoView addon resource bridge with validated XHR and Worker interception for supported game resources.
- Add safer addon replacement confirmation, cancellable imports, operation progress and reload-required feedback.
- Add alternate first-party game server selection; both first-party hosts launch at `/play`.
- Upgrade the embedded browser engine to Mozilla GeckoView 161.

### Bug fixes and reliability
- Restrict game navigation to verified first-party origins and allow first-party subdomains.
- Disconnect stale addon bridge ports when the game session changes.
- Refresh addon bridge snapshots after library changes without silently restarting gameplay.
- Improve updater download progress, retry feedback, cleanup and fallback behavior.
- Improve launcher navigation and Back handling while preserving the active GeckoSession.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (`arm64-v8a`) and Mozilla GeckoView 161.
- Preserve application ID `com.neonyne.lasthavenlauncher` and the established release signing identity.
- The Addon Manager enabled state is a saved local preference, not verified runtime activation.
- Actual in-game Lua initialization and addon functionality have not been verified on a physical device. No physical ARM64 device testing is claimed for this release.
- GeckoView uses a separate browser profile; a fresh game login may be required.

# LastHavenPlus release changelog

## v2.4.0 — 2026-11-26

### New features
- Add the first phase of the native Addon Manager: user-initiated ZIP import/export, private local library storage, addon details, TOC metadata and required/optional dependency inspection.
- Improve game-menu accessibility with pane and heading semantics, a Compose keyboard/controller focus entry point, and reduced-motion-aware transitions.
- Introduce a shared icy-blue visual theme across launcher-owned screens.

### Bug fixes and reliability
- Remove the silent update-metadata request from app startup; update checks remain user-initiated.
- Protect addon-library changes with staging, transactional updates, rollback and replay-safe crash recovery.

### Small changes
- Replace the launcher artwork with an icy-blue pixel-art castle icon.
- Make typography, buttons, cards, spacing and touch targets more consistent.
- Add restrained menu transitions and haptic feedback for primary actions.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (arm64-v8a) and Mozilla GeckoView 160.
- Preserve application ID `com.neonyne.lasthavenlauncher` and the established release signing identity.
- Addon Manager Phase A stores and manages addon files only; it does not activate addons in the game. Runtime injection, XHR/Worker interception, game-resource masking and Lua initialization are not included.
- GeckoView uses a separate browser profile; a fresh game login may be required.
- No physical ARM64 device testing was performed for this release. CI does not establish gameplay, TalkBack, adaptive-icon or document-picker behavior on hardware.

## v2.3.0 — 2026-11-26

### Launcher UI and gameplay recovery
- Unify launcher-owned screens with a shared dark/gold visual system, consistent shapes and spacing, and improved touch-target sizing.
- Add restrained menu transitions and haptic feedback for explicit primary actions.
- Add explicit initial game loading, recoverable page-load failure and renderer/process recovery states.
- Preserve the existing GeckoView session and keep the game itself unchanged.

### Updater reliability
- Stream downloaded APK and patch data through checksum and size verification before accepting the staged file.
- Clean up partial downloads on failure and retain the verified full-APK fallback when differential downloads fail.
- Keep update checks and downloads user-initiated; Android's package installer remains responsible for user confirmation.

### Compatibility and known limitations
- Android 10/API 29+, ARM64-only (arm64-v8a), application ID com.neonyne.lasthavenlauncher, GeckoView 160 and the established release signing identity are preserved.
- Updater progress/speed/ETA, persistent progress presentation and install-later UX are deferred to v2.4.0.
- Physical ARM64 device verification of gameplay, rendering, haptics, profile persistence and real update installation has not been performed. Automated CI is not a substitute for device testing.
- Addon Manager issue #23 remains on hold and is not included.

## v2.1.0 — 2026-11-25

### Launcher and navigation
- Redesign the launcher Home screen with responsive compact and wide layouts.
- Add adaptive launcher icon resources.
- Remove the persistent gameplay Menu button.
- Open the game menu with Android Back; retain only Reload, Settings and Return to game.
- Replace Settings, diagnostics and update dialogs with full-screen pages.
- Keep the existing GeckoSession while navigating to launcher pages.

### Published release artifacts
- Published GitHub Release: [v2.1.0](https://github.com/iNeonyne/LastHavenPlus/releases/tag/v2.1.0), tag commit `03fcfa9652ce4e7d1034523d640a1693e6e6b9ce`.
- VersionName `2.1.0`, versionCode `2001000`.
- Signed ARM64 APK: 96,444,836 bytes; SHA-256 `f65672c8855298764b3345e58694b672c39f35971a39beccb7e4d1feb6310cab`.
- Signing certificate SHA-256 matched the established identity: `b3bbf7520e77dfc384a60b1eee6c5f205b978f9b453849e2be523f642018d263`.
- Release metadata contains one canonical APK, one update manifest and one differential patch. The update manifest SHA-256 is `acaf5435905bcf4318388f94e94654ba582e45f1091898ecec8c5027ef54ed62`; the differential patch SHA-256 is `933420bf8115c3411afabbd5916e2799af43cf88c0ec54e2cdf55c152f5b090a`.

### CI and remaining verification
- Release workflow [run #45603533787](https://github.com/iNeonyne/LastHavenPlus/actions/runs/45603533787) passed unit tests, APK signature verification, established certificate matching, ARM64-only ABI validation, differential generation and release upload/publish steps.
- The final release-asset lookup step failed with `gh: Not Found (HTTP 404)`. This is a workflow verification failure, not a reported APK-count mismatch; current GitHub release metadata independently confirms the expected three assets. Track the workflow fix under issue #31.
- Physical ARM64 verification of the new UI, session retention, gameplay and GeckoView feature matrix remains outstanding. CI does not replace device testing.

## v2.0.0 — 2026-11-25

### Browser engine and launcher
- Replace the embedded Cefrium engine with Mozilla GeckoView 160.
- Add a launcher Home screen; Play lazily creates the GeckoView session and Settings does not initialize the game.
- Add in-game Reload, Home and Return to game navigation while retaining the active GeckoSession when navigating Home.

### Updater and reliability
- Harden the manual GitHub Releases updater with per-hop HTTPS host validation and bounded redirects and response bodies.
- Validate release manifest metadata, installed patch base identity, downloaded file sizes and SHA-256 digests.
- Use unique staging files and clean up abandoned partial downloads without deleting verified APKs.
- Persist installer permission handoff state across Activity/process recreation.
- Preserve the verified full APK fallback when differential updates or diagnostic logging fail.
- Keep update checks, downloads and installation user-initiated; Android's package installer remains in control.

### Compatibility and limitations
- Keep Android 10/API 29+, ARM64-only packaging, application ID `com.neonyne.lasthavenlauncher` and the established release signing identity.
- Physical ARM64 gameplay, GeckoView profile persistence, media/fullscreen behavior and real update installation were not completed before this release. Follow-up device verification remains required.
- Addon manager replacement remains on hold and is not included.

## v1.0.0 — 2026-11-24

### Features
- Launch the existing LastHaven WotLK game in the pinned Cefrium/Chromium engine.
- Add a Settings & usage view with installed APK size, Cefrium profile storage (when available), and app cache size.
- Show app network bytes received and sent, including current-session and since-device-boot totals where Android supports them.
- Add local app, Cefrium lifecycle and updater diagnostic events with a log viewer and explicit share action.

### Updates and reliability
- Check for stable GitHub Releases and let the user choose whether to download an update.
- Offer a smaller differential update when the installed base APK matches, with a full signed APK fallback.
- Verify downloaded/reconstructed APK checksums, package identity, version and the established release signing certificate before handing off to Android's installer.
- Keep the product limited to arm64-v8a and preserve the existing application ID and signing identity.

### Privacy and storage
- Keep diagnostics and usage measurements on-device; no analytics or automatic log uploads.
- Redact common credentials and session-related values from diagnostic messages, including full Cookie/Set-Cookie headers and JSON credential fields; unit tests cover key/value, header, JSON and URL-query cases.
- Preserve the Cefrium game profile across normal launches and updates.

### Notes and limitations
- Network counters are per-app UID totals (game plus updater), not game-only measurements; Android resets them on reboot.
- Cefrium profile size is shown only when its profile directory is present and readable.
- Physical-device gameplay, GPU, audio, persistence and in-place update verification remain separate checks. Do not treat CI success as device verification.
- The local ZIP addon manager organizes packages but does not inject addons into the game.

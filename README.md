# LastHavenPlus

LastHavenPlus is a lightweight Android launcher for [Lasthavens](https://lasthavens.com/play), the browser-based Wrath of the Lich King game.

**This is not a full World of Warcraft client.** LastHavenPlus is an Android app that opens websites in an embedded browser (Mozilla GeckoView). The game, its client code and game content are provided by the Lasthavens website; LastHavenPlus does not independently implement, package or replace them.

- **Latest stable release:** [v2.8.0](https://github.com/iNeonyne/LastHavenPlus/releases/tag/v2.8.0)
- **Download:** [Latest Android release](https://github.com/iNeonyne/LastHavenPlus/releases/latest)
- **Play:** [lasthavens.com/play](https://lasthavens.com/play)

## Important disclaimer

This project is developed and maintained separately with AI assistance. Parts of its source code, documentation and tests may be AI-generated or AI-modified. AI assistance does not imply endorsement by Lasthavens or by the authors of third-party projects.

LastHavenPlus is an unofficial third-party launcher. It is not the game itself, does not operate the Lasthavens realm, and is not affiliated with or endorsed by Blizzard Entertainment.

## Compatibility

| Item | Stable v2.8.0 |
|---|---|
| Android | Android 10 (API 29) and later |
| CPU architecture | ARM64 only (arm64-v8a) |
| Browser engine | Mozilla GeckoView 161 |
| UI | Kotlin and Jetpack Compose |
| Application ID | `com.neonyne.lasthavenlauncher` |

The application ID and established release-signing identity are preserved so existing installations can receive compatible updates.

## What it does

- Opens the Lasthavens game website inside an Android app.
- Allows unrestricted navigation through GeckoView without application-level scheme, host, port or destination filtering; GeckoView and Android handle the schemes they support.
- Enables HTTP cleartext traffic. HTTP is unencrypted; JavaScript, file, data and custom schemes may execute code, expose local content or invoke platform behavior depending on platform support.
- Provides a native Android launcher shell with four-section Settings (Appearance, Addon preferences, Storage & data, and Advanced), six selectable launcher themes, custom accent presets, and launcher-only appearance, performance, storage and gaming preferences.
- Places Addon Manager under Settings while preserving the hosted game session and addon security warnings.
- Provides a single Addon System master switch; disabling it shuts down and uninstalls the bridge, reloads the current game without launcher-installed addons, and keeps addon files for later re-enabling.
- Uses an app-private GeckoView browser profile; navigation waits for GeckoView's success or failure callbacks without a fixed deadline, while addon-bridge preparation and automatic content-process recovery remain bounded.
- Provides user-initiated app update checks and Android package-installer handoff.
- Includes local addon ZIP import/export, library management and a bounded runtime resource bridge for supported game resources, with a single Settings switch that disables the whole addon system (manager hidden, runtime not initialized, no injection into the game; installed addon files are kept).
- Supports versioned export and import of allowlisted launcher preferences, with validation and confirmation before applying; backups exclude credentials, cookies, game data and addon contents.
- Provides a local diagnostic event log for app lifecycle, game navigation, GeckoView, addon-bridge and updater events, with a fixed-height live viewer, severity summary and explicit sharing. Debug builds also include read-only worker lifecycle and resource-pressure diagnostics for intercepted addon pthread workers.

The game still runs as a website. An internet connection and a Lasthavens account are required for the game. GeckoView uses its own browser profile, so a fresh game login may be required after moving from the former browser engine. Addon compatibility and in-game Lua behavior are not guaranteed; automated bridge tests do not replace testing inside the game.

## Installation and updates

Download the ARM64 APK from the [latest GitHub release](https://github.com/iNeonyne/LastHavenPlus/releases/latest). Android may ask you to allow this launcher to install updates from this source. Update checks are user-initiated, and Android's package installer controls installation.

## Credits and acknowledgements

- **Original game website:** [Lasthavens](https://lasthavens.com) and the Lasthavens team created and maintain the hosted game website. This project launches their website; it does not claim ownership of their game, website, code or assets. See the [Lasthavens terms](https://lasthavens.com/terms).
- **Addon manager:** [Jamba777/lasthavens-addon-manager](https://github.com/Jamba777/lasthavens-addon-manager), by Jamba777, an addon manager project for the Lasthavens WoTLK game, distributed under the MIT License. Its authors retain their original copyright and license.

## Licenses and third-party notices

Original LastHavenPlus material is covered by [LICENSE](LICENSE). Third-party components retain their own licenses and required notices; see [NOTICE](NOTICE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

The LastHavenPlus license does not grant rights to the Lasthavens website, game, or third-party assets.

The pull-request [Android UI smoke emulator CI](docs/UI_SMOKE_CI.md) documents what the emulator job validates and what it does not.

The [addon mask buffer sharing](docs/MASK_SHARING.md) notes document how the compact block-index mask is shared with pthread workers and its measured versus theoretical sizes.

See [diagnostic logs](docs/DIAGNOSTIC_LOGS.md) for app-log coverage, live refresh, retention and privacy behavior.

See [worker diagnostics](docs/WORKER_DIAGNOSTICS.md) for the debug-only worker snapshot fields, lifecycle semantics, privacy boundaries and known limitations.

See [GeckoView navigation recovery](docs/GECKOVIEW_NAVIGATION_RECOVERY.md) for navigation timeout, content-process recovery, correlation and privacy behavior.

See [localization and RTL guidance](docs/LOCALIZATION.md) for translated resource coverage, fallback behavior and layout validation.

See [settings backup and restore](docs/SETTINGS_BACKUP.md) for the versioned format, allowlist, validation and import behavior.

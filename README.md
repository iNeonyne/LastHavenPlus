# LastHavenPlus

LastHavenPlus is a lightweight Android launcher for [Lasthavens](https://lasthavens.com/play), the browser-based Wrath of the Lich King game.

**This is not a full World of Warcraft client.** LastHavenPlus is an Android app that opens the Lasthavens website in an embedded browser (Mozilla GeckoView). The game, its client code and game content are provided by the Lasthavens website; LastHavenPlus does not independently implement, package or replace them.

- **Latest stable release:** [v2.9.0](https://github.com/iNeonyne/LastHavenPlus/releases/tag/v2.9.0)
- **Download:** [Latest Android release](https://github.com/iNeonyne/LastHavenPlus/releases/latest)
- **Play:** [lasthavens.com/play](https://lasthavens.com/play)

## Important disclaimer

This project is developed and maintained separately with AI assistance. Parts of its source code, documentation and tests may be AI-generated or AI-modified. AI assistance does not imply endorsement by Lasthavens or by the authors of third-party projects.

LastHavenPlus is an unofficial third-party launcher. It is not the game itself, does not operate the Lasthavens realm, and is not affiliated with or endorsed by Blizzard Entertainment.

## Compatibility

| Item | Stable v2.9.0 |
|---|---|
| Android | Android 10 (API 29) and later |
| CPU architecture | ARM64 only (arm64-v8a) |
| Browser engine | Mozilla GeckoView 161 |
| UI | Kotlin and Jetpack Compose |
| Application ID | `com.neonyne.lasthavenlauncher` |

The application ID and established release-signing identity are preserved so existing installations can receive compatible updates.

## What it does

- Opens the Lasthavens game website inside an Android app.
- Provides a native Android launcher shell with searchable six-section Settings, six selectable launcher themes, custom accent presets, and launcher-only appearance, performance, storage and gaming preferences.
- Applies a consistent immersive landscape window policy across launcher screens, including cold launch.
- Supports versioned export and import of allowlisted launcher preferences, with validation and confirmation; backups exclude credentials, cookies, game data and addon contents.
- Provides a bounded local diagnostic event log for lifecycle, navigation, GeckoView, addon-bridge and updater events, with explicit sharing. Debug builds also include read-only worker lifecycle and resource-pressure diagnostics.
- Places Addon Manager under Settings while preserving the hosted game session and addon security warnings.
- Allows GeckoView navigation without application-level scheme, host, port or destination filtering; GeckoView and Android determine which destinations and schemes they support. HTTP cleartext traffic is enabled, so HTTP connections are unencrypted.
- Uses an app-private GeckoView browser profile with GeckoView success/failure callbacks without a fixed navigation deadline, with bounded addon-bridge preparation and content-process recovery.
- Provides user-initiated app update checks and Android package-installer handoff.
- Includes local addon ZIP import/export, library management and a bounded runtime resource bridge for supported game resources.
- Provides debug-build-only, read-only worker lifecycle and resource-pressure diagnostics for intercepted addon pthread workers.

The game still runs as a website. An internet connection and a Lasthavens account are required. GeckoView uses its own browser profile, so a fresh game login may be required after moving from the former browser engine. Addon compatibility and in-game Lua behavior are not guaranteed; automated bridge tests do not replace testing inside the game.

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

See [worker diagnostics](docs/WORKER_DIAGNOSTICS.md) for the debug-only diagnostics fields, lifecycle semantics, privacy boundaries and known limitations.

See [GeckoView navigation recovery](docs/GECKOVIEW_NAVIGATION_RECOVERY.md) for navigation callback, content-process recovery, correlation and privacy behavior.

See [diagnostic logs](docs/DIAGNOSTIC_LOGS.md) for local log coverage, retention and privacy behavior.

See [settings backup and restore](docs/SETTINGS_BACKUP.md) for the versioned format, allowlist, validation and import behavior.

See [localization and RTL guidance](docs/LOCALIZATION.md) for translated resource coverage, fallback behavior and layout validation.

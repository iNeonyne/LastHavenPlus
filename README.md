# LastHavenPlus

LastHavenPlus is a lightweight Android launcher for [Lasthavens](https://lasthavens.com/play), the browser-based Wrath of the Lich King game.

**This is not a full World of Warcraft client.** The app is essentially an Android app that opens the Lasthavens website in an embedded browser (Mozilla GeckoView). The game, its client code and game content are provided by the Lasthavens website; LastHavenPlus does not independently implement, package or replace them.

- **Latest release:** [v2.5.0](https://github.com/iNeonyne/LastHavenPlus/releases/tag/v2.5.0)
- **Download:** [Latest Android release](https://github.com/iNeonyne/LastHavenPlus/releases/latest)
- **Play:** [lasthavens.com/play](https://lasthavens.com/play)

## Important disclaimer

This project is developed with AI assistance. Parts of its source code, documentation and tests may be AI-generated or AI-modified. The project is maintained separately, and AI assistance does not imply endorsement by Lasthavens or by the authors of third-party projects.

LastHavenPlus is an unofficial third-party launcher. It is not the game itself, does not operate the Lasthavens realm, and is not affiliated with or endorsed by Blizzard Entertainment.

## Compatibility

| Item | Support |
|---|---|
| Android | Android 10 (API 29) and later |
| CPU architecture | ARM64 only (arm64-v8a) |
| Embedded browser | Mozilla GeckoView |
| UI | Kotlin and Jetpack Compose |
| Application ID | `com.neonyne.lasthavenlauncher` |

## What it does

- Opens the Lasthavens game website inside an Android app.
- Provides a native Android launcher shell and app settings.
- Uses an app-private GeckoView browser profile.
- Includes user-initiated app update checks and Android package-installer handoff.
- Includes local addon-management functionality.

The game still comes from the website. An internet connection and a Lasthavens account are required. A fresh login may be needed after browser-engine or app-profile changes.

## Installation

Download the ARM64 APK from the [latest GitHub release](https://github.com/iNeonyne/LastHavenPlus/releases/latest). Android may ask you to allow this app to install updates from this source. Updates are user-initiated and installation is confirmed through Android's package installer.

## Credits and acknowledgements

- **Original game website and browser game:** [Lasthavens](https://lasthavens.com) and the Lasthavens team. This project launches their website; it does not claim ownership of their game, website, code or assets. See the [Lasthavens terms](https://lasthavens.com/terms).
- **Addon manager:** [Jamba777/lasthavens-addon-manager](https://github.com/Jamba777/lasthavens-addon-manager), by **Jamba777**, distributed under the MIT License. See the [original repository and license](https://github.com/Jamba777/lasthavens-addon-manager).

## Licenses and third-party notices

Original LastHavenPlus code and documentation are covered by this repository's [LICENSE](LICENSE). Third-party components retain their own licenses and notices; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [NOTICE](NOTICE). This repository's license does not grant rights to the Lasthavens website, game or third-party assets.

The pull-request [Android UI smoke emulator CI](docs/UI_SMOKE_CI.md) documents what the emulator job validates and what it does not.

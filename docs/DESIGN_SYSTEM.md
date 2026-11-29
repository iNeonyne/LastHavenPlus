# Launcher design system — issue #107 (v2.4.0)

Launcher-owned Compose surfaces and app-window presentation. LastHavenPlus is landscape-only and permanently immersive across every app surface: Home, Game, the game menu, Settings, Diagnostics, Update and Addon Manager. Status and navigation bars are hidden app-wide; transient system-bar reveals use the shared ink color and are hidden again on focus regain, Activity resume or focused inset visibility changes. Gameplay alone may enable the keep-screen-awake flag through its persisted preference. This system does not alter the hosted game, GeckoView page content or game behavior.

## Palette

The launcher now supports six selectable palettes. Arctic Blue remains the default and preserves the original deep-navy / icy-blue identity; the other palettes add distinct fantasy atmospheres. All palettes apply only to launcher-owned Compose surfaces, never to the hosted game website.
The launcher UI keeps its icy-blue accent family (deep navy + frost highlights). The launcher icon is a separate brand mark: a metallic-gold L+ over a detailed blue-black dragon with electric icy-blue highlights. The owner selected this dragon-and-gold direction on 2026-11-29, superseding the earlier pixel-art castle icon concept.

### Arctic Blue (default dark palette)

| Token | Value | Used for |
|---|---|---|
| `ink` | `#080D18` | Page background, status/navigation bar color |
| `gradientTop` / `gradientBottom` | `#17263A` / `#05080F` | Home vertical gradient |
| `panel` | `#121D2D` | Cards, menu surface |
| `panelBright` | `#26364B` | Attention cards (update badge) |
| `panelOverlay` | `#F2121D2D` | Back-overlay menu panel |
| `logSurface` | `#080B12` | Diagnostics log body |
| `scrim` | `#58000000` (34.5% alpha) | Behind the Back overlay |
| `frost` | `#9BDCF5` | Accent: section titles, eyebrows, labels, progress, primary buttons |
| `frostOnColor` | `#0A1621` | Text on `frost` fills |
| `textPrimary` | `#FFFFFF` | Headings and emphasized values |
| `textBody` | `#D7E0EC` | Log body text |
| `textSecondary` | `#AAB7C9` | Supporting copy |
| `error` | `#ED8796` | M3 error role (unused by screens so far) |

### Selectable themes and Silver Frost

`LauncherTheme.kt` defines the persisted theme palettes: Arctic Blue (default), Royal Gold, Arcane Purple, Emerald Forest, Dragonfire, and Silver Frost. Silver Frost is the light palette and is applied to the same launcher screens as the dark palettes. The selected theme and accent preset are stored in the existing Activity SharedPreferences store.

The Appearance section previews each palette by applying it immediately. Accent presets can be selected independently of the theme; the “Theme default” option restores that palette's own accent. The palette is provided through `LocalLauncherPalette` and the matching Material 3 `ColorScheme`, so home, game status overlays, settings, diagnostics, updates, the game menu and Addon Manager share the active launcher theme.

| Token | Value | Pairing |
|---|---|---|
| background | `#F4F8FC` | onBackground `#10202F` (15.5:1) |
| surface | `#E7F0F7` | onSurface `#10202F` |
| surfaceVariant | `#D8E7F2` | onSurfaceVariant `#52687C` (5.0–5.4:1) |
| primary | `frostDeep #0A5E84` | onPrimary `#FFFFFF` (7.1:1) |
| home gradient | `#E2EEF7 → #F4F8FC → #FFFFFF` | frost accents swap to `frostDeep` |
| error | `#B3261E` | M3 default |

`primaryButtonColors()` resolves from `MaterialTheme.colorScheme`, so the same component token serves both variants; under the app's fixed dark scheme it produces exactly the previous frost/frostOnColor pairing.

## Contrast guarantees (unit-tested in `DesignTokensTest`)

WCAG relative-luminance ratios computed by the shared `contrastRatio()` helper:

| Pair | Ratio | Requirement |
|---|---:|---|
| `textPrimary` on `panel` | 16.9 | ≥ 4.5 |
| `textSecondary` on `panel` | 8.3 | ≥ 4.5 |
| `textSecondary` on `ink` | 9.6 | ≥ 4.5 |
| `textBody` on `logSurface` | 14.8 | ≥ 4.5 |
| `frost` on `panel` | 11.3 | ≥ 8.0 |
| `frost` on `ink` | 12.9 | ≥ 8.0 |
| `frost` on `panelBright` | 8.2 | ≥ 7.0 |
| `frostOnColor` on `frost` | 12.1 | ≥ 8.0 |
| `frostDeep` on light background `#F4F8FC` | 6.7 | ≥ 4.5 |
| `frostDeep` on light surface `#E7F0F7` | 6.2 | ≥ 4.5 |
| `#FFFFFF` on `frostDeep` | 7.1 | ≥ 4.5 |

The utility pairs are unit-tested in `DesignTokensTest`; the light-scheme rows too. Section headings added in this pass use the `titleSmall` role (frost on panel, 11.3:1 at any font scale); `labelSmall` remains the page-eyebrow role only (`LASTHAVENPLUS`, `GAME MENU`).

## Tokens beyond color

- **Spacing:** `spaceSmall` 8, `spaceMedium` 12, `spaceLarge` 16, `spaceSection` 18, `spaceScreen` 28; `minTouchTarget` 48 dp.
- **Shapes (M3 role map):** extraSmall 8, small = `cornerButton` 14, medium = `cornerCard` 16, large = `cornerDialog` 24, extraLarge = `cornerBadge` 32. Cards use `MaterialTheme.shapes.medium`; the primary dialog/overlay uses `cornerDialog`.
- **Typography:** `DesignTokens.typography()` derives from the M3 defaults — `headlineSmall`/`titleLarge` SemiBold, `labelSmall` SemiBold with 1.5 sp tracking. `labelSmall` is the page-eyebrow role only (`LASTHAVENPLUS`, `GAME MENU`); section headings use the `titleSmall` role.
- **Component tokens:** `DesignTokens.primaryButtonColors()` is the single source for primary-action button colors; every screen uses it.

## Application surface

- **Back overlay** (`GameMenuScreen`): `panelOverlay` panel over `scrim`, `labelSmall` frost eyebrow, primary button on Reload.
- **Game states** (`GameScreen`): frost progress and Retry/Restore primary buttons.
- **Home** (`HomeScreen`): gradient, brand block (`PLUS` in frost), card and badge shapes unified to `shapes.medium`, haptic on Play only.
- **Settings** (`SettingsDialogs`): four destinations — Appearance, Addon preferences, Storage & data, and Advanced settings. Content stays on the left; the right rail keeps its title, Search field and Back action pinned while only the category/results list scrolls. Performance and Gaming mode are grouped as sections inside Advanced so they no longer occupy one-option navigation destinations. Theme and accent selections, reduce motion, haptics, addon activation confirmation, keep-screen-awake, and selected category are persisted in Activity SharedPreferences. The server is a two-option dropdown limited to the approved game endpoints and requires confirmation before reloading the session. Storage reports app cache and addon directory sizes separately; cache clearing is confirmed and restricted to `cacheDir`. Performance reports launcher JVM heap only, not GeckoView native memory or FPS. Navigation/page backgrounds add a restrained accent hatch texture; panels and section cards use thin accent outlines and subtle elevation.
- **Addon Manager** (`AddonManagerHost`): opened from Settings → Addon preferences as a separate page. Back returns to Addon preferences; the current GeckoSession remains alive. The Game Menu no longer exposes Addon Manager.
- **Diagnostics / Update** (`SettingsDialogs`): shared `SettingsPageFrame` and outlined `PageSection`; surfaces consume the active launcher palette. The app log is displayed in a fixed-height 240dp independently scrollable panel and refreshes every three seconds while Diagnostics is visible and the Activity is started. A compact summary reports entry, warning and error counts.

## Verification checklist

Repeatable, tooling-based checks shipped in this change:

- **Contrast (automated):** `DesignTokensTest` asserts palette anchors and every ratio in the table above, including the light-scheme rows.
- **Theme variants (Compose previews):** `DesignPreviews.kt` renders the same token showcase under `Theme dark`, `Theme light`, and `System dark/light` (via `uiMode` + `isSystemInDarkTheme()`); the system previews are 360×640 dp.
- **Breakpoints (Compose previews):** `GameMenuNarrowPreview` (360×640 dp, below `WIDE_HOME_MIN_WIDTH_DP`) and `GameMenuWidePreview` (1040×620 dp, above it, matching `LARGE_SETTINGS_MIN_WIDTH_DP`-class windows) exercise the shared overlay composition at both layout regimes. Home/settings page behavior is governed by the pre-existing `LauncherLayoutPolicy` (700/900/420 dp breakpoints), which is unchanged here and covered by its own unit tests on beta; this PR does not newly validate those behaviors, only inherits them.
- **Font scaling:** headings use M3 scale roles (`titleSmall`/`headlineSmall`), so enlarged font-scale rendering must still be checked in tooling or on device; token colors meet ≥8:1 contrast regardless of size.

## Verification and limits

- `DesignTokensTest`, `LauncherThemeTest`, `SettingsPreferencePolicyTest`, `LauncherStringsResourceTest`, `LauncherNavigationPolicyTest`, `AddonManagerIntegrationTest`, and `LauncherUiSmokeTest` cover palette contrast, six theme choices, accent fallback, persisted preferences, right-side navigation, search, server confirmation, Addon Manager return navigation, and addon confirmation. They run in the exact-head unsigned PR validation along with `lintDebug spotlessCheck assembleRelease testDebugUnitTest`.
- Compose previews and emulator smoke tests are tooling artifacts; they do not prove physical ARM64 rendering, haptic hardware behavior, or real-mask icon legibility, and no physical-device testing has been performed. Silver Frost exercises the light palette in launcher Compose screens; the light variant remains token+preview only for the fixed dark token constants, with persistence/control deferred to #6. The hosted game website remains unchanged.
- The launcher icon artwork is the gold L+ over a dark dragon emblem in `app/src/main/res/drawable-nodpi/lasthavenplus_icon.webp` (issue #133; mask/physical signoff tracked with `agent:owner`). Adaptive square and round resources share the same safely inset transparent foreground and navy background. Keep the gold icon treatment distinct from the frost-blue Compose UI palette.

# Settings redesign — 2026-11-29

## Intent
Replace the small Settings & usage menu with a searchable four-section settings centre. Keep the existing Kotlin/Jetpack Compose architecture, place the category rail on the right, pin its title/search/back controls, and use the short title “Settings”. Group low-frequency, single-option pages under Advanced. Apply selectable visual themes to launcher-owned Compose surfaces only.

## Goals
- Keep the main content on the left and the navigation rail/search on the right.
- Provide Appearance, Addon preferences, Storage & data, and Advanced settings; group Performance and Gaming mode inside Advanced.
- Offer Arctic Blue (default), Royal Gold, Arcane Purple, Emerald Forest, Dragonfire, and Silver Frost themes, plus selectable accent presets.
- Persist theme, accent, haptic, reduce-motion, addon-confirmation, keep-awake and selected-category preferences in the existing Activity SharedPreferences store.
- Search settings by label and useful keywords, navigating to the owning category.
- Replace server buttons with a dropdown containing only the two approved endpoints; require confirmation before reloading the active game session.
- Move Addon Manager into Addon preferences as a separate page; Back returns to Addon preferences.
- Preserve the current GeckoSession and addon functionality while moving between launcher screens.
- Make new controls functional, accessible, and covered by unit/resource/UI tests.

## Non-goals and hard boundaries
- Never modify, inject into, restyle or otherwise control the hosted game website UI.
- Do not expose unsupported GeckoView/GPU tuning switches or claim the launcher can measure game FPS.
- Do not clear, copy, migrate, overwrite or export GeckoView profile data, cookies, LocalStorage, IndexedDB or game data.
- Do not add a preferences library, analytics, tracking or automatic telemetry.
- Imported addons remain disabled by default; enabling an addon remains an explicit trust decision.

## Information architecture and behavior
- Appearance: six selectable themes with immediate preview, accent presets, Reduce motion and haptic feedback.
- Performance: refreshable launcher JVM heap snapshot and GeckoView engine information with precise labels; no FPS claims.
- Addon preferences: persisted confirmation-before-enable (default on) and a Manage addons action.
- Addon Manager: separate full-page screen; preserve import/export/remove/dependency workflows, session continuity, and reload-required notice; Back returns to Addon preferences.
- Storage & data: app cache and addon library sizes, confirmed app-cache-only clearing, and existing network usage counters.
- Gaming mode: persisted keep-screen-awake preference (default on), applied only while gameplay is active.
- Advanced settings: validated server dropdown, update checks/details and diagnostics.
- Search: searchable labels and keywords for all settings; selecting a result opens its category.
- Right navigation: retain the right-side rail and accessible selected semantics across supported widths. Keep the Settings title, Search field and Back action fixed; only categories or search results may scroll.
- Visual depth: use subtle theme-accent texture, fine panel outlines and restrained elevation without reducing contrast.
- Diagnostics: show recent app lifecycle, GeckoView/game navigation, addon bridge and updater events in a fixed-height independently scrollable panel. Refresh every three seconds only while the screen is visible and the Activity is started; show entry/warning/error counts. Keep local-only storage, redaction, bounded retention and explicit user sharing.

## Theme architecture
- Theme palettes are launcher-only and flow through `LocalLauncherPalette` and Material 3 `ColorScheme`.
- Arctic Blue is the default; Silver Frost is the light palette.
- Accent presets can override the palette's default accent while preserving the selected background/surface palette.
- Theme and accent IDs are validated when loaded from preferences; invalid values fall back safely.

## Constraints and compatibility
- Preserve the ARM64-only release target, application ID, GeckoView profile, addon storage, existing SharedPreferences keys and established signing identity.
- Use default Android string resources for all new UI copy.
- Follow existing Compose tokens, 48dp touch-target guidance, and lifecycle-safe background I/O.
- Never clear addon data, GeckoView profile data or user game data when clearing app cache.

## Verification
- Unit tests cover theme choices/fallbacks, preference defaults, keep-awake and addon-confirmation policy, and navigation return paths.
- UI/resource tests cover four grouped categories, pinned navigation controls, right-side navigation, search, server dropdown confirmation, theme/accent selection, and Addon Manager navigation. Log tests verify severity summaries and live-view behavior.
- Run formatting, lint, unit tests, release assembly and the repository's Android UI smoke workflow through exact-head PR CI.

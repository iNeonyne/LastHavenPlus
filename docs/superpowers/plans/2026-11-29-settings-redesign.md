# Settings redesign implementation plan — 2026-11-29

Spec: [2026-11-29-settings-redesign-design.md](../specs/2026-11-29-settings-redesign-design.md)

## Task 1 — Reconcile existing implementation
- Preserve the six-section right-side settings layout and useful preference/storage/performance work from PR #320.
- Correct the formatting failure and duplicate-label UI smoke assertion from PR #320.
- Carry the work onto a dedicated branch and supersede the incomplete PR only after the replacement PR is opened.

## Task 2 — Theme system
- Add the six launcher palettes and shared CompositionLocal / Material 3 theme.
- Persist and validate theme and accent IDs.
- Apply palette tokens consistently to Home, game status surfaces, Game Menu, Settings, Diagnostics, Update and Addon Manager.
- Add unit coverage for theme choices and safe fallbacks.

## Task 3 — Search, preferences and server selection
- Add searchable settings labels/keywords in the right navigation rail.
- Persist haptic feedback and apply it to the existing Play action only.
- Keep Reduce motion, addon activation confirmation and keep-screen-awake preferences.
- Replace server buttons with a two-option dropdown and confirmation before reloading; validate only the existing approved endpoints.

## Task 4 — Addon Manager relocation
- Remove Addon Manager from Game Menu.
- Add Manage addons under Addon preferences.
- Open the existing Addon Manager as a separate screen and return to the same Settings category.
- Preserve the live GeckoSession, addon repository behavior, security notices and reload-required state.
- Add navigation and integration regression tests.

## Task 5 — Documentation and validation
- Update README and docs/DESIGN_SYSTEM.md; keep the spec and plan aligned with actual behavior.
- Extend theme, preference, navigation, string-resource and Compose UI tests.
- Run spotlessCheck, lintDebug, testDebugUnitTest, assembleRelease and connected UI smoke in CI.
- Review the complete diff, fix all findings, and verify checks against the exact final PR head.

## Task 6 — PR handoff
- Open a separate PR targeting beta with the issue/PR relationship, changed files, exact head SHA, test results and limitations.
- Close PR #320 as superseded only after the replacement PR is open and its useful changes are preserved.
- Do not merge; Chaty owns final review and integration after exact-head CI passes.


## Follow-up pass — live diagnostics and settings polish
- Group Performance and Gaming mode under Advanced; keep older saved category keys mapped to Advanced.
- Pin Settings title, Search and Back so only destinations/search results scroll.
- Add subtle theme-accent hatch texture, panel outlines and restrained card elevation.
- Add an independently scrollable 240dp diagnostics log window with severity counts and three-second refresh while visible and foregrounded.
- Record app version/Android API and Activity lifecycle transitions without logging page URLs, credentials or user content.
- Update README and docs; extend category, log-summary and Compose UI tests.

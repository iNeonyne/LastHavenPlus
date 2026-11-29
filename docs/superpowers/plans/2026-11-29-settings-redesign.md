# Settings redesign implementation plan — 2026-11-29

Spec: [2026-11-29-settings-redesign-design.md](../specs/2026-11-29-settings-redesign-design.md)

## Task 1 — Preferences and policy tests
- Add pure settings preference keys/defaults/policy helpers.
- Add failing-first unit tests for defaults, keep-awake policy, and motion preference behavior.
- Keep existing SharedPreferences storage and avoid migrations.

## Task 2 — Right-side six-section navigation
- Replace the three-entry SettingsDestination enum with the six requested sections.
- Move the navigation rail after the content column in SettingsNavigationFrame.
- Keep the rail scrollable on narrow windows; preserve selection semantics and touch targets.
- Rename the settings title resource to “Settings”.

## Task 3 — Implement section content and persistence
- Appearance: reduce-motion preference, persisted and applied to menu transitions.
- Performance: refreshable JVM heap snapshot and engine information with precise labels.
- Addon preferences: confirmation-before-enable preference, default enabled; enforce in Addon Manager.
- Storage & data: cache/addon size display, confirmed cache-only clearing, and existing network usage.
- Gaming mode: keep-screen-awake preference, default enabled, applied only during gameplay.
- Advanced settings: move existing server, update and diagnostics controls here.
- Add all UI copy to default strings.xml.

## Task 4 — Tests and documentation
- Extend preference/policy and resource tests.
- Update docs/DESIGN_SYSTEM.md with the six-section information architecture and behavior.
- Update README's feature summary to mention the settings centre and its scope.
- Run spotlessCheck, lintDebug, testDebugUnitTest, assembleRelease, and connected UI smoke when CI supports it.

## Task 5 — Review and PR
- Inspect the full diff and verify no unrelated files changed.
- Open a PR targeting beta with test results and limitations.
- Do not merge; leave integration to the project orchestrator.

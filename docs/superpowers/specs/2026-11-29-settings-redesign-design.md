# Settings redesign — 2026-11-29

## Intent
Replace the small Settings & usage menu with a six-section settings centre. Keep the existing Kotlin/Jetpack Compose architecture and the established dark-fantasy / icy-blue design language. Put the navigation rail on the right, and use the short title “Settings”.

## Goals
- Right-align the category rail while keeping content on the left.
- Provide Appearance, Performance, Addon preferences, Storage & data, Gaming mode, and Advanced settings.
- Persist user-controlled preferences in the existing Activity SharedPreferences store.
- Preserve current game-server selection, network counters, update actions, and diagnostics access by relocating them into the new sections.
- Make new controls functional, accessible, and covered by unit/resource tests.
- Update README-adjacent design documentation and the design-system settings description.

## Non-goals
- Do not introduce a new preferences library or settings framework.
- Do not enable imported addons automatically; imports remain disabled by default.
- Do not expose unsupported GeckoView/GPU tuning switches or claim the launcher can measure game FPS.
- Do not implement a full light theme in this change; current screen surfaces still consume fixed dark palette tokens.

## Approaches
1. Keep the current three categories and add nested groups: smallest diff, but does not deliver the requested six-section navigation.
2. Replace the category model with the six requested sections and move existing settings into the closest matching section: selected because it delivers the requested information architecture without changing app navigation.
3. Rebuild settings as a separate destination/activity: rejected because the current Compose settings screen already owns the navigation and state.

## Behavior
- Appearance: persist a “Reduce motion” preference. It disables the in-game menu fade animation without overriding Android's own animation/accessibility setting.
- Performance: show a refreshable JVM heap snapshot and the current GeckoView engine; do not imply this is total device or native GeckoView memory.
- Addon preferences: persist “Confirm before enabling addons” (default on). When enabled, turning an addon on in Addon Manager requires confirmation. Imported addons continue to start disabled.
- Storage & data: show app cache size and addon library size; provide a confirmed clear-cache action limited to app cache files. Retain the existing network traffic counters here.
- Gaming mode: persist “Keep screen awake while playing” (default on) and apply it only to gameplay surfaces.
- Advanced settings: retain game server selection, update checks/details, and diagnostics.
- The right navigation rail remains visible at narrow widths with existing adaptive width breakpoints and accessible selected semantics.

## Constraints and compatibility
- Preserve the ARM64-only release target, application ID, GeckoView profile, addon storage, and existing SharedPreferences keys.
- Use default Android string resources for all new UI copy.
- Follow existing Compose tokens, 48dp touch target guidance, and lifecycle-safe background I/O.
- Do not clear addon data, GeckoView profile data, or user game data when clearing app cache.

## Verification
- Add pure policy tests for persisted defaults and gameplay keep-awake behavior.
- Add UI/resource assertions for the six categories, short title, and right-side navigation ordering where feasible.
- Run formatting, lint, unit tests, release assembly, and the repository's Android UI smoke workflow through PR CI.

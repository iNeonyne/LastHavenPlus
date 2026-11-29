# Localization and RTL layout

## Resource inventory

The default Android resource set is English: app/src/main/res/values/strings.xml. It currently declares 240 launcher string resources.

The repository contains five translated resource overlays:

| Android resource directory | Locale | Current overrides |
|---|---|---:|
| values-es | Spanish | 36 |
| values-fr | French | 36 |
| values-pt-rBR | Brazilian Portuguese | 36 |
| values-ru | Russian | 36 |
| values-uk | Ukrainian | 36 |

Each overlay currently overrides the same 36 resource keys (15% of the 240-key default catalog). These are partial translations, not complete translations of the launcher. Android resolves keys absent from an overlay through the default English resource set. Do not describe a locale as fully translated based only on the presence of its resource directory.

The overlays currently cover the Addon Manager's primary actions, statuses and descriptions, plus the release-notes truncation notice. New launcher copy remains in the default resource set until translated. Some default strings carry tools:ignore="MissingTranslation" to make intentional English fallback explicit to Android lint; those keys must not be copied as English placeholders into translated overlays.

## Automated resource checks

LauncherStringsResourceTest verifies:

- Default string resources are unique, non-empty and use positional format specifiers.
- Kotlin launcher UI references resolve to declared default resources.
- The known locale overlay inventory is explicit.
- Each translated key exists in the default catalog; stale keys and duplicate names fail.
- Translated positional format arguments match the default resource exactly, and malformed/non-positional percent tokens fail.
- Intentional default-fallback strings are not duplicated in locale overlays.

When adding or removing a locale directory, update the inventory in LauncherStringsResourceTest and this document. Do not require every locale to override every new key: missing overrides intentionally fall back to English.

## RTL and responsive layout audit

The app manifest sets android:supportsRtl="true". The inspected launcher surfaces use Compose layout primitives and logical start/end alignment rather than hard-coded left/right padding. The Settings navigation frame places its content and navigation rail in a Row; Compose mirrors that row in RTL, moving the navigation rail from the right edge to the left. The rail width adapts to available width (112, 148 or 184 dp).

LauncherLayoutPolicyTest already covers compact and wide widths and dynamic changes across its breakpoints. The UI smoke suite now adds explicit regression coverage that:

- Settings navigation rail mirrors to the left in RTL while the content remains visible.
- Core Settings controls remain displayed at a 1.5x font scale.
- The Spanish addon-removal confirmation message remains visible at a 1.5x font scale.

The Addon Manager intentionally limits addon title and folder/version metadata to one line with ellipsis so action controls remain usable in compact cards. The full addon title remains present in the accessible descriptions for its toggle and more-actions controls. This truncation is metadata presentation, not a translation-completeness signal.

## Manual review checklist

For future UI changes and locale additions, review launcher-owned screens and dialogs at narrow and wide landscape bounds:

- [ ] Verify RTL ordering, start/end alignment, icon placement and navigation/back affordances.
- [ ] Check long translated labels, search fields, dialogs and action buttons at 1.0x and larger font scales.
- [ ] Confirm essential actions and status remain discoverable; do not silently ellipsize an action label.
- [ ] Confirm scrolling reaches all content in narrow/resized windows.
- [ ] Verify TalkBack labels remain meaningful when visible text is shortened.
- [ ] Keep game-hosted text, diagnostics payloads, protocol values and developer logs outside launcher localization resources.

Automated Compose tests are regression coverage, not a substitute for review of every translated phrase by a fluent human reviewer. No human translation review is claimed by this document.

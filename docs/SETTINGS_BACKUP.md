# Launcher settings backup

The launcher can export and import its user-facing settings (Settings → Advanced settings →
**Settings backup**) through Android's system document picker. The feature exists so preferences
survive reinstalls and device changes without ever touching sensitive data.

## Format

Backups are versioned, human-readable Java Properties documents with a `.properties` extension and
the suggested name `lasthaven-launcher-settings.properties`:

```
#lasthaven-launcher-settings v1 - only non-sensitive launcher settings; ...
backup_format=lasthaven-launcher-settings
backup_version=2
settings_theme=default
settings_accent=default
settings_haptics_enabled=true
settings_reduce_motion=false
settings_confirm_addon_enable=true
settings_keep_screen_awake=true
settings_clear_diagnostics_on_restart=true
game_url=https\://lasthavens.com/play
```

- `backup_format` must be exactly `lasthaven-launcher-settings`.
- `backup_version` must be exactly `2`. Newer or unknown versions are rejected so a backup written
  by a future schema is never partially applied by an older app. Version 1 backups remain importable;
  the new diagnostics-retention preference defaults to enabled when it is absent.
- Every remaining line must be an allowlisted settings key with a valid value for its type. Unknown
  fields, missing fields, malformed booleans and unknown game-server URLs are all rejected.

## Privacy boundaries

The export allowlist contains exactly eight non-sensitive launcher preferences: theme, accent,
haptics, reduce motion, addon-enable confirmation, gameplay keep-awake, clear diagnostic logs on
app restart, and the selected game server URL (limited to the two built-in servers).

Backups never contain credentials, cookies or tokens, GeckoView profile or site data, game session
or cache data, addon libraries or addon content, update/installer state, network usage counters, or
any diagnostics log content. Importing changes only the launcher preferences file; game sessions,
addon data and install state are untouched.

## Validation and apply semantics

Import runs in three steps: the file is streamed with a 64 KiB size limit and decoded, the complete
result is validated by `SettingsBackupPolicy.decode`, and the values are shown for user confirmation
before anything is written. Oversized files are rejected before parsing. Application is a single batched `SharedPreferences` commit: either every allowlisted
preference updates together or the previous settings remain in place. A failed commit keeps the old
settings and reports failure instead of a success state.

## Known limitations

- Only the two built-in game-server URLs are accepted in a backup.
- Theme and accent ids unknown to this build fall back to the defaults, matching how the launcher
  treats them at startup.
- The backup is plain text; anyone with the file can read these preferences (they contain nothing
  sensitive) and users should not edit the file by hand.

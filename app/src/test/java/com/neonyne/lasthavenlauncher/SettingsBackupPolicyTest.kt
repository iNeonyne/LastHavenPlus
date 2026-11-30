package com.neonyne.lasthavenlauncher

import android.content.SharedPreferences
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupPolicyTest {
  @Test
  fun exportIncludesExactlyTheAllowlistedKeysWithDefaults() {
    val entries = SettingsBackupPolicy.exportEntries(FakePreferences())

    assertEquals(SettingsBackupPolicy.allowedKeys, entries.keys)
    assertEquals(LauncherThemes.DEFAULT_THEME, entries[SettingsPreferencePolicy.KEY_THEME])
    assertEquals(LauncherThemes.DEFAULT_ACCENT, entries[SettingsPreferencePolicy.KEY_ACCENT])
    assertEquals("false", entries[SettingsPreferencePolicy.KEY_REDUCE_MOTION])
    assertEquals("true", entries[SettingsPreferencePolicy.KEY_KEEP_SCREEN_AWAKE])
    assertEquals(DEFAULT_GAME_URL, entries[SettingsPreferencePolicy.KEY_GAME_URL])
  }

  @Test
  fun exportNormalizesUnsupportedStoredValues() {
    val preferences =
      FakePreferences(
        strings =
          mapOf(
            SettingsPreferencePolicy.KEY_THEME to "not-a-theme",
            SettingsPreferencePolicy.KEY_ACCENT to "not-an-accent",
            SettingsPreferencePolicy.KEY_GAME_URL to "https://evil.example/play",
          ),
        booleans = mapOf(SettingsPreferencePolicy.KEY_HAPTICS_ENABLED to false),
      )

    val entries = SettingsBackupPolicy.exportEntries(preferences)

    assertEquals(LauncherThemes.DEFAULT_THEME, entries[SettingsPreferencePolicy.KEY_THEME])
    assertEquals(LauncherThemes.DEFAULT_ACCENT, entries[SettingsPreferencePolicy.KEY_ACCENT])
    assertEquals(DEFAULT_GAME_URL, entries[SettingsPreferencePolicy.KEY_GAME_URL])
    assertEquals("false", entries[SettingsPreferencePolicy.KEY_HAPTICS_ENABLED])
    assertEquals(SettingsBackupPolicy.allowedKeys, entries.keys)
  }

  @Test
  fun encodeThenDecodeRoundTripsAllSettings() {
    val values = SettingsBackupPolicy.exportEntries(FakePreferences())
    val encoded = SettingsBackupPolicy.encode(values)

    val result = SettingsBackupPolicy.decode(encoded)

    assertTrue(result is SettingsBackupPolicy.ImportResult.Valid)
    assertEquals(values, (result as SettingsBackupPolicy.ImportResult.Valid).values)
    assertTrue(encoded.contains(SettingsBackupPolicy.FORMAT_ID))
  }

  @Test
  fun boundedReaderAndDecoderRejectOversizedBackups() {
    val encoded = SettingsBackupPolicy.encode(SettingsBackupPolicy.exportEntries(FakePreferences()))
    assertEquals(
      encoded,
      SettingsBackupPolicy.readBounded(ByteArrayInputStream(encoded.toByteArray(Charsets.UTF_8))),
    )
    val oversized = ByteArray(SettingsBackupPolicy.MAX_BACKUP_BYTES + 1)
    assertEquals(null, SettingsBackupPolicy.readBounded(ByteArrayInputStream(oversized)))
    assertTrue(
      SettingsBackupPolicy.decode("x".repeat(SettingsBackupPolicy.MAX_BACKUP_BYTES + 1))
        is SettingsBackupPolicy.ImportResult.Invalid,
    )
  }

  @Test
  fun malformedBackupContentIsRejected() {
    val result = SettingsBackupPolicy.decode("format=\\u0zzz")

    assertTrue(result is SettingsBackupPolicy.ImportResult.Invalid)
  }

  @Test
  fun missingFormatOrVersionIsRejected() {
    assertTrue(SettingsBackupPolicy.decode("") is SettingsBackupPolicy.ImportResult.Invalid)
    assertTrue(
      SettingsBackupPolicy.decode("backup_format=lasthaven-launcher-settings\n")
        is SettingsBackupPolicy.ImportResult.Invalid,
    )
  }

  @Test
  fun unknownAndNewerVersionsAreRejected() {
    val validValues = SettingsBackupPolicy.exportEntries(FakePreferences())

    val unknown =
      SettingsBackupPolicy.decode(
        SettingsBackupPolicy.encode(validValues).replace("backup_version=1", "backup_version=9"),
      )
    assertTrue(unknown is SettingsBackupPolicy.ImportResult.Invalid)
  }

  @Test
  fun unsupportedAndSensitiveFieldsAreRejected() {
    val base = SettingsBackupPolicy.exportEntries(FakePreferences())
    val encoded = SettingsBackupPolicy.encode(base)

    val unsupported =
      SettingsBackupPolicy.decode(
        encoded.replace("settings_theme=", "settings_unknown_field=oops\nsettings_theme="),
      )
    assertTrue(unsupported is SettingsBackupPolicy.ImportResult.Invalid)

    val sensitive =
      SettingsBackupPolicy.decode(
        encoded.replace("backup_version=1", "pending_update_uri=file:///apk\nbackup_version=1"),
      )
    assertTrue(sensitive is SettingsBackupPolicy.ImportResult.Invalid)
  }

  @Test
  fun missingFieldsAreRejected() {
    val base = SettingsBackupPolicy.exportEntries(FakePreferences())
    val withoutHaptics = base - SettingsPreferencePolicy.KEY_HAPTICS_ENABLED

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(withoutHaptics))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Invalid)
  }

  @Test
  fun addonSystemSwitchExportsEnabledByDefaultAndRoundTrips() {
    val entries = SettingsBackupPolicy.exportEntries(FakePreferences())

    assertEquals("true", entries[SettingsPreferencePolicy.KEY_ADDONS_ENABLED])

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(entries))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Valid)
    assertEquals(
      "true",
      (result as SettingsBackupPolicy.ImportResult.Valid)
        .values[SettingsPreferencePolicy.KEY_ADDONS_ENABLED],
    )
  }

  @Test
  fun olderVersionOneBackupsWithoutTheAddonSwitchImportWithDefaultEnabled() {
    val base = SettingsBackupPolicy.exportEntries(FakePreferences())
    val legacy = base - SettingsPreferencePolicy.KEY_ADDONS_ENABLED

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(legacy))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Valid)
    assertEquals(
      SettingsPreferencePolicy.DEFAULT_ADDONS_ENABLED.toString(),
      (result as SettingsBackupPolicy.ImportResult.Valid)
        .values[SettingsPreferencePolicy.KEY_ADDONS_ENABLED],
    )
  }

  @Test
  fun disabledAddonSystemSwitchRoundTripsThroughBackup() {
    val base =
      SettingsBackupPolicy.exportEntries(FakePreferences()) +
        (SettingsPreferencePolicy.KEY_ADDONS_ENABLED to "false")

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(base))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Valid)
    assertEquals(
      "false",
      (result as SettingsBackupPolicy.ImportResult.Valid)
        .values[SettingsPreferencePolicy.KEY_ADDONS_ENABLED],
    )
  }

  @Test
  fun invalidBooleanValuesAreRejected() {
    val base = SettingsBackupPolicy.exportEntries(FakePreferences())
    val corrupted = base + (SettingsPreferencePolicy.KEY_HAPTICS_ENABLED to "maybe")

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(corrupted))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Invalid)
  }

  @Test
  fun unknownGameServerUrlIsRejected() {
    val base = SettingsBackupPolicy.exportEntries(FakePreferences())
    val corrupted = base + (SettingsPreferencePolicy.KEY_GAME_URL to "https://evil.example/play")

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(corrupted))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Invalid)
  }

  @Test
  fun unknownThemeAndAccentIdsFallBackToDefaults() {
    val base = SettingsBackupPolicy.exportEntries(FakePreferences())
    val withUnknownIds =
      base +
        (SettingsPreferencePolicy.KEY_THEME to "not-a-theme") +
        (SettingsPreferencePolicy.KEY_ACCENT to "not-an-accent")

    val result = SettingsBackupPolicy.decode(SettingsBackupPolicy.encode(withUnknownIds))

    assertTrue(result is SettingsBackupPolicy.ImportResult.Valid)
    val values = (result as SettingsBackupPolicy.ImportResult.Valid).values
    assertEquals(LauncherThemes.DEFAULT_THEME, values[SettingsPreferencePolicy.KEY_THEME])
    assertEquals(LauncherThemes.DEFAULT_ACCENT, values[SettingsPreferencePolicy.KEY_ACCENT])
  }

  private class FakePreferences(
    private val strings: Map<String, String> = emptyMap(),
    private val booleans: Map<String, Boolean> = emptyMap(),
  ) : SharedPreferences {
    override fun getAll(): MutableMap<String, *> = (strings + booleans).toMutableMap()

    override fun getString(key: String?, defValue: String?): String? = strings[key] ?: defValue

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
      defValues

    override fun getInt(key: String?, defValue: Int): Int = defValue

    override fun getLong(key: String?, defValue: Long): Long = defValue

    override fun getFloat(key: String?, defValue: Float): Float = defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean = booleans[key] ?: defValue

    override fun contains(key: String?): Boolean = key in strings || key in booleans

    override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()

    override fun registerOnSharedPreferenceChangeListener(
      listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
      listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit
  }
}

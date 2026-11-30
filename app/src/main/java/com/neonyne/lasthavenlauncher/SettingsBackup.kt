package com.neonyne.lasthavenlauncher

import android.content.SharedPreferences
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties

/**
 * Versioned, human-readable backup format for the launcher's user-facing settings (issue #17). The
 * format is a Java Properties document carrying the format id, schema version and exactly the
 * allowlisted non-sensitive preference keys. Installer state, update URIs, network usage counters
 * and anything stored outside the launcher preferences file are never exported, and a decoded
 * backup is fully validated before the caller applies it.
 */
internal object SettingsBackupPolicy {
  const val FORMAT_ID = "lasthaven-launcher-settings"
  const val VERSION = 2
  private const val LEGACY_VERSION = 1
  const val EXPORT_FILE_NAME = "lasthaven-launcher-settings.properties"
  const val MAX_BACKUP_BYTES = 64 * 1024

  internal enum class SettingType {
    STRING,
    BOOLEAN,
  }

  private val schema =
    linkedMapOf(
      SettingsPreferencePolicy.KEY_THEME to SettingType.STRING,
      SettingsPreferencePolicy.KEY_ACCENT to SettingType.STRING,
      SettingsPreferencePolicy.KEY_HAPTICS_ENABLED to SettingType.BOOLEAN,
      SettingsPreferencePolicy.KEY_REDUCE_MOTION to SettingType.BOOLEAN,
      SettingsPreferencePolicy.KEY_CONFIRM_ADDON_ENABLE to SettingType.BOOLEAN,
      SettingsPreferencePolicy.KEY_KEEP_SCREEN_AWAKE to SettingType.BOOLEAN,
      SettingsPreferencePolicy.KEY_CLEAR_DIAGNOSTICS_ON_RESTART to SettingType.BOOLEAN,
      SettingsPreferencePolicy.KEY_GAME_URL to SettingType.STRING,
    )

  val allowedKeys: Set<String>
    get() = schema.keys

  fun typeOf(key: String): SettingType? = schema[key]

  /** Current allowlisted values; every allowlisted key present with stored or default value. */
  fun exportEntries(preferences: SharedPreferences): Map<String, String> =
    schema.mapValues { (key, type) ->
      when (type) {
        SettingType.STRING -> {
          val stored =
            runCatching { preferences.getString(key, defaultFor(key)) }.getOrNull()
              ?: defaultFor(key)
          normalizeString(key, stored)
        }
        SettingType.BOOLEAN -> {
          val default = defaultFor(key).toBoolean()
          runCatching { preferences.getBoolean(key, default) }.getOrDefault(default).toString()
        }
      }
    }

  /** Serializes validated values with a comment header describing the format. */
  fun encode(values: Map<String, String>): String {
    val properties = Properties()
    properties.setProperty(KEY_FORMAT, FORMAT_ID)
    properties.setProperty(KEY_VERSION, VERSION.toString())
    for ((key, value) in values) {
      properties.setProperty(key, value)
    }
    val writer = StringWriter()
    properties.store(
      writer,
      "$FORMAT_ID v$VERSION - only non-sensitive launcher settings; see docs/SETTINGS_BACKUP.md",
    )
    return writer.toString()
  }

  sealed interface ImportResult {
    /** Fully validated, normalized values ready for atomic application. */
    data class Valid(val values: Map<String, String>) : ImportResult

    data class Invalid(val reason: String) : ImportResult
  }

  /** Reads a backup without allowing an unbounded document to be allocated in memory. */
  fun readBounded(input: InputStream): String? {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(4 * 1024)
    var total = 0
    while (true) {
      val count = input.read(buffer)
      if (count < 0) break
      total += count
      if (total > MAX_BACKUP_BYTES) return null
      output.write(buffer, 0, count)
    }
    return String(output.toByteArray(), Charsets.UTF_8)
  }

  /**
   * Parses and validates a complete backup document. Malformed content, a missing or foreign format
   * id, missing or unsupported (including newer) schema versions, unknown fields and out-of-schema
   * values are all rejected without partial results.
   */
  fun decode(text: String): ImportResult {
    if (text.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
      return ImportResult.Invalid("backup is too large")
    }
    val properties = Properties()
    try {
      properties.load(StringReader(text))
    } catch (_: IllegalArgumentException) {
      return ImportResult.Invalid("malformed properties content")
    } catch (_: java.io.IOException) {
      return ImportResult.Invalid("unreadable backup content")
    }
    if (properties.getProperty(KEY_FORMAT) != FORMAT_ID) {
      return ImportResult.Invalid("unknown backup format")
    }
    val version = properties.getProperty(KEY_VERSION)
    if (version != VERSION.toString() && version != LEGACY_VERSION.toString()) {
      return ImportResult.Invalid("unsupported backup version: ${version ?: "missing"}")
    }
    val values = mutableMapOf<String, String>()
    for (key in properties.stringPropertyNames()) {
      if (key == KEY_FORMAT || key == KEY_VERSION) continue
      val type = schema[key] ?: return ImportResult.Invalid("unsupported field: $key")
      val value = properties.getProperty(key) ?: return ImportResult.Invalid("missing value: $key")
      when (type) {
        SettingType.BOOLEAN ->
          if (value != "true" && value != "false") {
            return ImportResult.Invalid("invalid boolean for $key")
          }
        SettingType.STRING -> {
          if (value.isBlank()) {
            return ImportResult.Invalid("blank value for $key")
          }
          if (
            key == SettingsPreferencePolicy.KEY_GAME_URL &&
              value != DEFAULT_GAME_URL &&
              value != ALTERNATE_GAME_URL
          ) {
            return ImportResult.Invalid("unsupported value for $key")
          }
        }
      }
      values[key] = value
    }
    for ((key, type) in schema) {
      if (key !in values) {
        if (version == LEGACY_VERSION.toString() &&
          key == SettingsPreferencePolicy.KEY_CLEAR_DIAGNOSTICS_ON_RESTART
        ) {
          values[key] = defaultFor(key)
        } else {
          return ImportResult.Invalid("missing field: $key")
        }
      }
      when (type) {
        SettingType.STRING -> values[key] = normalizeString(key, values.getValue(key))
        SettingType.BOOLEAN -> Unit
      }
    }
    return ImportResult.Valid(values)
  }

  private fun normalizeString(key: String, value: String): String =
    when (key) {
      SettingsPreferencePolicy.KEY_THEME -> SettingsPreferencePolicy.normalizeThemeId(value)
      SettingsPreferencePolicy.KEY_ACCENT -> SettingsPreferencePolicy.normalizeAccentId(value)
      SettingsPreferencePolicy.KEY_GAME_URL ->
        if (value == DEFAULT_GAME_URL || value == ALTERNATE_GAME_URL) {
          value
        } else {
          DEFAULT_GAME_URL
        }
      else -> value
    }

  private fun defaultFor(key: String): String =
    when (key) {
      SettingsPreferencePolicy.KEY_THEME -> LauncherThemes.DEFAULT_THEME
      SettingsPreferencePolicy.KEY_ACCENT -> LauncherThemes.DEFAULT_ACCENT
      SettingsPreferencePolicy.KEY_REDUCE_MOTION ->
        SettingsPreferencePolicy.DEFAULT_REDUCE_MOTION.toString()
      SettingsPreferencePolicy.KEY_CONFIRM_ADDON_ENABLE ->
        SettingsPreferencePolicy.DEFAULT_CONFIRM_ADDON_ENABLE.toString()
      SettingsPreferencePolicy.KEY_KEEP_SCREEN_AWAKE ->
        SettingsPreferencePolicy.DEFAULT_KEEP_SCREEN_AWAKE.toString()
      SettingsPreferencePolicy.KEY_CLEAR_DIAGNOSTICS_ON_RESTART ->
        SettingsPreferencePolicy.DEFAULT_CLEAR_DIAGNOSTICS_ON_RESTART.toString()
      SettingsPreferencePolicy.KEY_HAPTICS_ENABLED ->
        SettingsPreferencePolicy.DEFAULT_HAPTICS_ENABLED.toString()
      SettingsPreferencePolicy.KEY_GAME_URL -> DEFAULT_GAME_URL
      else -> error("allowlisted key without default: $key")
    }

  private const val KEY_FORMAT = "backup_format"
  private const val KEY_VERSION = "backup_version"
}

package com.neonyne.lasthavenlauncher

/** Reads and writes the persisted Settings destination with a safe Appearance fallback. */
internal object SettingsCategoryPolicy {
  const val PREFERENCE_KEY = "settings_selected_category"

  fun restore(readPreference: (String) -> String?): String =
    SettingsDestination.fromKey(readPreference(PREFERENCE_KEY).orEmpty()).key

  fun persist(
    selectedKey: String,
    writePreference: (String, String) -> Boolean,
  ): String? {
    val normalizedKey = SettingsDestination.fromKey(selectedKey).key
    return if (writePreference(PREFERENCE_KEY, normalizedKey)) normalizedKey else null
  }
}

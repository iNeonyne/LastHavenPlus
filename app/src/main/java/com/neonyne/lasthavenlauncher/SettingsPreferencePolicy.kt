package com.neonyne.lasthavenlauncher

/** Stable keys and defaults for user-facing launcher preferences. */
internal object SettingsPreferencePolicy {
  const val KEY_REDUCE_MOTION = "settings_reduce_motion"
  const val KEY_CONFIRM_ADDON_ENABLE = "settings_confirm_addon_enable"
  const val KEY_ADDONS_ENABLED = "settings_addons_enabled"
  const val KEY_BACK_MENU_HINT_DISMISSED = "settings_back_menu_hint_dismissed"
  const val KEY_KEEP_SCREEN_AWAKE = "settings_keep_screen_awake"
  const val KEY_HAPTICS_ENABLED = "settings_haptics_enabled"
  const val KEY_THEME = "settings_theme"
  const val KEY_ACCENT = "settings_accent"
  const val KEY_GAME_URL = "game_url"

  const val DEFAULT_REDUCE_MOTION = false
  const val DEFAULT_CONFIRM_ADDON_ENABLE = true
  const val DEFAULT_ADDONS_ENABLED = true
  const val DEFAULT_BACK_MENU_HINT_DISMISSED = false
  const val DEFAULT_KEEP_SCREEN_AWAKE = true
  const val DEFAULT_HAPTICS_ENABLED = true

  fun keepScreenAwake(gameplay: Boolean, enabled: Boolean): Boolean = gameplay && enabled

  fun shouldConfirmAddonEnable(
    confirmationEnabled: Boolean,
    currentlyEnabled: Boolean,
    requestedEnabled: Boolean,
  ): Boolean = confirmationEnabled && !currentlyEnabled && requestedEnabled

  fun effectiveAnimatorDurationScale(systemScale: Float, reduceMotion: Boolean): Float =
    if (reduceMotion) 0f else systemScale

  fun normalizeThemeId(value: String?): String =
    LauncherThemes.themes.firstOrNull { it.id == value }?.id ?: LauncherThemes.DEFAULT_THEME

  fun normalizeAccentId(value: String?): String =
    LauncherThemes.accents.firstOrNull { it.id == value }?.id ?: LauncherThemes.DEFAULT_ACCENT
}

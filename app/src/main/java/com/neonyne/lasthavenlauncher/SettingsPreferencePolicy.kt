package com.neonyne.lasthavenlauncher

/** Stable keys and defaults for user-facing launcher preferences. */
internal object SettingsPreferencePolicy {
  const val KEY_REDUCE_MOTION = "settings_reduce_motion"
  const val KEY_CONFIRM_ADDON_ENABLE = "settings_confirm_addon_enable"
  const val KEY_KEEP_SCREEN_AWAKE = "settings_keep_screen_awake"

  const val DEFAULT_REDUCE_MOTION = false
  const val DEFAULT_CONFIRM_ADDON_ENABLE = true
  const val DEFAULT_KEEP_SCREEN_AWAKE = true

  fun keepScreenAwake(gameplay: Boolean, enabled: Boolean): Boolean = gameplay && enabled

  fun shouldConfirmAddonEnable(
    confirmationEnabled: Boolean,
    currentlyEnabled: Boolean,
    requestedEnabled: Boolean,
  ): Boolean = confirmationEnabled && !currentlyEnabled && requestedEnabled

  fun effectiveAnimatorDurationScale(systemScale: Float, reduceMotion: Boolean): Float =
    if (reduceMotion) 0f else systemScale
}

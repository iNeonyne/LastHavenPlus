package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPreferencePolicyTest {
  @Test
  fun preferenceDefaultsKeepSafeExistingBehavior() {
    assertTrue(SettingsPreferencePolicy.DEFAULT_KEEP_SCREEN_AWAKE)
    assertTrue(SettingsPreferencePolicy.DEFAULT_CONFIRM_ADDON_ENABLE)
    assertFalse(SettingsPreferencePolicy.DEFAULT_REDUCE_MOTION)    assertTrue(SettingsPreferencePolicy.DEFAULT_HAPTICS_ENABLED)
    assertTrue(SettingsPreferencePolicy.DEFAULT_CLEAR_DIAGNOSTICS_ON_RESTART)
  }

  @Test
  fun keepScreenAwakeOnlyAppliesWhenGameplayAndPreferenceAreEnabled() {
    assertTrue(SettingsPreferencePolicy.keepScreenAwake(gameplay = true, enabled = true))
    assertFalse(SettingsPreferencePolicy.keepScreenAwake(gameplay = true, enabled = false))
    assertFalse(SettingsPreferencePolicy.keepScreenAwake(gameplay = false, enabled = true))
  }

  @Test
  fun addonConfirmationOnlyAppliesToTransitionsFromDisabledToEnabled() {
    assertTrue(
      SettingsPreferencePolicy.shouldConfirmAddonEnable(
        confirmationEnabled = true,
        currentlyEnabled = false,
        requestedEnabled = true,
      ),
    )
    assertFalse(
      SettingsPreferencePolicy.shouldConfirmAddonEnable(
        confirmationEnabled = true,
        currentlyEnabled = true,
        requestedEnabled = false,
      ),
    )
    assertFalse(
      SettingsPreferencePolicy.shouldConfirmAddonEnable(
        confirmationEnabled = false,
        currentlyEnabled = false,
        requestedEnabled = true,
      ),
    )
  }

  @Test
  fun reduceMotionOverridesAnimationScaleWithoutChangingNormalScale() {
    assertEquals(0f, SettingsPreferencePolicy.effectiveAnimatorDurationScale(1f, true), 0f)
    assertEquals(0f, SettingsPreferencePolicy.effectiveAnimatorDurationScale(0f, false), 0f)
    assertEquals(1f, SettingsPreferencePolicy.effectiveAnimatorDurationScale(1f, false), 0f)
  }
}

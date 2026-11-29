package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsCategoryPolicyTest {
  @Test
  fun `category selection persists and restores the chosen destination`() {
    val preferences = mutableMapOf<String, String>()

    assertEquals(
      SettingsDestination.APPEARANCE.key,
      SettingsCategoryPolicy.restore { preferences[it] },
    )

    val persisted =
      SettingsCategoryPolicy.persist(SettingsDestination.ADVANCED.key) { key, value ->
        preferences[key] = value
        true
      }

    assertEquals(SettingsDestination.ADVANCED.key, persisted)
    assertEquals(
      SettingsDestination.ADVANCED.key,
      SettingsCategoryPolicy.restore { preferences[it] },
    )
  }

  @Test
  fun `legacy one-option categories migrate into Advanced`() {
    assertEquals(SettingsDestination.ADVANCED, SettingsDestination.fromKey("performance"))
    assertEquals(SettingsDestination.ADVANCED, SettingsDestination.fromKey("gaming"))
    assertEquals(
      SettingsDestination.ADVANCED.key,
      SettingsCategoryPolicy.restore { "performance" },
    )
    assertEquals(
      SettingsDestination.ADVANCED.key,
      SettingsCategoryPolicy.restore { "gaming" },
    )
  }

  @Test
  fun `missing and invalid stored categories fall back to Appearance`() {
    assertEquals(
      SettingsDestination.APPEARANCE.key,
      SettingsCategoryPolicy.restore { null },
    )
    assertEquals(
      SettingsDestination.APPEARANCE.key,
      SettingsCategoryPolicy.restore { "unknown-category" },
    )
  }

  @Test
  fun `invalid selections persist the Appearance fallback`() {
    val preferences = mutableMapOf<String, String>()

    val persisted =
      SettingsCategoryPolicy.persist("unknown-category") { key, value ->
        preferences[key] = value
        true
      }

    assertEquals(SettingsDestination.APPEARANCE.key, persisted)
    assertEquals(
      SettingsDestination.APPEARANCE.key,
      preferences[SettingsCategoryPolicy.PREFERENCE_KEY],
    )
  }

  @Test
  fun `failed preference writes do not report a persisted category`() {
    assertNull(SettingsCategoryPolicy.persist(SettingsDestination.ADVANCED.key) { _, _ -> false })
  }
}

package com.neonyne.lasthavenlauncher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherThemeTest {
  @Test
  fun exposesTheSixApprovedThemeChoicesWithArcticBlueAsDefault() {
    assertEquals(
      listOf(
        "arctic-blue",
        "royal-gold",
        "arcane-purple",
        "emerald-forest",
        "dragonfire",
        "silver-frost",
      ),
      LauncherThemes.themes.map { it.id },
    )
    assertEquals("arctic-blue", LauncherThemes.DEFAULT_THEME)
  }

  @Test
  fun eachThemeProducesItsOwnLauncherColorScheme() {
    val schemes = LauncherThemes.themes.map { it.colorScheme() }

    assertEquals(
      LauncherThemes.themes.size,
      schemes.map { it.background }.distinct().size,
    )
    assertTrue(schemes.all { it.primary != Color.Unspecified })
  }

  @Test
  fun accentSelectionOverridesOnlyTheLauncherAccent() {
    val base = LauncherThemes.palette("royal-gold")
    val customized = LauncherThemes.palette("royal-gold", "frost")

    assertNotEquals(base.accent, customized.accent)
    assertEquals(Color(0xFF9BDCF5), customized.accent)
    assertEquals(Color(0xFF0A1621), customized.onAccent)
    assertEquals(base.background, customized.background)
  }

  @Test
  fun lightThemeUsesHighContrastAccentVariants() {
    LauncherThemes.accents
      .filter { it.id != LauncherThemes.DEFAULT_ACCENT }
      .forEach { accent ->
        val palette = LauncherThemes.palette("silver-frost", accent.id)
        val foreground = palette.accent.toArgb().toLong() and 0x00FFFFFF
        val background = palette.panel.toArgb().toLong() and 0x00FFFFFF
        assertTrue(contrastRatio(foreground, background) >= 4.5)
      }
  }

  @Test
  fun invalidPersistedThemeAndAccentValuesFallBackSafely() {
    assertEquals(
      LauncherThemes.DEFAULT_THEME,
      SettingsPreferencePolicy.normalizeThemeId("unknown"),
    )
    assertEquals(
      LauncherThemes.DEFAULT_ACCENT,
      SettingsPreferencePolicy.normalizeAccentId("unknown"),
    )
    assertEquals(
      LauncherThemes.DEFAULT_THEME,
      SettingsPreferencePolicy.normalizeThemeId(null),
    )
  }
}

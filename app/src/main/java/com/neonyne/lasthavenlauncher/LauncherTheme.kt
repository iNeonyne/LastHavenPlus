package com.neonyne.lasthavenlauncher

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Launcher-only palette. It is never applied to the hosted game page. */
data class LauncherPalette(
  val id: String,
  val name: String,
  val description: String,
  val isLight: Boolean,
  val background: Color,
  val gradientTop: Color,
  val gradientBottom: Color,
  val panel: Color,
  val panelBright: Color,
  val panelOverlay: Color,
  val logSurface: Color,
  val scrim: Color,
  val accent: Color,
  val onAccent: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textBody: Color,
) {
  fun colorScheme(): ColorScheme {
    val base =
      if (isLight) {
        lightColorScheme(
          primary = accent,
          onPrimary = onAccent,
          secondary = accent,
          onSecondary = onAccent,
          background = background,
          onBackground = textPrimary,
          surface = panel,
          onSurface = textPrimary,
          surfaceVariant = panelBright,
          onSurfaceVariant = textSecondary,
          secondaryContainer = panelBright,
          onSecondaryContainer = textPrimary,
          error = Color(0xFFB3261E),
        )
      } else {
        darkColorScheme(
          primary = accent,
          onPrimary = onAccent,
          secondary = accent,
          onSecondary = onAccent,
          background = background,
          onBackground = textPrimary,
          surface = panel,
          onSurface = textPrimary,
          surfaceVariant = panelBright,
          onSurfaceVariant = textSecondary,
          secondaryContainer = panelBright,
          onSecondaryContainer = textPrimary,
          error = Color(0xFFED8796),
        )
      }
    return base
  }

  fun homeGradient(): List<Color> = listOf(gradientTop, background, gradientBottom)
}

data class LauncherAccentChoice(
  val id: String,
  val name: String,
  val color: Color,
  val onColor: Color,
  val lightColor: Color,
)

object LauncherThemes {
  const val DEFAULT_THEME = "arctic-blue"
  const val DEFAULT_ACCENT = "theme"

  val accents =
    listOf(
      LauncherAccentChoice(
        "theme",
        "Theme default",
        Color.Unspecified,
        Color.Unspecified,
        Color.Unspecified,
      ),
      LauncherAccentChoice(
        "frost",
        "Frost",
        Color(0xFF9BDCF5),
        Color(0xFF0A1621),
        Color(0xFF0A5E84),
      ),
      LauncherAccentChoice("gold", "Gold", Color(0xFFF3C56B), Color(0xFF211405), Color(0xFF805500)),
      LauncherAccentChoice(
        "violet",
        "Violet",
        Color(0xFFC5A5FF),
        Color(0xFF211432),
        Color(0xFF6941A5),
      ),
      LauncherAccentChoice(
        "emerald",
        "Emerald",
        Color(0xFF82DDB2),
        Color(0xFF092016),
        Color(0xFF176B45),
      ),
      LauncherAccentChoice(
        "ember",
        "Ember",
        Color(0xFFFF9B79),
        Color(0xFF2A1009),
        Color(0xFFA33B1D),
      ),
    )

  val themes =
    listOf(
      LauncherPalette(
        id = "arctic-blue",
        name = "Arctic Blue",
        description = "Deep navy and glacial frost",
        isLight = false,
        background = Color(0xFF080D18),
        gradientTop = Color(0xFF17263A),
        gradientBottom = Color(0xFF05080F),
        panel = Color(0xFF121D2D),
        panelBright = Color(0xFF26364B),
        panelOverlay = Color(0xF2121D2D),
        logSurface = Color(0xFF080B12),
        scrim = Color(0x58000000),
        accent = Color(0xFF9BDCF5),
        onAccent = Color(0xFF0A1621),
        textPrimary = Color.White,
        textSecondary = Color(0xFFAAB7C9),
        textBody = Color(0xFFD7E0EC),
      ),
      LauncherPalette(
        id = "royal-gold",
        name = "Royal Gold",
        description = "Obsidian, bronze and royal gold",
        isLight = false,
        background = Color(0xFF0E0A08),
        gradientTop = Color(0xFF2B1D12),
        gradientBottom = Color(0xFF080605),
        panel = Color(0xFF21180F),
        panelBright = Color(0xFF3C2A17),
        panelOverlay = Color(0xF221180F),
        logSurface = Color(0xFF100B08),
        scrim = Color(0x66000000),
        accent = Color(0xFFF3C56B),
        onAccent = Color(0xFF211405),
        textPrimary = Color(0xFFFFF8EC),
        textSecondary = Color(0xFFC8B99F),
        textBody = Color(0xFFE9DDC8),
      ),
      LauncherPalette(
        id = "arcane-purple",
        name = "Arcane Purple",
        description = "Violet runes and arcane shadows",
        isLight = false,
        background = Color(0xFF0D0918),
        gradientTop = Color(0xFF25183A),
        gradientBottom = Color(0xFF070510),
        panel = Color(0xFF1D1630),
        panelBright = Color(0xFF32234D),
        panelOverlay = Color(0xF21D1630),
        logSurface = Color(0xFF0B0813),
        scrim = Color(0x66000000),
        accent = Color(0xFFC5A5FF),
        onAccent = Color(0xFF211432),
        textPrimary = Color(0xFFFAF6FF),
        textSecondary = Color(0xFFC2B5D6),
        textBody = Color(0xFFE2D9F0),
      ),
      LauncherPalette(
        id = "emerald-forest",
        name = "Emerald Forest",
        description = "Ancient forest and emerald magic",
        isLight = false,
        background = Color(0xFF07130F),
        gradientTop = Color(0xFF153226),
        gradientBottom = Color(0xFF040B08),
        panel = Color(0xFF10251D),
        panelBright = Color(0xFF1C3B2E),
        panelOverlay = Color(0xF210251D),
        logSurface = Color(0xFF07100C),
        scrim = Color(0x66000000),
        accent = Color(0xFF82DDB2),
        onAccent = Color(0xFF092016),
        textPrimary = Color(0xFFF2FFF8),
        textSecondary = Color(0xFFA9C9B8),
        textBody = Color(0xFFD5EADF),
      ),
      LauncherPalette(
        id = "dragonfire",
        name = "Dragonfire",
        description = "Crimson embers and molten amber",
        isLight = false,
        background = Color(0xFF160A08),
        gradientTop = Color(0xFF3B1712),
        gradientBottom = Color(0xFF0A0504),
        panel = Color(0xFF2A1512),
        panelBright = Color(0xFF48211B),
        panelOverlay = Color(0xF22A1512),
        logSurface = Color(0xFF120806),
        scrim = Color(0x70000000),
        accent = Color(0xFFFF9B79),
        onAccent = Color(0xFF2A1009),
        textPrimary = Color(0xFFFFF5F0),
        textSecondary = Color(0xFFD0ADA4),
        textBody = Color(0xFFF0D9D2),
      ),
      LauncherPalette(
        id = "silver-frost",
        name = "Silver Frost",
        description = "Bright silver and glacial blue",
        isLight = true,
        background = Color(0xFFF4F8FC),
        gradientTop = Color(0xFFE2EEF7),
        gradientBottom = Color(0xFFFFFFFF),
        panel = Color(0xFFE7F0F7),
        panelBright = Color(0xFFD8E7F2),
        panelOverlay = Color(0xF2E7F0F7),
        logSurface = Color(0xFFEAF0F5),
        scrim = Color(0x580A1B2B),
        accent = Color(0xFF0A5E84),
        onAccent = Color.White,
        textPrimary = Color(0xFF10202F),
        textSecondary = Color(0xFF52687C),
        textBody = Color(0xFF263D52),
      ),
    )

  val defaultPalette: LauncherPalette
    get() = themes.first()

  fun palette(themeId: String, accentId: String = DEFAULT_ACCENT): LauncherPalette {
    val base = themes.firstOrNull { it.id == themeId } ?: defaultPalette
    val accent = accents.firstOrNull { it.id == accentId && it.id != DEFAULT_ACCENT }
      ?: return base
    return base.copy(
      accent = if (base.isLight) accent.lightColor else accent.color,
      onAccent = if (base.isLight) Color.White else accent.onColor,
    )
  }

  fun themeName(themeId: String): String =
    themes.firstOrNull { it.id == themeId }?.name ?: defaultPalette.name
}

val LocalLauncherPalette = staticCompositionLocalOf { LauncherThemes.defaultPalette }

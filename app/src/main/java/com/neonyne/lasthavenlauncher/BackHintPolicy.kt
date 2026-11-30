package com.neonyne.lasthavenlauncher

/**
 * Pure policy for the dismissible Android Back menu discovery hint (issue #222). The hint teaches the
 * existing Back action as the launcher menu entry point without adding persistent gameplay chrome; it
 * shows once per device until any dismissal is persisted.
 */
internal object BackHintPolicy {
  /** Brief non-blocking display window; the hint hides itself without stealing focus. */
  const val AUTO_DISMISS_MS = 6_000L

  /** The hint only helps while the game is presented fullscreen and the launcher menu is closed. */
  fun shouldShow(dismissed: Boolean, menuVisible: Boolean, gamePresented: Boolean): Boolean =
    !dismissed && !menuVisible && gamePresented

  /** Opening the menu through Back proves discovery, so the hint never returns afterwards. */
  fun shouldDismissOnMenuOpen(dismissed: Boolean): Boolean = !dismissed
}

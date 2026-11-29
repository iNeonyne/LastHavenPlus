package com.neonyne.lasthavenlauncher

/** Keeps optional tactile feedback scoped to the explicit Play action and user preference. */
internal object LauncherHapticsPolicy {
  fun performPlayFeedback(enabled: Boolean, feedback: () -> Unit) {
    if (enabled) feedback()
  }
}

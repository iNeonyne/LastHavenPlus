package com.neonyne.lasthavenlauncher

import android.content.pm.ActivityInfo

/**
 * Immutable snapshot of the app-window presentation (issue #148). The app is landscape-only and
 * permanently immersive: system bars stay hidden on every launcher-owned surface. Only the
 * gameplay-scoped keep-awake flag varies between surfaces. One Activity/window boundary derives
 * every window effect from this state via [AppWindowPolicy].
 */
data class AppWindowUiState(
  val gameplay: Boolean,
  val keepScreenAwake: Boolean = true,
) {
  companion object {
    /** Launcher-owned surfaces outside gameplay: Home, Settings, Diagnostics, Update, menus. */
    val Launcher = AppWindowUiState(gameplay = false, keepScreenAwake = false)

    /** Gameplay surfaces: keep-awake follows the persisted preference. */
    val Gameplay = AppWindowUiState(gameplay = true)
  }
}

/**
 * Pure presentation policy for [AppWindowUiState]. Landscape orientation and always-immersive
 * system-bar hiding are app-wide invariants; keep-awake is gameplay-only. All values are derived
 * without touching a Window so the policy stays unit-testable.
 */
object AppWindowPolicy {
  /** Initial window policy applied synchronously before Compose content is installed. */
  fun initialState(): AppWindowUiState = AppWindowUiState.Launcher

  /** Bar color applied to transient system-bar reveals so they match the app theme. */
  val systemBarColorArgb: Int = 0xFF080D18.toInt()

  fun orientation(state: AppWindowUiState): Int = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

  fun keepScreenOn(state: AppWindowUiState, enabled: Boolean = state.keepScreenAwake): Boolean =
    SettingsPreferencePolicy.keepScreenAwake(state.gameplay, enabled)

  fun decorFitsSystemWindows(state: AppWindowUiState): Boolean = false

  fun systemBarsVisible(state: AppWindowUiState): Boolean = false

  fun lightSystemBars(state: AppWindowUiState): Boolean = false

  /**
   * Returns the state to re-apply when window focus changes: focus regain must restore immersive
   * mode after transient bar reveals, dialogs or other apps, and nothing is reapplied while the
   * window is unfocused.
   */
  fun onWindowFocus(state: AppWindowUiState?, hasFocus: Boolean): AppWindowUiState? =
    if (hasFocus && state != null) state else null

  /** Returns the state to re-apply when the Activity resumes so immersive mode is restored. */
  fun onResume(state: AppWindowUiState?): AppWindowUiState? = state

  /**
   * Returns the state to re-apply when the reported system-bar visibility changes while the window
   * is focused, restoring the hidden state as soon as the platform permits; reveals on unfocused
   * windows are restored by the focus-regain path instead.
   */
  fun onInsetsChanged(
    state: AppWindowUiState?,
    systemBarsVisible: Boolean,
    hasFocus: Boolean,
  ): AppWindowUiState? = if (state != null && systemBarsVisible && hasFocus) state else null

  /** Maps the navigation-derived gameplay flag onto an immutable app-window state. */
  fun fromNavigation(gameplay: Boolean): AppWindowUiState =
    if (gameplay) AppWindowUiState.Gameplay else AppWindowUiState.Launcher
}

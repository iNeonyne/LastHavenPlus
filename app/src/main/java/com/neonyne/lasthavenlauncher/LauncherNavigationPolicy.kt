package com.neonyne.lasthavenlauncher

/**
 * Single immutable navigation record for the launcher (issue #147). It replaces the scattered
 * current-screen/return-screen bookkeeping: every transition is a pure function from this state to
 * the next state, so Back handling, return destinations and duplicate/invalid transitions are
 * defined and tested in exactly one place.
 */
internal data class LauncherNavigationState(
  val screen: Screen = Screen.Game,
  val menuVisible: Boolean = false,
  val settingsReturnScreen: Screen = Screen.Game,
  val diagnosticsReturnScreen: Screen = Screen.Settings,
  val updateReturnScreen: Screen = Screen.Game,
  val addonManagerReturnScreen: Screen = Screen.Settings,
)

internal object LauncherNavigationPolicy {
  private val validReturnTargets = setOf(Screen.Game, Screen.Home, Screen.Settings)

  /** Diagnostics is additionally reachable from the Update screen's connection check. */
  private val validDiagnosticsReturnTargets = validReturnTargets + Screen.Update

  /**
   * Android Back behavior, identical to prior beta: Back on the game screen toggles the overlay,
   * Back on a settings-family screen returns to its recorded return destination, Back on the Addon
   * Manager returns to its recorded origin, and Back on Home returns to the game.
   */
  fun onBack(state: LauncherNavigationState): LauncherNavigationState {
    if (state.screen == Screen.Game) {
      return state.copy(menuVisible = !state.menuVisible)
    }
    val destination =
      when (state.screen) {
        Screen.Settings -> state.settingsReturnScreen
        Screen.Diagnostics -> state.diagnosticsReturnScreen
        Screen.Update -> state.updateReturnScreen
        Screen.AddonManager -> state.addonManagerReturnScreen
        Screen.Home,
        Screen.Game -> Screen.Game
      }
    return state.copy(screen = destination, menuVisible = false)
  }

  /** Explicit back buttons on Settings/Diagnostics/Update keep the menu state untouched. */
  fun popToReturn(state: LauncherNavigationState): LauncherNavigationState {
    val destination =
      when (state.screen) {
        Screen.Settings -> state.settingsReturnScreen
        Screen.Diagnostics -> state.diagnosticsReturnScreen
        Screen.Update -> state.updateReturnScreen
        else -> return state
      }
    return state.copy(screen = destination)
  }

  fun openSettings(
    state: LauncherNavigationState,
    returnTo: Screen,
  ): LauncherNavigationState {
    if (isDuplicateOrInvalidOpen(state, Screen.Settings, returnTo)) return state
    return state.copy(
      screen = Screen.Settings,
      menuVisible = false,
      settingsReturnScreen = returnTo,
    )
  }

  fun openDiagnostics(
    state: LauncherNavigationState,
    returnTo: Screen,
  ): LauncherNavigationState {
    if (state.screen == Screen.Diagnostics || returnTo !in validDiagnosticsReturnTargets) {
      return state
    }
    return state.copy(
      screen = Screen.Diagnostics,
      menuVisible = false,
      diagnosticsReturnScreen = returnTo,
    )
  }

  fun openUpdate(
    state: LauncherNavigationState,
    returnTo: Screen,
  ): LauncherNavigationState {
    if (isDuplicateOrInvalidOpen(state, Screen.Update, returnTo)) return state
    return state.copy(screen = Screen.Update, updateReturnScreen = returnTo)
  }

  fun openAddonManager(
    state: LauncherNavigationState,
    returnTo: Screen,
    addonsEnabled: Boolean = true,
  ): LauncherNavigationState {
    if (!addonsEnabled || state.screen != Screen.Settings || returnTo != Screen.Settings)
      return state
    return state.copy(
      screen = Screen.AddonManager,
      menuVisible = false,
      addonManagerReturnScreen = returnTo,
    )
  }

  fun popAddonManager(state: LauncherNavigationState): LauncherNavigationState =
    if (state.screen != Screen.AddonManager) state
    else state.copy(screen = state.addonManagerReturnScreen, menuVisible = false)

  fun afterReload(state: LauncherNavigationState): LauncherNavigationState =
    state.copy(screen = Screen.Game, menuVisible = false)

  fun returnToGame(state: LauncherNavigationState): LauncherNavigationState =
    state.copy(screen = Screen.Game, menuVisible = false)

  fun startGame(state: LauncherNavigationState): LauncherNavigationState =
    state.copy(screen = Screen.Game, menuVisible = false)

  fun isGameplay(screen: Screen): Boolean = screen == Screen.Game

  /**
   * Rejects duplicate opens (already on the target screen) and return destinations that no current
   * caller legitimately supplies; both leave the navigation state unchanged.
   */
  private fun isDuplicateOrInvalidOpen(
    state: LauncherNavigationState,
    target: Screen,
    returnTo: Screen,
  ): Boolean = state.screen == target || returnTo !in validReturnTargets
}

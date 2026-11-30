package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherNavigationPolicyTest {
  private val defaultState = LauncherNavigationState()

  @Test
  fun backFromGameOpensOverlayWithoutLeavingGame() {
    val next = LauncherNavigationPolicy.onBack(defaultState)

    assertEquals(Screen.Game, next.screen)
    assertTrue(next.menuVisible)
  }

  @Test
  fun backFromOverlayDismissesIt() {
    val next = LauncherNavigationPolicy.onBack(defaultState.copy(menuVisible = true))

    assertEquals(Screen.Game, next.screen)
    assertFalse(next.menuVisible)
  }

  @Test
  fun backFromSettingsReturnsToGame() {
    val next =
      LauncherNavigationPolicy.onBack(
        defaultState.copy(screen = Screen.Settings, menuVisible = true),
      )

    assertEquals(Screen.Game, next.screen)
    assertFalse(next.menuVisible)
  }

  @Test
  fun backReturnsToEachRecordedReturnDestination() {
    val fromSettings =
      LauncherNavigationPolicy.onBack(
        defaultState.copy(screen = Screen.Settings, settingsReturnScreen = Screen.Home),
      )
    val fromDiagnostics =
      LauncherNavigationPolicy.onBack(
        defaultState.copy(screen = Screen.Diagnostics, diagnosticsReturnScreen = Screen.Settings),
      )
    val fromUpdate =
      LauncherNavigationPolicy.onBack(
        defaultState.copy(screen = Screen.Update, updateReturnScreen = Screen.Home),
      )

    assertEquals(Screen.Home, fromSettings.screen)
    assertEquals(Screen.Settings, fromDiagnostics.screen)
    assertEquals(Screen.Home, fromUpdate.screen)
  }

  @Test
  fun backFromAddonManagerReturnsToSettingsAndHomeReturnsToGame() {
    val fromAddonManager =
      LauncherNavigationPolicy.onBack(
        defaultState.copy(screen = Screen.AddonManager, addonManagerReturnScreen = Screen.Settings),
      )
    val fromHome = LauncherNavigationPolicy.onBack(defaultState.copy(screen = Screen.Home))

    assertEquals(Screen.Settings, fromAddonManager.screen)
    assertEquals(Screen.Game, fromHome.screen)
  }

  @Test
  fun explicitBackButtonsPreserveOverlayState() {
    val state = defaultState.copy(screen = Screen.Update, menuVisible = true)

    val next = LauncherNavigationPolicy.popToReturn(state)

    assertEquals(Screen.Game, next.screen)
    assertTrue(next.menuVisible)
  }

  @Test
  fun popToReturnIsANoOpOutsideSettingsFamily() {
    val onGame = LauncherNavigationPolicy.popToReturn(defaultState)
    val onAddonManager =
      LauncherNavigationPolicy.popToReturn(defaultState.copy(screen = Screen.AddonManager))

    assertEquals(defaultState, onGame)
    assertEquals(defaultState.copy(screen = Screen.AddonManager), onAddonManager)
  }

  @Test
  fun opensRecordReturnDestinationsAndCloseOverlay() {
    val openedSettings =
      LauncherNavigationPolicy.openSettings(defaultState.copy(menuVisible = true), Screen.Home)
    val openedUpdate =
      LauncherNavigationPolicy.openUpdate(defaultState.copy(menuVisible = true), Screen.Game)
    val openedDiagnostics =
      LauncherNavigationPolicy.openDiagnostics(
        openedSettings.copy(menuVisible = true),
        Screen.Settings,
      )

    assertEquals(Screen.Settings, openedSettings.screen)
    assertEquals(false, openedSettings.menuVisible)
    assertEquals(Screen.Home, openedSettings.settingsReturnScreen)

    assertEquals(Screen.Update, openedUpdate.screen)
    assertEquals(Screen.Game, openedUpdate.updateReturnScreen)

    assertEquals(Screen.Diagnostics, openedDiagnostics.screen)
    assertEquals(Screen.Settings, openedDiagnostics.diagnosticsReturnScreen)
  }

  @Test
  fun diagnosticsFromASupportedCallerReturnsToTheSourceScreen() {
    for (source in listOf(Screen.Game, Screen.Update, Screen.Settings, Screen.Home)) {
      val sourceState = defaultState.copy(screen = source)
      val diagnostics = LauncherNavigationPolicy.openDiagnostics(sourceState, source)
      assertEquals(Screen.Diagnostics, diagnostics.screen)
      assertEquals(source, LauncherNavigationPolicy.onBack(diagnostics).screen)
      assertEquals(source, LauncherNavigationPolicy.popToReturn(diagnostics).screen)
    }
  }

  @Test
  fun reopeningDiagnosticsFromAnotherCallerOverwritesStaleReturnState() {
    val fromGame = LauncherNavigationPolicy.openDiagnostics(defaultState, Screen.Game)
    val backToGame = LauncherNavigationPolicy.popToReturn(fromGame)
    val fromSettings =
      LauncherNavigationPolicy.openDiagnostics(
        backToGame.copy(screen = Screen.Settings),
        Screen.Settings,
      )

    assertEquals(Screen.Settings, fromSettings.diagnosticsReturnScreen)
    assertEquals(
      fromSettings,
      LauncherNavigationPolicy.openDiagnostics(fromSettings, Screen.Game),
    )
  }

  @Test
  fun menuActionsReturnToGameAndCloseOverlay() {
    val state = defaultState.copy(menuVisible = true)

    val afterReload = LauncherNavigationPolicy.afterReload(state)
    val returnToGame = LauncherNavigationPolicy.returnToGame(state)

    assertEquals(Screen.Game, afterReload.screen)
    assertFalse(afterReload.menuVisible)
    assertEquals(Screen.Game, returnToGame.screen)
    assertFalse(returnToGame.menuVisible)
  }

  @Test
  fun startGameResetsToGameWithoutOverlay() {
    val next =
      LauncherNavigationPolicy.startGame(
        defaultState.copy(screen = Screen.Update, menuVisible = true),
      )

    assertEquals(Screen.Game, next.screen)
    assertFalse(next.menuVisible)
  }

  @Test
  fun duplicateOpenOfTheCurrentScreenIsANoOp() {
    val onSettings = defaultState.copy(screen = Screen.Settings)
    val onUpdate = defaultState.copy(screen = Screen.Update)
    val onDiagnostics = defaultState.copy(screen = Screen.Diagnostics)

    assertEquals(onSettings, LauncherNavigationPolicy.openSettings(onSettings, Screen.Game))
    assertEquals(onUpdate, LauncherNavigationPolicy.openUpdate(onUpdate, Screen.Game))
    assertEquals(
      onDiagnostics,
      LauncherNavigationPolicy.openDiagnostics(onDiagnostics, Screen.Game),
    )
  }

  @Test
  fun invalidReturnDestinationIsRejectedWithoutStateChange() {
    assertEquals(
      defaultState,
      LauncherNavigationPolicy.openSettings(defaultState, Screen.Diagnostics),
    )
    assertEquals(
      defaultState,
      LauncherNavigationPolicy.openUpdate(defaultState, Screen.AddonManager),
    )
    assertEquals(
      defaultState,
      LauncherNavigationPolicy.openDiagnostics(defaultState, Screen.AddonManager),
    )
  }

  @Test
  fun addonManagerOpensFromAddonPreferencesAndBackReturnsToSettings() {
    val settings = defaultState.copy(screen = Screen.Settings, menuVisible = false)
    val opened = LauncherNavigationPolicy.openAddonManager(settings, Screen.Settings)

    assertEquals(Screen.AddonManager, opened.screen)
    assertFalse(opened.menuVisible)

    val back = LauncherNavigationPolicy.onBack(opened)
    val backButton = LauncherNavigationPolicy.popAddonManager(opened)

    assertEquals(Screen.Settings, back.screen)
    assertEquals(Screen.Settings, backButton.screen)
  }

  @Test
  fun addonManagerCanBeOpenedAgainAfterReturningToAddonPreferences() {
    val settings = defaultState.copy(screen = Screen.Settings)
    val firstOpen = LauncherNavigationPolicy.openAddonManager(settings, Screen.Settings)
    val returned = LauncherNavigationPolicy.popAddonManager(firstOpen)
    val secondOpen = LauncherNavigationPolicy.openAddonManager(returned, Screen.Settings)

    assertEquals(Screen.Settings, returned.screen)
    assertEquals(Screen.AddonManager, secondOpen.screen)
    assertFalse(secondOpen.menuVisible)
  }

  @Test
  fun addonManagerOnlyOpensFromSettings() {
    val fromGame = defaultState.copy(screen = Screen.Game)
    val fromUpdate = defaultState.copy(screen = Screen.Update)
    val fromSettings = defaultState.copy(screen = Screen.Settings)

    assertEquals(fromGame, LauncherNavigationPolicy.openAddonManager(fromGame, Screen.Settings))
    assertEquals(fromUpdate, LauncherNavigationPolicy.openAddonManager(fromUpdate, Screen.Settings))
    assertEquals(fromSettings, LauncherNavigationPolicy.openAddonManager(fromSettings, Screen.Game))
  }

  @Test
  fun disabledAddonSystemBlocksEveryAddonManagerOpen() {
    val settings = defaultState.copy(screen = Screen.Settings)
    val managerRoute =
      LauncherNavigationPolicy.openAddonManager(settings, Screen.Settings, addonsEnabled = false)

    assertEquals(settings, managerRoute)
    assertEquals(
      settings,
      LauncherNavigationPolicy.openAddonManager(
        managerRoute,
        Screen.Settings,
        addonsEnabled = false,
      ),
    )
  }

  @Test
  fun addonManagerIsLauncherChromeAndNotGameplay() {
    assertFalse(LauncherNavigationPolicy.isGameplay(Screen.AddonManager))
  }

  @Test
  fun settingsOpensOutsideGameplay() {
    val opened = LauncherNavigationPolicy.openSettings(defaultState, Screen.Game)

    assertTrue(LauncherNavigationPolicy.isGameplay(Screen.Game))
    assertFalse(LauncherNavigationPolicy.isGameplay(opened.screen))
  }
}

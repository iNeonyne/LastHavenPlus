package com.neonyne.lasthavenlauncher

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppWindowPolicyTest {
  @Test
  fun coldLaunchStartsWithImmersiveLauncherPolicy() {
    val initial = AppWindowPolicy.initialState()

    assertEquals(AppWindowUiState.Launcher, initial)
    assertFalse(AppWindowPolicy.systemBarsVisible(initial))
    assertFalse(AppWindowPolicy.keepScreenOn(initial))
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      AppWindowPolicy.orientation(initial),
    )
  }

  @Test
  fun everySurfaceRequestsLandscapeOrientation() {
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      AppWindowPolicy.orientation(AppWindowUiState.Launcher),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      AppWindowPolicy.orientation(AppWindowUiState.Gameplay),
    )
  }

  @Test
  fun keepAwakeAppliesToGameplaySurfacesOnly() {
    assertTrue(AppWindowPolicy.keepScreenOn(AppWindowUiState.Gameplay))
    assertFalse(AppWindowPolicy.keepScreenOn(AppWindowUiState.Launcher))
  }

  @Test
  fun keepAwakePreferenceCanDisableTheGameplayScreenFlag() {
    assertFalse(AppWindowPolicy.keepScreenOn(AppWindowUiState.Gameplay, enabled = false))
    assertFalse(AppWindowPolicy.keepScreenOn(AppWindowUiState.Launcher, enabled = true))
  }

  @Test
  fun systemBarsStayHiddenOnEverySurface() {
    assertFalse(AppWindowPolicy.systemBarsVisible(AppWindowUiState.Launcher))
    assertFalse(AppWindowPolicy.systemBarsVisible(AppWindowUiState.Gameplay))
    assertFalse(AppWindowPolicy.lightSystemBars(AppWindowUiState.Launcher))
    assertFalse(AppWindowPolicy.lightSystemBars(AppWindowUiState.Gameplay))
  }

  @Test
  fun everySurfaceIsImmersiveEdgeToEdge() {
    assertFalse(AppWindowPolicy.decorFitsSystemWindows(AppWindowUiState.Launcher))
    assertFalse(AppWindowPolicy.decorFitsSystemWindows(AppWindowUiState.Gameplay))
  }

  @Test
  fun navigationMappingCoversEverySurface() {
    assertEquals(AppWindowUiState.Launcher, AppWindowPolicy.fromNavigation(false))
    assertEquals(AppWindowUiState.Gameplay, AppWindowPolicy.fromNavigation(true))
  }

  @Test
  fun focusRegainReappliesImmersiveStateOnlyWhenFocused() {
    assertEquals(
      AppWindowUiState.Gameplay,
      AppWindowPolicy.onWindowFocus(AppWindowUiState.Gameplay, true),
    )
    assertEquals(
      AppWindowUiState.Launcher,
      AppWindowPolicy.onWindowFocus(AppWindowUiState.Launcher, true),
    )
    assertNull(AppWindowPolicy.onWindowFocus(AppWindowUiState.Gameplay, false))
    assertNull(AppWindowPolicy.onWindowFocus(null, true))
  }

  @Test
  fun resumeReappliesTheCurrentWindowState() {
    assertEquals(AppWindowUiState.Gameplay, AppWindowPolicy.onResume(AppWindowUiState.Gameplay))
    assertEquals(AppWindowUiState.Launcher, AppWindowPolicy.onResume(AppWindowUiState.Launcher))
    assertNull(AppWindowPolicy.onResume(null))
  }

  @Test
  fun insetsRevealWhileFocusedRestoresImmersiveImmediately() {
    assertEquals(
      AppWindowUiState.Gameplay,
      AppWindowPolicy.onInsetsChanged(
        AppWindowUiState.Gameplay,
        systemBarsVisible = true,
        hasFocus = true,
      ),
    )
    assertEquals(
      AppWindowUiState.Launcher,
      AppWindowPolicy.onInsetsChanged(
        AppWindowUiState.Launcher,
        systemBarsVisible = true,
        hasFocus = true,
      ),
    )
    assertNull(
      AppWindowPolicy.onInsetsChanged(
        AppWindowUiState.Gameplay,
        systemBarsVisible = true,
        hasFocus = false,
      ),
    )
    assertNull(
      AppWindowPolicy.onInsetsChanged(
        AppWindowUiState.Gameplay,
        systemBarsVisible = false,
        hasFocus = true,
      ),
    )
    assertNull(AppWindowPolicy.onInsetsChanged(null, systemBarsVisible = true, hasFocus = true))
  }

  @Test
  fun earlyExitDisposalKeepsImmersiveAndClearsKeepAwake() {
    val disposed = AppWindowUiState.Launcher
    assertFalse(AppWindowPolicy.keepScreenOn(disposed))
    assertFalse(AppWindowPolicy.systemBarsVisible(disposed))
    assertFalse(AppWindowPolicy.decorFitsSystemWindows(disposed))
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      AppWindowPolicy.orientation(disposed),
    )
  }

  @Test
  fun transientBarRevealsUseTheSharedDarkColor() {
    assertEquals((0xFF080D18).toInt(), AppWindowPolicy.systemBarColorArgb)
  }
}

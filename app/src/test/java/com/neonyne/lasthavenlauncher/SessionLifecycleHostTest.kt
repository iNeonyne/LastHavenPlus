package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SessionLifecycleHostTest {
  private class FakeSession {
    var closeCount = 0

    fun close() {
      closeCount += 1
    }
  }

  @Test
  fun `launcher destinations preserve the same session until composition disposal`() {
    val session = FakeSession()
    val host = CompositionSessionLifecycleHost<FakeSession> { it.close() }
    host.updateSession(session)

    var navigation = LauncherNavigationState(screen = Screen.Game)
    navigation = LauncherNavigationPolicy.openSettings(navigation, Screen.Game)
    host.updateSession(host.currentSession)
    navigation = LauncherNavigationPolicy.popToReturn(navigation)
    navigation = LauncherNavigationPolicy.openAddonManager(navigation, Screen.Game)
    host.updateSession(host.currentSession)
    navigation = LauncherNavigationPolicy.returnToGame(navigation)
    navigation = LauncherNavigationPolicy.openDiagnostics(navigation, Screen.Game)
    host.updateSession(host.currentSession)
    navigation = LauncherNavigationPolicy.popToReturn(navigation)
    navigation = LauncherNavigationPolicy.openUpdate(navigation, Screen.Game)
    host.updateSession(host.currentSession)
    navigation = LauncherNavigationPolicy.popToReturn(navigation)

    assertEquals(Screen.Game, navigation.screen)
    assertSame(session, host.currentSession)
    assertEquals(0, session.closeCount)

    host.dispose()
    assertEquals(1, session.closeCount)
    assertEquals(null, host.currentSession)
    host.dispose()
    assertEquals(1, session.closeCount)
  }

  @Test
  fun `replacing a session closes only the old identity and disposal closes the new one`() {
    val first = FakeSession()
    val second = FakeSession()
    val host = CompositionSessionLifecycleHost<FakeSession> { it.close() }

    host.updateSession(first)
    host.updateSession(first)
    assertEquals(0, first.closeCount)

    host.updateSession(second)
    assertEquals(1, first.closeCount)
    assertSame(second, host.currentSession)

    host.dispose()
    assertEquals(1, second.closeCount)
  }
}

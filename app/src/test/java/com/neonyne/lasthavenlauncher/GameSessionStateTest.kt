package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameSessionStateTest {
  private fun state(
    hasSession: Boolean = false,
    sessionOpen: Boolean = false,
    isLoading: Boolean = false,
    pageLoadFailed: Boolean = false,
    sessionCrashed: Boolean = false,
    hasLoadedGame: Boolean = false,
    hasCompletedLoad: Boolean = false,
  ): GameSessionUiState =
    GameSessionUiState(
      hasSession = hasSession,
      sessionOpen = sessionOpen,
      isLoading = isLoading,
      pageLoadFailed = pageLoadFailed,
      sessionCrashed = sessionCrashed,
      hasLoadedGame = hasLoadedGame,
      hasCompletedLoad = hasCompletedLoad,
    )

  @Test
  fun `decideStart creates a session when none exists`() {
    assertEquals(
      GameSessionStartDecision.CreateNewSession,
      GameSessionActions.decideStart(state()),
    )
  }

  @Test
  fun `decideStart reopens a closed session and loads the URL only if never loaded`() {
    assertEquals(
      GameSessionStartDecision.ReopenExisting(loadUri = true),
      GameSessionActions.decideStart(state(hasSession = true, hasLoadedGame = false)),
    )
    assertEquals(
      GameSessionStartDecision.ReopenExisting(loadUri = false),
      GameSessionActions.decideStart(state(hasSession = true, hasLoadedGame = true)),
    )
  }

  @Test
  fun `decideStart keeps a live open session`() {
    assertEquals(
      GameSessionStartDecision.KeepExisting,
      GameSessionActions.decideStart(state(hasSession = true, sessionOpen = true)),
    )
  }

  @Test
  fun `starting after process termination creates a fresh session`() {
    val crashed =
      state(hasSession = true, sessionOpen = false, hasLoadedGame = true)
        .copy(
          sessionCrashed = true,
        )

    assertEquals(
      GameSessionStartDecision.CreateNewSession,
      GameSessionActions.decideStart(crashed),
    )
  }

  @Test
  fun `reload navigates in the open session from idle loading and failed states`() {
    val idle = state(hasSession = true, sessionOpen = true, hasCompletedLoad = true)
    val firstLoad = idle.copy(isLoading = true, hasCompletedLoad = false)
    val failed = firstLoad.copy(isLoading = false, pageLoadFailed = true)
    for (state in listOf(idle, firstLoad, failed)) {
      assertEquals(GameSessionReloadDecision.ReloadInPlace, GameSessionActions.decideReload(state))
    }
  }

  @Test
  fun `decideReload reopens and loads a closed session`() {
    assertEquals(
      GameSessionReloadDecision.ReopenAndLoad,
      GameSessionActions.decideReload(state(hasSession = true, hasLoadedGame = true)),
    )
  }

  @Test
  fun `reload creates a session when missing and replaces a crashed session`() {
    for (state in listOf(state(), state(hasSession = true, sessionCrashed = true))) {
      assertEquals(
        GameSessionReloadDecision.CreateNewSession,
        GameSessionActions.decideReload(state),
      )
    }
  }

  @Test
  fun `navigation accepts approved first-party redirects only in current session generation`() {
    val attempt = GameNavigationAttempt(ALTERNATE_GAME_URL, sessionGeneration = 2)
    assertFalse(attempt.onPageStart(2, "https://example.com/"))
    assertFalse(attempt.onPageStart(1, ALTERNATE_GAME_URL))
    assertNull(attempt.onPageStop(2, success = true))
    assertTrue(attempt.onPageStart(2, DEFAULT_GAME_URL))
    assertEquals(true, attempt.onPageStop(2, success = true))
    assertEquals(GameNavigationStatus.Loaded, attempt.status)
  }

  @Test
  fun `duplicate reload preparation completion cannot submit a second navigation`() {
    val bridgeAttempt = GameReloadAttempt(DEFAULT_GAME_URL)
    assertTrue(bridgeAttempt.requestNavigation(2))
    assertFalse(bridgeAttempt.requestNavigation(2))
    val navigation = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 2)
    assertTrue(navigation.onPageStart(2, DEFAULT_GAME_URL))
    assertEquals(false, navigation.onPageStop(2, success = false))
    assertEquals(GameNavigationStatus.Failed, navigation.status)
    assertNull(navigation.onPageStop(2, success = true))
  }

  @Test
  fun `callbacks from a replaced session cannot complete the navigation`() {
    val attempt = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 2)
    assertFalse(attempt.onPageStart(1, DEFAULT_GAME_URL))
    assertNull(attempt.onPageStop(1, success = true))
    assertTrue(attempt.onPageStart(2, DEFAULT_GAME_URL))
    assertNull(attempt.onPageStop(1, success = false))
    assertEquals(true, attempt.onPageStop(2, success = true))
  }

  @Test
  fun `navigation timeout is terminal and ignores late progress callbacks`() {
    var now = 100L
    val attempt = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 4) { now }
    assertTrue(attempt.onPageStart(4, DEFAULT_GAME_URL))
    now += 30_000L
    assertTrue(attempt.timeout())
    assertEquals(GameNavigationStatus.TimedOut, attempt.status)
    assertFalse(attempt.onPageStart(4, DEFAULT_GAME_URL))
    assertNull(attempt.onPageStop(4, success = true))
    assertFalse(attempt.timeout())

    val retry = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 4) { now }
    assertTrue(retry.id != attempt.id)
    assertTrue(retry.onPageStart(4, DEFAULT_GAME_URL))
    assertEquals(true, retry.onPageStop(4, success = true))
    assertEquals(GameNavigationStatus.Loaded, retry.status)
  }

  @Test
  fun `unmatched failed page stop fails a pending navigation without waiting for the timeout`() {
    var now = 100L
    val attempt = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 4) { now }
    assertEquals(false, attempt.onUnmatchedPageStop(success = false))
    assertEquals(GameNavigationStatus.Failed, attempt.status)
    now += 30_000L
    assertFalse(attempt.onPageStart(4, DEFAULT_GAME_URL))
    assertNull(attempt.onPageStop(4, success = true))
    assertFalse(attempt.timeout())
  }

  @Test
  fun `unmatched successful page stop keeps the navigation pending`() {
    val attempt = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 4)
    assertNull(attempt.onUnmatchedPageStop(success = true))
    assertEquals(GameNavigationStatus.Pending, attempt.status)
    assertTrue(attempt.onPageStart(4, DEFAULT_GAME_URL))
    assertEquals(true, attempt.onPageStop(4, success = true))
  }

  @Test
  fun `unmatched page stop cannot resurrect a terminal attempt`() {
    val attempt = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 4)
    assertTrue(attempt.onPageStart(4, DEFAULT_GAME_URL))
    assertTrue(attempt.cancel())
    assertNull(attempt.onUnmatchedPageStop(success = false))
    assertEquals(GameNavigationStatus.Cancelled, attempt.status)
  }

  @Test
  fun `cancelled navigation ignores late callbacks and a replacement gets a new identity`() {
    val cancelled = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 5)
    assertTrue(cancelled.onPageStart(5, DEFAULT_GAME_URL))
    assertTrue(cancelled.cancel())
    assertFalse(cancelled.onPageStart(5, DEFAULT_GAME_URL))
    val replacement = GameNavigationAttempt(DEFAULT_GAME_URL, sessionGeneration = 5)
    assertTrue(replacement.id != cancelled.id)
    assertTrue(replacement.onPageStart(5, DEFAULT_GAME_URL))
    assertEquals(true, replacement.onPageStop(5, success = true))
  }

  @Test
  fun `explicit reload shows loading even after a previous failure or successful load`() {
    assertEquals(
      GameLoadPresentation.LoadingGame,
      state(hasSession = true, pageLoadFailed = true).copy(reloadInProgress = true).presentation,
    )
    assertEquals(
      GameLoadPresentation.LoadingGame,
      state(hasSession = true, hasCompletedLoad = true).copy(reloadInProgress = true).presentation,
    )
  }

  @Test
  fun `decideGameUrlChange navigates an open session in place`() {
    assertEquals(
      GameSessionUrlChangeDecision.LoadInPlace,
      GameSessionActions.decideGameUrlChange(state(hasSession = true, sessionOpen = true)),
    )
  }

  @Test
  fun `decideGameUrlChange reopens a closed session`() {
    assertEquals(
      GameSessionUrlChangeDecision.ReopenAndLoad,
      GameSessionActions.decideGameUrlChange(state(hasSession = true, sessionOpen = false)),
    )
  }

  @Test
  fun `decideGameUrlChange does nothing when no session exists`() {
    assertEquals(GameSessionUrlChangeDecision.Noop, GameSessionActions.decideGameUrlChange(state()))
  }

  @Test
  fun `addon notice follows top-level navigation away from and back to play`() {
    var current = state(hasSession = true, sessionOpen = true)
    val navigation =
      listOf(
        "https://lasthavens.com/play" to false,
        "https://lasthavens.com/play/help" to true,
        "https://auth.lasthavens.com/play" to true,
        "https://alt.lasthavens.com/play/?server=alt#resume" to false,
        "https://alt.lasthavens.com/" to true,
        "https://lasthavens.com/play" to false,
      )
    for ((url, showsNotice) in navigation) {
      current = GameSessionActions.onLocationChange(current, url)
      assertEquals(url, showsNotice, current.showAddonRuntimeNotice)
    }
  }

  @Test
  fun `addon notice is cleared when there is no permitted game page`() {
    val restrictedPage =
      GameSessionActions.onLocationChange(
        state(hasSession = true, sessionOpen = true),
        "https://lasthavens.com/help",
      )
    assertTrue(restrictedPage.showAddonRuntimeNotice)
    for (url in listOf(null, "about:blank", "https://example.com/play")) {
      assertFalse(GameSessionActions.onLocationChange(restrictedPage, url).showAddonRuntimeNotice)
    }
    assertFalse(GameSessionActions.onProcessFailure(restrictedPage).showAddonRuntimeNotice)
    assertFalse(GameSessionActions.onSessionReset(restrictedPage).showAddonRuntimeNotice)
  }

  @Test
  fun `onPageStart marks loading and supersedes prior failures`() {
    val next =
      GameSessionActions.onPageStart(
        state(pageLoadFailed = true, sessionCrashed = false, hasCompletedLoad = true),
      )
    assertTrue(next.isLoading)
    assertFalse(next.pageLoadFailed)
    assertFalse(next.sessionCrashed)
    assertTrue(next.hasCompletedLoad)
  }

  @Test
  fun `onPageStop success completes the load`() {
    val next =
      GameSessionActions.onPageStop(state(isLoading = true, pageLoadFailed = true), success = true)
    assertFalse(next.isLoading)
    assertFalse(next.pageLoadFailed)
    assertFalse(next.sessionCrashed)
    assertTrue(next.hasCompletedLoad)
  }

  @Test
  fun `onPageStop failure keeps a prior process failure and does not complete the load`() {
    val next =
      GameSessionActions.onPageStop(state(isLoading = true, sessionCrashed = true), success = false)
    assertFalse(next.isLoading)
    assertTrue(next.pageLoadFailed)
    assertTrue(next.sessionCrashed)
    assertFalse(next.hasCompletedLoad)
  }

  @Test
  fun `onProcessFailure supersedes loading and navigation failure`() {
    val next = GameSessionActions.onProcessFailure(state(isLoading = true, pageLoadFailed = true))
    assertFalse(next.isLoading)
    assertFalse(next.pageLoadFailed)
    assertTrue(next.sessionCrashed)
  }

  @Test
  fun `process termination replaces loading and loaded presentations`() {
    val loading = state(hasSession = true, sessionOpen = true, isLoading = true)
    val loaded = state(hasSession = true, sessionOpen = true, hasCompletedLoad = true)
    for (before in listOf(loading, loaded)) {
      val crashed = GameSessionActions.onProcessFailure(before)
      assertTrue(crashed.sessionCrashed)
      assertFalse(crashed.isLoading)
      assertEquals(GameLoadPresentation.RendererFailure, crashed.presentation)
    }
  }

  @Test
  fun `onLoadRequested records the first game load`() {
    assertTrue(GameSessionActions.onLoadRequested(state()).hasLoadedGame)
  }

  @Test
  fun `onReloadCleared clears load failure flags`() {
    val next =
      GameSessionActions.onReloadCleared(state(pageLoadFailed = true, sessionCrashed = true))
    assertFalse(next.pageLoadFailed)
    assertFalse(next.sessionCrashed)
  }

  @Test
  fun `onSessionReset drops all load and crash progress`() {
    val next =
      GameSessionActions.onSessionReset(
        state(
          isLoading = true,
          pageLoadFailed = true,
          sessionCrashed = true,
          hasLoadedGame = true,
          hasCompletedLoad = true,
        ),
      )
    assertFalse(next.isLoading)
    assertFalse(next.pageLoadFailed)
    assertFalse(next.sessionCrashed)
    assertFalse(next.hasLoadedGame)
    assertFalse(next.hasCompletedLoad)
  }

  @Test
  fun `automatic process recovery uses bounded increasing backoff`() {
    assertEquals(1_000L, GameProcessRecoveryPolicy.delayMillis(1))
    assertEquals(2_500L, GameProcessRecoveryPolicy.delayMillis(2))
    assertNull(GameProcessRecoveryPolicy.delayMillis(3))
    assertNull(GameProcessRecoveryPolicy.delayMillis(0))
    assertEquals(2, GameProcessRecoveryPolicy.MAX_AUTOMATIC_ATTEMPTS)
  }

  @Test
  fun `presentation follows the GameLoadPolicy classification`() {
    assertEquals(GameLoadPresentation.Preparing, state().presentation)
    assertEquals(
      GameLoadPresentation.LoadingGame,
      state(hasSession = true, sessionOpen = true, isLoading = true).presentation,
    )
    assertEquals(
      GameLoadPresentation.RecoverableFailure,
      state(hasSession = true, sessionOpen = true, pageLoadFailed = true).presentation,
    )
    assertEquals(
      GameLoadPresentation.RendererFailure,
      state(hasSession = true, sessionOpen = true, sessionCrashed = true).presentation,
    )
    assertEquals(
      GameLoadPresentation.Game,
      state(hasSession = true, sessionOpen = true, hasCompletedLoad = true).presentation,
    )
  }

  @Test
  fun `process failure wins over navigation failure in presentation`() {
    assertEquals(
      GameLoadPresentation.RendererFailure,
      state(hasSession = true, sessionOpen = true, pageLoadFailed = true, sessionCrashed = true)
        .presentation,
    )
  }

  @Test
  fun `onLoadError records the category and code`() {
    val recorded =
      GameSessionActions.onLoadError(state(), GameLoadErrorCategory.Network, code = 215)
    assertEquals(GameLoadErrorCategory.Network, recorded.loadErrorCategory)
    assertEquals(215, recorded.loadErrorCode)
  }

  @Test
  fun `page start and successful page stop clear the recorded load error`() {
    val failed = GameSessionActions.onLoadError(state(), GameLoadErrorCategory.Security, 10)
    val restarted = GameSessionActions.onPageStart(failed)
    assertNull(restarted.loadErrorCategory)
    assertNull(restarted.loadErrorCode)
    val stopped = GameSessionActions.onPageStop(failed, success = true)
    assertNull(stopped.loadErrorCategory)
    assertNull(stopped.loadErrorCode)
  }

  @Test
  fun `failed page stop preserves the recorded load error`() {
    val failed = GameSessionActions.onLoadError(state(), GameLoadErrorCategory.Network, 215)
    val stopped = GameSessionActions.onPageStop(failed, success = false)
    assertEquals(GameLoadErrorCategory.Network, stopped.loadErrorCategory)
    assertEquals(215, stopped.loadErrorCode)
  }

  @Test
  fun `process failure reload clearing and session reset clear the recorded load error`() {
    val failed = GameSessionActions.onLoadError(state(), GameLoadErrorCategory.Server, 7)
    assertNull(GameSessionActions.onProcessFailure(failed).loadErrorCategory)
    assertNull(GameSessionActions.onReloadCleared(failed).loadErrorCode)
    assertNull(GameSessionActions.onSessionReset(failed).loadErrorCode)
  }
}

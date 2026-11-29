package com.neonyne.lasthavenlauncher

/**
 * Rejects stale GeckoView callbacks from a replaced game session (issue #218). The controller
 * advances the generation every time a new session is created; delegates capture the generation
 * active at attach time and each callback is accepted only while that generation is still current.
 */
class GameSessionCallbackGate(initialGeneration: Int = 0) {
  private var currentGeneration: Int = initialGeneration

  val generation: Int
    get() = currentGeneration

  /** Registers a replacement session and returns its callback generation. */
  fun advance(): Int = ++currentGeneration

  /** True only for callbacks that belong to the current session generation. */
  fun accepts(callbackGeneration: Int): Boolean = callbackGeneration == currentGeneration
}

/**
 * Immutable snapshot of the game-session state rendered by the composition root.
 * [hasSession]/[sessionOpen] mirror the live GeckoSession; the remaining fields mirror the
 * GeckoView load/process signals observed so far.
 */
data class GameSessionUiState(
  val hasSession: Boolean,
  val sessionOpen: Boolean,
  val isLoading: Boolean,
  val pageLoadFailed: Boolean,
  val sessionCrashed: Boolean,
  val hasLoadedGame: Boolean,
  val hasCompletedLoad: Boolean,
  val reloadInProgress: Boolean = false,
  val showAddonRuntimeNotice: Boolean = false,
  val loadErrorCategory: GameLoadErrorCategory? = null,
  val loadErrorCode: Int? = null,
) {
  /** The single launcher-owned presentation shown on the game screen. */
  val presentation: GameLoadPresentation
    get() =
      if (reloadInProgress) GameLoadPresentation.LoadingGame
      else
        GameLoadPolicy.resolve(
          hasSession = hasSession,
          isLoading = isLoading,
          hasCompletedLoad = hasCompletedLoad,
          failure = GameLoadPolicy.failure(sessionCrashed, pageLoadFailed),
        )
}

/** What startGame must do with the current session. */
sealed interface GameSessionStartDecision {
  /** No session exists yet; create it, open it, attach delegates and load the game URL. */
  data object CreateNewSession : GameSessionStartDecision

  /** A session exists but is closed; re-open it, loading the game URL only if never loaded. */
  data class ReopenExisting(val loadUri: Boolean) : GameSessionStartDecision

  /** A live open session already exists; only navigation must change. */
  data object KeepExisting : GameSessionStartDecision
}

/** What reload must do with the current session. */
sealed interface GameSessionReloadDecision {
  /** Navigate the existing open session to the selected URL. */
  data object ReloadInPlace : GameSessionReloadDecision

  /** The session exists but is closed; re-open it and load the game URL again. */
  data object ReopenAndLoad : GameSessionReloadDecision

  /** Create a session when absent or after a content-process failure. */
  data object CreateNewSession : GameSessionReloadDecision
}

/** What changing the configured game URL must do with the current session. */
sealed interface GameSessionUrlChangeDecision {
  /** Navigate the existing open session to the selected URL. */
  data object LoadInPlace : GameSessionUrlChangeDecision

  /** Re-open the existing closed session and navigate to the selected URL. */
  data object ReopenAndLoad : GameSessionUrlChangeDecision

  /** No session exists; the saved preference will be used when Play creates one. */
  data object Noop : GameSessionUrlChangeDecision
}

/**
 * Pure decision and transition rules for the game session lifecycle. The controller applies these
 * rules; they carry no Android or GeckoView references so they can be tested on the JVM.
 */
object GameSessionActions {
  fun decideStart(state: GameSessionUiState): GameSessionStartDecision =
    when {
      !state.hasSession || state.sessionCrashed -> GameSessionStartDecision.CreateNewSession
      !state.sessionOpen -> GameSessionStartDecision.ReopenExisting(loadUri = !state.hasLoadedGame)
      else -> GameSessionStartDecision.KeepExisting
    }

  fun decideReload(state: GameSessionUiState): GameSessionReloadDecision =
    when {
      !state.hasSession || state.sessionCrashed -> GameSessionReloadDecision.CreateNewSession
      state.sessionOpen -> GameSessionReloadDecision.ReloadInPlace
      else -> GameSessionReloadDecision.ReopenAndLoad
    }

  fun decideGameUrlChange(state: GameSessionUiState): GameSessionUrlChangeDecision =
    when {
      !state.hasSession -> GameSessionUrlChangeDecision.Noop
      state.sessionOpen -> GameSessionUrlChangeDecision.LoadInPlace
      else -> GameSessionUrlChangeDecision.ReopenAndLoad
    }

  /** Reports permitted game pages outside the addon runtime's supported URLs. */
  fun onLocationChange(state: GameSessionUiState, url: String?): GameSessionUiState =
    state.copy(
      showAddonRuntimeNotice =
        url != null && GameNavigationPolicy.allows(url) && !AddonRuntimeOriginPolicy.allows(url),
    )

  /** A page load started; any prior failure signal is superseded. */
  fun onPageStart(state: GameSessionUiState): GameSessionUiState =
    state.copy(
      isLoading = true,
      pageLoadFailed = false,
      sessionCrashed = false,
      loadErrorCategory = null,
      loadErrorCode = null,
    )

  fun onPageStop(state: GameSessionUiState, success: Boolean): GameSessionUiState =
    if (success) {
      state.copy(
        isLoading = false,
        pageLoadFailed = false,
        sessionCrashed = false,
        hasCompletedLoad = true,
        loadErrorCategory = null,
        loadErrorCode = null,
      )
    } else {
      state.copy(isLoading = false, pageLoadFailed = true)
    }

  /**
   * The GeckoView content process crashed or was killed. A process failure supersedes any in-flight
   * page load so the renderer-failure presentation wins over loading.
   */
  fun onProcessFailure(state: GameSessionUiState): GameSessionUiState =
    state.copy(
      isLoading = false,
      pageLoadFailed = false,
      sessionCrashed = true,
      showAddonRuntimeNotice = false,
      loadErrorCategory = null,
      loadErrorCode = null,
    )

  fun onLoadRequested(state: GameSessionUiState): GameSessionUiState =
    state.copy(hasLoadedGame = true)

  /** Records the coarse category and numeric code of a GeckoView load error (issue #12). */
  fun onLoadError(
    state: GameSessionUiState,
    category: GameLoadErrorCategory,
    code: Int,
  ): GameSessionUiState = state.copy(loadErrorCategory = category, loadErrorCode = code)

  fun onReloadCleared(state: GameSessionUiState): GameSessionUiState =
    state.copy(
      pageLoadFailed = false,
      sessionCrashed = false,
      loadErrorCategory = null,
      loadErrorCode = null,
    )

  /** Drops all load/crash progress before a crash-restore recreate. */
  fun onSessionReset(state: GameSessionUiState): GameSessionUiState =
    state.copy(
      isLoading = false,
      pageLoadFailed = false,
      sessionCrashed = false,
      hasLoadedGame = false,
      hasCompletedLoad = false,
      showAddonRuntimeNotice = false,
      loadErrorCategory = null,
      loadErrorCode = null,
    )
}

/** Terminal state for one top-level GeckoView navigation attempt. */
internal enum class GameNavigationStatus {
  Pending,
  Started,
  Loaded,
  Failed,
  Cancelled,
  TimedOut,
}

/**
 * Correlates one requested top-level navigation with GeckoView progress callbacks. GeckoView's
 * ProgressDelegate does not expose a request ID, so correlation uses the session generation and
 * requested URL; the UUID is used for local diagnostics and timeout ownership, never for URLs.
 */
internal class GameNavigationAttempt(
  private val url: String,
  private val sessionGeneration: Int,
  private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) {
  val id: String = java.util.UUID.randomUUID().toString()
  private val startedAt = now()
  var status: GameNavigationStatus = GameNavigationStatus.Pending
    private set

  val elapsedMs: Long
    get() = (now() - startedAt).coerceAtLeast(0L)

  fun onPageStart(generation: Int, url: String): Boolean {
    if (status != GameNavigationStatus.Pending) return false
    if (
      generation != sessionGeneration ||
        !GameNavigationPolicy.matchesRequestedNavigation(this.url, url)
    ) {
      return false
    }
    status = GameNavigationStatus.Started
    return true
  }

  fun onPageStop(generation: Int, success: Boolean): Boolean? {
    if (status != GameNavigationStatus.Started || generation != sessionGeneration) {
      return null
    }
    status = if (success) GameNavigationStatus.Loaded else GameNavigationStatus.Failed
    return success
  }

  /**
   * Terminal decision for a page stop that was never matched by [onPageStart]: a failed stop
   * cannot be followed by a started load, so the attempt fails instead of waiting for its
   * timeout; a successful stop stays pending so a late stop from a previous navigation cannot
   * falsely complete this attempt. Returns null when the attempt must keep waiting.
   */
  fun onUnmatchedPageStop(success: Boolean): Boolean? =
    if (success) null else if (finish(GameNavigationStatus.Failed)) false else null

  fun timeout(): Boolean = finish(GameNavigationStatus.TimedOut)

  fun cancel(): Boolean = finish(GameNavigationStatus.Cancelled)

  fun fail(): Boolean = finish(GameNavigationStatus.Failed)

  private fun finish(next: GameNavigationStatus): Boolean {
    if (
      status == GameNavigationStatus.Loaded ||
        status == GameNavigationStatus.Failed ||
        status == GameNavigationStatus.Cancelled ||
        status == GameNavigationStatus.TimedOut
    ) {
      return false
    }
    status = next
    return true
  }

  fun diagnostic(label: String): String = "Navigation $id +${elapsedMs}ms | $label"
}

/** Coalesces duplicate reload taps while addon bridge preparation is in flight. */
internal class GameReloadAttempt(val url: String) {
  private var navigationGeneration: Int? = null

  val navigationRequested: Boolean
    get() = navigationGeneration != null

  fun requestNavigation(generation: Int): Boolean {
    if (navigationRequested) return false
    navigationGeneration = generation
    return true
  }
}

/** Bounded automatic retries after GeckoView reports a content-process crash or kill. */
internal object GameProcessRecoveryPolicy {
  const val MAX_AUTOMATIC_ATTEMPTS = 2

  fun delayMillis(attempt: Int): Long? =
    when (attempt) {
      1 -> 1_000L
      2 -> 2_500L
      else -> null
    }
}

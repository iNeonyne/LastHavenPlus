package com.neonyne.lasthavenlauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebRequestError

private const val TAG = "LastHavenLauncher"
private const val RELOAD_TIMEOUT_MS = 30_000L

/**
 * Owns the GeckoView game session lifecycle: lazy runtime acquisition, session creation/open,
 * reload and crash restore, plus the load/crash state exposed to Compose as [uiState].
 *
 * Session ownership and close conditions: the controller never closes a session itself. The
 * composition root's keep-alive effect closes a session only when the controller replaces it (crash
 * restore) or when the owning composition leaves. Navigating to launcher destinations detaches the
 * view but must never close the live session.
 *
 * The runtime stays lazy, main-thread and process-scoped via [GeckoRuntimeProvider]; it is not
 * created at Application startup.
 */
@MainThread
class GameSessionController {
  var session: GeckoSession? by mutableStateOf(null)
    private set

  private val startup = StartupDiagnostics(android.os.SystemClock::elapsedRealtime)

  internal fun recordDiagnostic(context: Context, detail: String) {
    startup.pageDetail(detail)?.let { Diagnostics.error(context, TAG, it) }
  }

  private var runtime: GeckoRuntime? = null
  private val callbackGate = GameSessionCallbackGate()
  private val handler = Handler(Looper.getMainLooper())
  private var reloadAttempt by mutableStateOf<GameReloadAttempt?>(null)
  private var navigationAttempt by mutableStateOf<GameNavigationAttempt?>(null)
  private var lastNavigationAttemptId: String? = null
  private var reloadTimeout: Runnable? = null
  private var navigationTimeout: Runnable? = null
  private var ignoreLateNavigationCallbacks = false
  private var processRecoveryTimeout: Runnable? = null
  private var processRecoveryAction: (() -> Unit)? = null
  private var processRecoveryAttempts = 0
  private var onReloadSuccess: (() -> Unit)? = null
  private var isLoading by mutableStateOf(false)
  private var pageLoadFailed by mutableStateOf(false)
  private var sessionCrashed by mutableStateOf(false)
  private var hasLoadedGame by mutableStateOf(false)
  private var hasCompletedLoad by mutableStateOf(false)
  private var showAddonRuntimeNotice by mutableStateOf(false)
  private var loadErrorCategory by mutableStateOf<GameLoadErrorCategory?>(null)
  private var loadErrorCode by mutableStateOf<Int?>(null)

  val uiState: GameSessionUiState
    get() = currentState()

  fun startGame(
    context: Context,
    gameUrl: String,
    onSessionReady: (GeckoSession) -> Unit = {},
  ) {
    if (reloadAttempt != null || navigationAttempt != null) return
    when (val decision = GameSessionActions.decideStart(uiState)) {
      GameSessionStartDecision.CreateNewSession -> {
        val gameSession = createSession(context)
        onSessionReady(gameSession)
        beginNavigation(context, gameUrl) { gameSession.loadUri(gameUrl) }
      }
      is GameSessionStartDecision.ReopenExisting -> {
        val gameSession = session ?: return
        gameSession.open(obtainRuntime(context))
        onSessionReady(gameSession)
        if (decision.loadUri) {
          beginNavigation(context, gameUrl) { gameSession.loadUri(gameUrl) }
        }
      }
      GameSessionStartDecision.KeepExisting -> Unit
    }
  }

  /** Coalesce taps from the start of bridge preparation through navigation completion. */
  internal fun reloadGame(
    context: Context,
    gameUrl: String,
    prepareBridge: ((Boolean) -> Unit) -> Unit,
    onSessionReady: (GeckoSession) -> Unit,
    onSuccess: (Boolean) -> Unit,
  ) {
    processRecoveryTimeout?.let(handler::removeCallbacks)
    processRecoveryTimeout = null
    if (reloadAttempt != null || navigationAttempt != null) return
    val attempt = GameReloadAttempt(gameUrl)
    reloadAttempt = attempt

    scheduleReloadTimeout {
      Diagnostics.warn(context, TAG, "GeckoView reload bridge preparation timed out")
      navigateReload(context, attempt, onSessionReady) { onSuccess(false) }
    }
    prepareBridge { refreshed ->
      navigateReload(context, attempt, onSessionReady) { onSuccess(refreshed) }
    }
  }

  private fun scheduleReloadTimeout(action: () -> Unit) {
    reloadTimeout?.let(handler::removeCallbacks)
    val timeout = Runnable { action() }
    reloadTimeout = timeout
    handler.postDelayed(timeout, RELOAD_TIMEOUT_MS)
  }

  private fun navigateReload(
    context: Context,
    attempt: GameReloadAttempt,
    onSessionReady: (GeckoSession) -> Unit,
    onSuccess: () -> Unit,
  ) {
    // Bridge installation and snapshot work can outlive a timeout, URL change or disposal.
    if (reloadAttempt !== attempt || attempt.navigationRequested || navigationAttempt != null) {
      return
    }
    reloadTimeout?.let(handler::removeCallbacks)
    reloadTimeout = null
    try {
      val decision = GameSessionActions.decideReload(uiState)
      val gameSession =
        when (decision) {
          GameSessionReloadDecision.ReloadInPlace -> checkNotNull(session)
          GameSessionReloadDecision.ReopenAndLoad ->
            checkNotNull(session).also { it.open(obtainRuntime(context)) }
          GameSessionReloadDecision.CreateNewSession -> createSession(context)
        }
      onSessionReady(gameSession)
      onReloadSuccess = onSuccess
      attempt.requestNavigation(callbackGate.generation)
      // Stop an earlier document load only for an explicit reload; timeout never destroys a
      // session.
      if (decision == GameSessionReloadDecision.ReloadInPlace) gameSession.stop()
      beginNavigation(context, attempt.url) {
        gameSession.load(
          GeckoSession.Loader()
            .uri(attempt.url)
            .flags(GeckoSession.LOAD_FLAGS_BYPASS_CACHE or GeckoSession.LOAD_FLAGS_REPLACE_HISTORY),
        )
      }
      Diagnostics.info(context, TAG, "GeckoView reload requested")
    } catch (error: RuntimeException) {
      failReload(context, "could not request navigation (${error.javaClass.simpleName})")
    }
  }

  internal fun cancelReload(markFailure: Boolean = true) {
    val cancelledNavigation = navigationAttempt
    reloadTimeout?.let(handler::removeCallbacks)
    reloadTimeout = null
    navigationTimeout?.let(handler::removeCallbacks)
    navigationTimeout = null
    if (cancelledNavigation != null) ignoreLateNavigationCallbacks = true
    cancelledNavigation?.cancel()
    navigationAttempt = null
    onReloadSuccess = null
    reloadAttempt = null
    if (cancelledNavigation != null && markFailure) {
      transition { GameSessionActions.onPageStop(it, success = false) }
    }
  }

  internal fun setProcessRecoveryAction(action: () -> Unit) {
    processRecoveryAction = action
  }

  internal fun dispose() {
    cancelReload()
    processRecoveryTimeout?.let(handler::removeCallbacks)
    processRecoveryTimeout = null
    processRecoveryAction = null
  }

  private fun beginNavigation(
    context: Context,
    gameUrl: String,
    request: () -> Unit,
  ) {
    val attempt = GameNavigationAttempt(gameUrl, callbackGate.generation)
    ignoreLateNavigationCallbacks = false
    navigationAttempt = attempt
    lastNavigationAttemptId = attempt.id
    val timeout = Runnable {
      if (navigationAttempt === attempt && attempt.timeout()) {
        navigationAttempt = null
        navigationTimeout = null
        ignoreLateNavigationCallbacks = true
        reloadTimeout?.let(handler::removeCallbacks)
        reloadTimeout = null
        reloadAttempt = null
        onReloadSuccess = null
        transition { GameSessionActions.onPageStop(it, success = false) }
        Diagnostics.warn(context, TAG, attempt.diagnostic("navigation timed out"))
      }
    }
    navigationTimeout?.let(handler::removeCallbacks)
    navigationTimeout = timeout
    handler.postDelayed(timeout, RELOAD_TIMEOUT_MS)
    try {
      request()
      transition(GameSessionActions::onLoadRequested)
      Diagnostics.info(context, TAG, attempt.diagnostic("navigation requested"))
    } catch (error: RuntimeException) {
      if (attempt.fail()) {
        handler.removeCallbacks(timeout)
        navigationTimeout = null
        navigationAttempt = null
        ignoreLateNavigationCallbacks = true
        if (reloadAttempt != null) {
          reloadTimeout?.let(handler::removeCallbacks)
          reloadTimeout = null
          reloadAttempt = null
          onReloadSuccess = null
        }
        transition { GameSessionActions.onPageStop(it, success = false) }
        Diagnostics.warn(
          context,
          TAG,
          attempt.diagnostic("navigation request failed (" + error.javaClass.simpleName + ")"),
        )
      }
    }
  }

  /** Terminates the active navigation attempt and clears every reload bookkeeping field. */
  private fun completeNavigation(
    context: Context,
    attempt: GameNavigationAttempt,
    succeeded: Boolean,
  ) {
    navigationTimeout?.let(handler::removeCallbacks)
    navigationTimeout = null
    navigationAttempt = null
    if (!succeeded) ignoreLateNavigationCallbacks = true
    val completed = onReloadSuccess
    reloadTimeout?.let(handler::removeCallbacks)
    reloadTimeout = null
    reloadAttempt = null
    onReloadSuccess = null
    transition { GameSessionActions.onPageStop(it, succeeded) }
    if (succeeded) {
      processRecoveryAttempts = 0
      ignoreLateNavigationCallbacks = false
      Diagnostics.info(context, TAG, attempt.diagnostic("navigation completed"))
      completed?.invoke()
    } else {
      Diagnostics.warn(context, TAG, attempt.diagnostic("navigation failed"))
    }
  }

  private fun failReload(context: Context, reason: String) {
    val attempt = navigationAttempt
    attempt?.fail()
    cancelReload()
    transition { GameSessionActions.onPageStop(it, success = false) }
    Diagnostics.warn(
      context,
      TAG,
      attempt?.diagnostic("reload failed: $reason") ?: "GeckoView reload failed: $reason",
    )
  }

  /** Navigate the existing GeckoSession to a newly selected game server without replacing it. */
  fun loadGameUrl(context: Context, gameUrl: String) {
    // Restore will use the new selection when it replaces the crashed session.
    if (sessionCrashed) return
    val gameSession = session ?: return
    if (reloadAttempt != null || navigationAttempt != null) return
    when (GameSessionActions.decideGameUrlChange(uiState)) {
      GameSessionUrlChangeDecision.LoadInPlace -> {
        transition(GameSessionActions::onReloadCleared)
        gameSession.stop()
        beginNavigation(context, gameUrl) { gameSession.loadUri(gameUrl) }
      }
      GameSessionUrlChangeDecision.ReopenAndLoad -> {
        gameSession.open(obtainRuntime(context))
        transition(GameSessionActions::onReloadCleared)
        gameSession.stop()
        beginNavigation(context, gameUrl) { gameSession.loadUri(gameUrl) }
      }
      GameSessionUrlChangeDecision.Noop -> Unit
    }
  }

  private fun createSession(context: Context): GeckoSession {
    val gameRuntime = obtainRuntime(context)
    val gameSession = GeckoSession()
    val callbackGeneration = callbackGate.advance()
    lastNavigationAttemptId = null
    setupGeckoDelegates(gameSession, context, callbackGeneration)
    gameSession.open(gameRuntime)
    session = gameSession
    transition(GameSessionActions::onSessionReset)
    return gameSession
  }

  private fun obtainRuntime(context: Context): GeckoRuntime =
    runtime ?: GeckoRuntimeProvider.get(context).also { runtime = it }

  private fun currentState(): GameSessionUiState =
    GameSessionUiState(
      hasSession = session != null,
      sessionOpen = session?.isOpen() == true,
      isLoading = isLoading,
      pageLoadFailed = pageLoadFailed,
      sessionCrashed = sessionCrashed,
      hasLoadedGame = hasLoadedGame,
      hasCompletedLoad = hasCompletedLoad,
      reloadInProgress = reloadAttempt != null || navigationAttempt != null,
      showAddonRuntimeNotice = showAddonRuntimeNotice,
      loadErrorCategory = loadErrorCategory,
      loadErrorCode = loadErrorCode,
    )

  private fun transition(transform: (GameSessionUiState) -> GameSessionUiState) {
    val next = transform(currentState())
    isLoading = next.isLoading
    pageLoadFailed = next.pageLoadFailed
    sessionCrashed = next.sessionCrashed
    hasLoadedGame = next.hasLoadedGame
    hasCompletedLoad = next.hasCompletedLoad
    showAddonRuntimeNotice = next.showAddonRuntimeNotice
    loadErrorCategory = next.loadErrorCategory
    loadErrorCode = next.loadErrorCode
  }

  private fun handleProcessFailure(context: Context, message: String) {
    if (sessionCrashed) return
    val activeAttempt = navigationAttempt
    activeAttempt?.fail()
    if (reloadAttempt != null || activeAttempt != null) cancelReload()
    val navigationContext = activeAttempt?.id ?: lastNavigationAttemptId
    val navigationPrefix = navigationContext?.let { "Navigation $it | " }.orEmpty()
    Diagnostics.warn(
      context,
      TAG,
      activeAttempt?.diagnostic("content process failure")
        ?: navigationPrefix + "GeckoView content process failure",
    )
    transition(GameSessionActions::onProcessFailure)
    Diagnostics.error(
      context,
      TAG,
      activeAttempt?.diagnostic(message) ?: navigationPrefix + message,
    )
    scheduleProcessRecovery(context)
  }

  private fun scheduleProcessRecovery(context: Context) {
    val nextAttempt = processRecoveryAttempts + 1
    val delayMillis = GameProcessRecoveryPolicy.delayMillis(nextAttempt) ?: return
    if (processRecoveryAction == null) return
    processRecoveryAttempts = nextAttempt
    val timeout = Runnable {
      processRecoveryTimeout = null
      if (!sessionCrashed) return@Runnable
      val recover = processRecoveryAction ?: return@Runnable
      Diagnostics.warn(
        context,
        TAG,
        "GeckoView automatic recovery attempt $processRecoveryAttempts",
      )
      recover()
    }
    processRecoveryTimeout = timeout
    handler.postDelayed(timeout, delayMillis)
  }

  private fun setupGeckoDelegates(
    geckoSession: GeckoSession,
    context: Context,
    callbackGeneration: Int,
  ) {
    fun isStaleSessionCallback(): Boolean = !callbackGate.accepts(callbackGeneration)

    geckoSession.setProgressDelegate(
      object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
          if (isStaleSessionCallback() || sessionCrashed || url == "about:blank") return
          val attempt = navigationAttempt
          if (attempt == null && ignoreLateNavigationCallbacks) return
          val matchedAttempt = attempt?.onPageStart(callbackGeneration, url) == true
          transition(GameSessionActions::onPageStart)
          startup.begin()
          Diagnostics.info(
            context,
            TAG,
            attempt?.takeIf { matchedAttempt }?.diagnostic("page started")
              ?: startup.event("Page started"),
          )
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
          if (isStaleSessionCallback() || sessionCrashed) return
          val attempt = navigationAttempt
          if (attempt == null && ignoreLateNavigationCallbacks) return
          if (attempt != null) {
            val navigationSucceeded = attempt.onPageStop(callbackGeneration, success)
            if (navigationSucceeded == null) {
              // A stop without a matched page start cannot complete the requested load; a
              // failed stop fails the attempt instead of wedging it until the timeout.
              if (attempt.onUnmatchedPageStop(success) == false) {
                completeNavigation(context, attempt, succeeded = false)
              }
              return
            }
            completeNavigation(context, attempt, navigationSucceeded)
            return
          }
          if (!isLoading) return
          transition { GameSessionActions.onPageStop(it, success) }
          if (!success) {
            Diagnostics.warn(context, TAG, startup.event("Page failed"))
          } else {
            Diagnostics.info(context, TAG, startup.event("Page loaded"))
          }
        }
      },
    )
    geckoSession.setContentDelegate(
      object : GeckoSession.ContentDelegate {
        override fun onCrash(session: GeckoSession) {
          if (isStaleSessionCallback()) return
          handleProcessFailure(context, "GeckoView content process crashed")
        }

        override fun onKill(session: GeckoSession) {
          if (isStaleSessionCallback()) return
          handleProcessFailure(context, "GeckoView content process was killed")
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
          Diagnostics.info(context, TAG, "GeckoView fullscreen changed: $fullScreen")
        }

        override fun onExternalResponse(
          session: GeckoSession,
          response: org.mozilla.geckoview.WebResponse,
        ) {
          Diagnostics.warn(context, TAG, "GeckoView external response not handled")
        }
      },
    )
    geckoSession.setNavigationDelegate(
      object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
          session: GeckoSession,
          url: String?,
          perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
          hasUserGesture: Boolean,
        ) {
          if (isStaleSessionCallback() || sessionCrashed) return
          transition { GameSessionActions.onLocationChange(it, url) }
        }

        override fun onLoadError(
          session: GeckoSession,
          uri: String?,
          error: WebRequestError,
        ): GeckoResult<String>? {
          if (isStaleSessionCallback() || sessionCrashed) return null
          val category = GameLoadErrorPolicy.categorize(error.category)
          transition { GameSessionActions.onLoadError(it, category, error.code) }
          val attempt = navigationAttempt
          if (attempt != null && attempt.fail()) {
            completeNavigation(context, attempt, succeeded = false)
          }
          Diagnostics.warn(
            context,
            TAG,
            navigationAttempt?.diagnostic("load error $category (code " + error.code + ")")
              ?: startup.event("Load error $category (code " + error.code + ")"),
          )
          return null
        }

        override fun onLoadRequest(
          session: GeckoSession,
          request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<org.mozilla.geckoview.AllowOrDeny> =
          if (GameNavigationPolicy.allows(request.uri)) {
            GeckoResult.allow()
          } else {
            GeckoResult.deny()
          }
      },
    )
    geckoSession.setPermissionDelegate(
      object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
          session: GeckoSession,
          permission: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int> {
          val host = android.net.Uri.parse(permission.uri).host.orEmpty().lowercase(Locale.ROOT)
          val isGameOrigin = host == "lasthavens.com" || host.endsWith(".lasthavens.com")
          val decision =
            when (permission.permission) {
              GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
              GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
              GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ->
                if (isGameOrigin) {
                  GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                } else {
                  GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                }
              else -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            }
          return GeckoResult.fromValue(decision)
        }

        override fun onAndroidPermissionsRequest(
          session: GeckoSession,
          permissions: Array<out String>?,
          callback: GeckoSession.PermissionDelegate.Callback,
        ) {
          callback.reject()
        }

        override fun onMediaPermissionRequest(
          session: GeckoSession,
          uri: String,
          video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
          audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
          callback: GeckoSession.PermissionDelegate.MediaCallback,
        ) {
          callback.reject()
        }
      },
    )
  }
}

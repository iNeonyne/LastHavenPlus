package com.neonyne.lasthavenlauncher

import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val DEFAULT_GAME_URL = "https://lasthavens.com/play"
internal const val ALTERNATE_GAME_URL = "https://alt.lasthavens.com/play"
private const val PREFERENCES_NAME = UpdateFileCleanup.PREFERENCES_NAME
private const val KEY_PENDING_UPDATE_URI = UpdateFileCleanup.KEY_PENDING_UPDATE_URI
private const val KEY_INSTALLER_HANDOFF_APK_NAME = UpdateFileCleanup.KEY_INSTALLER_HANDOFF_APK_NAME
private const val KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME =
  UpdateFileCleanup.KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME

enum class Screen {
  Home,
  Game,
  Settings,
  Diagnostics,
  Update,
  AddonManager,
}

class MainActivity : ComponentActivity() {
  private var pendingUpdateUri: Uri? = null
  private var appliedUiState: AppWindowUiState? = null
  private var pendingExportSettingsUri by mutableStateOf<Uri?>(null)
  private var pendingImportSettingsUri by mutableStateOf<Uri?>(null)
  private var settingsBackupStatus by mutableStateOf<String?>(null)

  private val exportSettingsLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
      pendingExportSettingsUri = uri
    }

  private val importSettingsLauncher =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      pendingImportSettingsUri = uri
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val preferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
    pendingUpdateUri = loadPendingUpdateUri(preferences)
    Diagnostics.info(this, "Lifecycle", "Activity created")
    val versionName =
      runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        ?: "unknown"
    Diagnostics.info(
      this,
      "Environment",
      "LastHavenPlus $versionName · Android API ${Build.VERSION.SDK_INT}",
    )
    // Establish the app-wide immersive invariant before the first Compose frame can be drawn.
    applyAppWindowUi(AppWindowPolicy.initialState())
    ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets ->
      AppWindowPolicy.onInsetsChanged(
          appliedUiState,
          insets.isVisible(WindowInsetsCompat.Type.systemBars()),
          window.decorView.hasWindowFocus(),
        )
        ?.let(::applyAppWindowUi)
      insets
    }
    setContent {
      LastHavenApp(
        preferences = preferences,
        onExit = { finish() },
        onAppWindowUiChanged = ::applyAppWindowUi,
        onCheckUpdates = { callback -> AppUpdater.checkForUpdate(this, callback) },
        onDownloadUpdate = { update, preferDelta, onProgress, callback ->
          AppUpdater.downloadUpdate(this, update, preferDelta, callback, onProgress)
        },
        onInstallUpdate = ::installUpdate,
        pendingExportSettingsUri = pendingExportSettingsUri,
        pendingImportSettingsUri = pendingImportSettingsUri,
        settingsBackupStatus = settingsBackupStatus,
        onExportSettings = {
          exportSettingsLauncher.launch(SettingsBackupPolicy.EXPORT_FILE_NAME)
        },
        onImportSettings = {
          importSettingsLauncher.launch(arrayOf("text/plain", "application/octet-stream"))
        },
        onExportSettingsConsumed = { pendingExportSettingsUri = null },
        onImportSettingsConsumed = { pendingImportSettingsUri = null },
        onBackupStatus = { settingsBackupStatus = it },
        onBackupStatusConsumed = { settingsBackupStatus = null },
      )
    }
  }

  /**
   * Single Activity/window boundary for app-window presentation (issue #148): every orientation,
   * keep-awake and system-bar effect is derived from one immutable [AppWindowUiState]. Immersive
   * mode is an app-wide invariant, reapplied on resume, focus regain and insets changes.
   */
  private fun applyAppWindowUi(state: AppWindowUiState) {
    appliedUiState = state
    WindowCompat.setDecorFitsSystemWindows(window, AppWindowPolicy.decorFitsSystemWindows(state))
    requestedOrientation = AppWindowPolicy.orientation(state)
    if (AppWindowPolicy.keepScreenOn(state)) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    window.statusBarColor = AppWindowPolicy.systemBarColorArgb
    window.navigationBarColor = AppWindowPolicy.systemBarColorArgb
    WindowInsetsControllerCompat(window, window.decorView).apply {
      isAppearanceLightStatusBars = AppWindowPolicy.lightSystemBars(state)
      isAppearanceLightNavigationBars = AppWindowPolicy.lightSystemBars(state)
      hide(WindowInsetsCompat.Type.systemBars())
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    AppWindowPolicy.onWindowFocus(appliedUiState, hasFocus)?.let(::applyAppWindowUi)
  }

  private fun loadPendingUpdateUri(preferences: SharedPreferences): Uri? {
    val store =
      object : PendingInstallerStateStore {
        override fun getString(key: String): String? = preferences.getString(key, null)

        override fun remove(key: String): Boolean = UpdateInstallerStatePolicy.commitSafely {
          preferences.edit().remove(key).commit()
        }
      }
    val rawUri =
      UpdateInstallerStatePolicy.loadPendingUri(
        store,
        packageName,
        File(filesDir, "updates"),
        onInvalid = {
          Diagnostics.warn(this, "Updater", "Discarded invalid pending installer state")
        },
        onClearFailure = {
          Diagnostics.error(this, "Updater", "Could not clear invalid pending installer state")
        },
      )
    return rawUri?.let(Uri::parse)
  }

  private fun installUpdate(uri: Uri) {
    val preferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
    val validatedUri =
      UpdateInstallerStatePolicy.validatedPendingUri(
        uri.toString(),
        packageName,
        File(filesDir, "updates"),
      )
    val handoffApkName = validatedUri?.let { value ->
      UpdateFileCleanup.managedApkName(Uri.parse(value), packageName)
    }
    if (handoffApkName == null) {
      pendingUpdateUri = null
      val cleared = UpdateInstallerStatePolicy.commitSafely {
        preferences
          .edit()
          .remove(KEY_PENDING_UPDATE_URI)
          .remove(KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME)
          .commit()
      }
      Diagnostics.warn(this, "Updater", "Discarded invalid or missing update installer APK")
      if (!cleared) {
        Diagnostics.error(this, "Updater", "Could not clear invalid update installer state")
      }
      return
    }
    if (!packageManager.canRequestPackageInstalls()) {
      pendingUpdateUri = uri
      if (
        !UpdateInstallerStatePolicy.commitSafely {
          preferences.edit().putString(KEY_PENDING_UPDATE_URI, uri.toString()).commit()
        }
      ) {
        Diagnostics.error(this, "Updater", "Could not persist pending installer permission state")
        return
      }
      try {
        startActivity(
          Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:$packageName"),
          ),
        )
      } catch (_: Exception) {
        Diagnostics.error(this, "Updater", "Could not open installer permission settings")
      }
      return
    }

    val previousHandoff = runCatching {
      preferences.getString(KEY_INSTALLER_HANDOFF_APK_NAME, null)
    }
      .getOrNull()
    val candidateState =
      UpdateInstallerStatePolicy.prepareCandidate(previousHandoff, handoffApkName)

    // Persist a candidate before handing the URI to Android. If the process dies between the
    // launch and promotion, cleanup protects both the previous handoff and this candidate.
    if (
      !UpdateInstallerStatePolicy.commitSafely {
        preferences
          .edit()
          .putString(KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME, candidateState.candidateApkName)
          .remove(KEY_PENDING_UPDATE_URI)
          .commit()
      }
    ) {
      pendingUpdateUri = uri
      val restored = UpdateInstallerStatePolicy.commitSafely {
        preferences
          .edit()
          .remove(KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME)
          .putString(KEY_PENDING_UPDATE_URI, uri.toString())
          .commit()
      }
      Diagnostics.error(this, "Updater", "Could not persist installer handoff state")
      if (!restored) {
        Diagnostics.error(this, "Updater", "Could not restore pending installer state")
      }
      return
    }

    try {
      startActivity(
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, "application/vnd.android.package-archive")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
      )
    } catch (_: Exception) {
      val restored = runCatching {
        val rollbackState =
          UpdateInstallerStatePolicy.restoreAfterLaunchFailure(
            candidateState,
            uri.toString(),
            previousHandoff,
          )
        val rollback =
          preferences
            .edit()
            .remove(KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME)
            .putString(KEY_PENDING_UPDATE_URI, rollbackState.pendingUri)
        if (rollbackState.handoffApkName == null) rollback.remove(KEY_INSTALLER_HANDOFF_APK_NAME)
        else rollback.putString(KEY_INSTALLER_HANDOFF_APK_NAME, rollbackState.handoffApkName)
        rollback.commit()
      }
        .getOrDefault(false)
      if (!restored) {
        Diagnostics.error(this, "Updater", "Could not restore installer handoff state")
      }
      pendingUpdateUri = uri
      Diagnostics.error(
        this,
        "Updater",
        "Could not open Android package installer; pending update retained",
      )
      return
    }

    val promotedState = UpdateInstallerStatePolicy.promoteAfterLaunch(candidateState)
    val promoted = UpdateInstallerStatePolicy.commitSafely {
      preferences
        .edit()
        .putString(KEY_INSTALLER_HANDOFF_APK_NAME, promotedState.handoffApkName)
        .remove(KEY_INSTALLER_HANDOFF_CANDIDATE_APK_NAME)
        .remove(KEY_PENDING_UPDATE_URI)
        .commit()
    }
    if (!promoted) {
      // The candidate was committed before launch and remains protected if promotion fails.
      Diagnostics.warn(this, "Updater", "Installer opened, but handoff state promotion failed")
    }
    pendingUpdateUri = null
  }

  override fun onStart() {
    super.onStart()
    Diagnostics.info(this, "Lifecycle", "Activity started")
  }

  override fun onResume() {
    super.onResume()
    Diagnostics.info(this, "Lifecycle", "Activity resumed")
    AppWindowPolicy.onResume(appliedUiState)?.let(::applyAppWindowUi)
    if (pendingUpdateUri == null) {
      pendingUpdateUri = loadPendingUpdateUri(getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE))
    }
    val uri = pendingUpdateUri
    if (
      UpdateInstallerStatePolicy.shouldResumeInstaller(
        packageManager.canRequestPackageInstalls(),
        uri?.toString(),
      )
    ) {
      uri?.let(::installUpdate)
    }
  }

  override fun onPause() {
    super.onPause()
    Diagnostics.info(this, "Lifecycle", "Activity paused")
  }

  override fun onStop() {
    super.onStop()
    Diagnostics.info(this, "Lifecycle", "Activity stopped")
  }

  override fun onDestroy() {
    Diagnostics.info(this, "Lifecycle", "Activity destroyed")
    super.onDestroy()
  }
}

@Composable
private fun LastHavenApp(
  preferences: SharedPreferences,
  onExit: () -> Unit,
  onAppWindowUiChanged: (AppWindowUiState) -> Unit,
  onCheckUpdates: ((UpdateCheckResult) -> Unit) -> Unit,
  onDownloadUpdate:
    (AppUpdateInfo, Boolean, (UpdateProgressState) -> Unit, (Result<Uri>) -> Unit) -> Unit,
  onInstallUpdate: (Uri) -> Unit,
  pendingExportSettingsUri: Uri?,
  pendingImportSettingsUri: Uri?,
  settingsBackupStatus: String?,
  onExportSettings: () -> Unit,
  onImportSettings: () -> Unit,
  onExportSettingsConsumed: () -> Unit,
  onImportSettingsConsumed: () -> Unit,
  onBackupStatus: (String) -> Unit,
  onBackupStatusConsumed: () -> Unit,
) {
  val context = LocalContext.current
  val resources = LocalResources.current
  val usageMeter = remember { AppUsageMeter(context) }
  val activityStarted = rememberLifecycleStarted(context as? LifecycleOwner)

  // Sample app-wide traffic while the app is active so tracked totals do not depend on
  // the user visiting Settings. The visible settings page refreshes at a shorter cadence.
  LaunchedEffect(usageMeter, activityStarted) {
    if (activityStarted) {
      while (true) {
        withContext(Dispatchers.IO) {
          runCatching { usageMeter.networkSnapshot() }
        }
        delay(60_000L)
      }
    }
  }
  var gameUrl by remember {
    mutableStateOf(
      GameLaunchUrlPolicy.normalize(
        preferences.getString(SettingsPreferencePolicy.KEY_GAME_URL, DEFAULT_GAME_URL),
      ),
    )
  }
  var reduceMotion by remember {
    mutableStateOf(
      preferences.getBoolean(
        SettingsPreferencePolicy.KEY_REDUCE_MOTION,
        SettingsPreferencePolicy.DEFAULT_REDUCE_MOTION,
      ),
    )
  }
  var confirmAddonEnable by remember {
    mutableStateOf(
      preferences.getBoolean(
        SettingsPreferencePolicy.KEY_CONFIRM_ADDON_ENABLE,
        SettingsPreferencePolicy.DEFAULT_CONFIRM_ADDON_ENABLE,
      ),
    )
  }
  var backHintDismissed by remember {
    mutableStateOf(
      preferences.getBoolean(
        SettingsPreferencePolicy.KEY_BACK_MENU_HINT_DISMISSED,
        SettingsPreferencePolicy.DEFAULT_BACK_MENU_HINT_DISMISSED,
      ),
    )
  }
  val dismissBackHint: () -> Unit = {
    if (!backHintDismissed) {
      val saved =
        preferences
          .edit()
          .putBoolean(SettingsPreferencePolicy.KEY_BACK_MENU_HINT_DISMISSED, true)
          .commit()
      if (saved) {
        backHintDismissed = true
      }
    }
  }
  var addonSystemEnabled by remember {
    mutableStateOf(
      preferences.getBoolean(
        SettingsPreferencePolicy.KEY_ADDONS_ENABLED,
        SettingsPreferencePolicy.DEFAULT_ADDONS_ENABLED,
      ),
    )
  }
  var addonSystemReady by remember { mutableStateOf(addonSystemEnabled) }
  var addonSystemDisableFailed by remember { mutableStateOf(false) }
  var pendingInitialStart by remember { mutableStateOf(false) }
  var keepScreenAwake by remember {
    mutableStateOf(
      preferences.getBoolean(
        SettingsPreferencePolicy.KEY_KEEP_SCREEN_AWAKE,
        SettingsPreferencePolicy.DEFAULT_KEEP_SCREEN_AWAKE,
      ),
    )
  }
  var themeId by remember {
    mutableStateOf(
      SettingsPreferencePolicy.normalizeThemeId(
        preferences.getString(SettingsPreferencePolicy.KEY_THEME, LauncherThemes.DEFAULT_THEME),
      ),
    )
  }
  var accentId by remember {
    mutableStateOf(
      SettingsPreferencePolicy.normalizeAccentId(
        preferences.getString(SettingsPreferencePolicy.KEY_ACCENT, LauncherThemes.DEFAULT_ACCENT),
      ),
    )
  }
  var hapticsEnabled by remember {
    mutableStateOf(
      preferences.getBoolean(
        SettingsPreferencePolicy.KEY_HAPTICS_ENABLED,
        SettingsPreferencePolicy.DEFAULT_HAPTICS_ENABLED,
      ),
    )
  }
  var selectedSettingsCategory by remember {
    mutableStateOf(SettingsCategoryPolicy.restore { preferences.getString(it, null) })
  }

  var navigation by remember { mutableStateOf(LauncherNavigationState()) }
  val navigate: (LauncherNavigationState) -> Unit = { navigation = it }
  var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
  var updateFailed by remember { mutableStateOf(false) }
  var updateMessage by remember { mutableStateOf<String?>(null) }
  var isDownloadingUpdate by remember { mutableStateOf(false) }
  var downloadingDelta by remember { mutableStateOf(false) }
  var updateProgress by remember { mutableStateOf(UpdateProgressState()) }
  var isCheckingUpdate by remember { mutableStateOf(false) }

  val connectionScope = rememberCoroutineScope()
  var connectionBusy by remember { mutableStateOf(false) }
  var connectionResult by remember(gameUrl) { mutableStateOf<ConnectionCheck?>(null) }
  val checkConnection: () -> Unit = {
    if (!connectionBusy) {
      connectionBusy = true
      connectionResult = null
      connectionScope.launch {
        try {
          connectionResult = checkAndroidConnection(context, gameUrl)
        } finally {
          connectionBusy = false
        }
      }
    }
  }
  val openAndCheckConnection: () -> Unit = {
    navigate(LauncherNavigationPolicy.openDiagnostics(navigation, navigation.screen))
    checkConnection()
  }

  val gameSessionController = remember { GameSessionController() }
  var addonReloadRequired by remember { mutableStateOf(false) }
  var addonRevision by remember { mutableIntStateOf(0) }
  var gameUrlRevision by remember { mutableIntStateOf(0) }
  val addonLibraryRepository =
    remember(context) { AddonLibraryRepository(File(context.filesDir, "addons")) }
  val addonBridgeExecutor = remember { Executors.newSingleThreadExecutor() }
  val addonBridgeController =
    remember(addonLibraryRepository, addonBridgeExecutor) {
      AddonBridgeController(
        snapshotProvider = { addonLibraryRepository.readLibrary() },
        payloadProvider = AddonRuntimePayloadProvider(addonLibraryRepository),
        worker = addonBridgeExecutor,
        reportDiagnostic = { detail -> gameSessionController.recordDiagnostic(context, detail) },
      )
    }

  // Install the built-in extension before loading the game URL, then bind the exact session
  // before its first navigation so document_start scripts and native sender checks are ready.
  // The bridge reuses the process-scoped runtime and never creates a second GeckoSession.
  DisposableEffect(addonBridgeController, addonBridgeExecutor) {
    onDispose {
      gameSessionController.dispose()
      addonBridgeController.teardown()
      addonBridgeExecutor.shutdown()
    }
  }

  // Session keep-alive invariant: launcher-owned destinations detach the GeckoView but do
  // not replace the composition-owned session. The generic host is injectable in JVM tests.
  val sessionLifecycleHost = remember {
    CompositionSessionLifecycleHost<org.mozilla.geckoview.GeckoSession> { it.close() }
  }
  SideEffect { sessionLifecycleHost.updateSession(gameSessionController.session) }
  DisposableEffect(sessionLifecycleHost) {
    onDispose { sessionLifecycleHost.dispose() }
  }

  val reloadGame: () -> Unit = {
    if (addonSystemReady) {
      val requestedAddonRevision = addonRevision
      gameSessionController.reloadGame(
        context,
        gameUrl,
        prepareBridge = { onComplete ->
          if (addonSystemEnabled) {
            addonBridgeController.ensureInstalled(context) { installed ->
              if (installed) {
                addonBridgeController.refreshSnapshot(requireFresh = true) { refreshed ->
                  if (!refreshed)
                    Diagnostics.warn(context, "AddonBridge", "Reload snapshot unavailable")
                  onComplete(refreshed)
                }
              } else {
                onComplete(false)
              }
            }
          } else {
            onComplete(true)
          }
        },
        onSessionReady = addonBridgeController::setGameSession,
      ) { refreshed ->
        if (refreshed && requestedAddonRevision == addonRevision) addonReloadRequired = false
      }
    }
  }

  gameSessionController.setProcessRecoveryAction(reloadGame)

  LaunchedEffect(Unit) {
    if (!addonSystemEnabled) {
      addonSystemReady = false
      addonBridgeController.deactivate(context) { ready ->
        addonSystemReady = ready
        addonSystemDisableFailed = !ready
      }
    }
  }

  val loadGameUrl: (String) -> Unit = { selectedUrl ->
    if (addonSystemReady) {
      gameSessionController.cancelReload()
      val selection = ++gameUrlRevision
      if (addonSystemEnabled) {
        addonBridgeController.ensureInstalled(context) {
          if (addonSystemReady && addonSystemEnabled) {
            addonBridgeController.setGameSession(gameSessionController.session)
            addonBridgeController.refreshSnapshot {
              if (selection == gameUrlRevision && !gameSessionController.uiState.reloadInProgress) {
                gameSessionController.loadGameUrl(context, selectedUrl)
              }
            }
          }
        }
      } else if (selection == gameUrlRevision && !gameSessionController.uiState.reloadInProgress) {
        gameSessionController.loadGameUrl(context, selectedUrl)
      }
    }
  }

  var pendingSettingsImport by remember {
    mutableStateOf<SettingsBackupPolicy.ImportResult.Valid?>(null)
  }

  LaunchedEffect(pendingExportSettingsUri) {
    val uri = pendingExportSettingsUri ?: return@LaunchedEffect
    val content = SettingsBackupPolicy.encode(SettingsBackupPolicy.exportEntries(preferences))
    val saved =
      withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
              stream.write(content.toByteArray(Charsets.UTF_8))
            } != null
          }
          .getOrDefault(false)
      }
    onBackupStatus(
      resources.getString(
        if (saved) R.string.settings_backup_export_done else R.string.settings_backup_export_failed,
      ),
    )
    onExportSettingsConsumed()
  }

  LaunchedEffect(pendingImportSettingsUri) {
    val uri = pendingImportSettingsUri ?: return@LaunchedEffect
    val text =
      withContext(Dispatchers.IO) {
        runCatching {
          context.contentResolver.openInputStream(uri)?.use { stream ->
            SettingsBackupPolicy.readBounded(stream)
          }
        }
          .getOrNull()
      }
    when (val result = text?.let(SettingsBackupPolicy::decode)) {
      null -> {
        onBackupStatus(resources.getString(R.string.settings_backup_import_failed))
        onImportSettingsConsumed()
      }
      is SettingsBackupPolicy.ImportResult.Valid -> pendingSettingsImport = result
      is SettingsBackupPolicy.ImportResult.Invalid -> {
        onBackupStatus(resources.getString(R.string.settings_backup_invalid))
        onImportSettingsConsumed()
      }
    }
  }

  val updateAddonSystemEnabled: (Boolean, Boolean) -> Unit = { enabled, persist ->
    val saved =
      if (persist) {
        preferences.edit().putBoolean(SettingsPreferencePolicy.KEY_ADDONS_ENABLED, enabled).commit()
      } else {
        true
      }
    if (saved && enabled != addonSystemEnabled) {
      addonSystemEnabled = enabled
      if (enabled) {
        addonBridgeController.activate()
        if (!addonBridgeController.isDeactivating) {
          addonSystemReady = true
          addonSystemDisableFailed = false
        }
      } else {
        val shouldReload = gameSessionController.uiState.hasLoadedGame
        addonSystemReady = false
        addonSystemDisableFailed = false
        gameSessionController.cancelNavigation()
        gameSessionController.cancelReload()
        addonBridgeController.deactivate(context) { ready ->
          addonSystemReady = ready
          addonSystemDisableFailed = !ready
          if (ready && shouldReload) reloadGame()
        }
      }
    }
  }

  val applyImportedSettings: (SettingsBackupPolicy.ImportResult.Valid) -> Unit = { import ->
    val values = import.values
    val edit = preferences.edit()
    for ((key, value) in values) {
      when (SettingsBackupPolicy.typeOf(key)) {
        SettingsBackupPolicy.SettingType.BOOLEAN -> edit.putBoolean(key, value.toBoolean())
        SettingsBackupPolicy.SettingType.STRING -> edit.putString(key, value)
        null -> Unit
      }
    }
    val saved = edit.commit()
    pendingSettingsImport = null
    onImportSettingsConsumed()
    if (saved) {
      themeId =
        SettingsPreferencePolicy.normalizeThemeId(values[SettingsPreferencePolicy.KEY_THEME])
      accentId =
        SettingsPreferencePolicy.normalizeAccentId(values[SettingsPreferencePolicy.KEY_ACCENT])
      hapticsEnabled = values[SettingsPreferencePolicy.KEY_HAPTICS_ENABLED].orEmpty().toBoolean()
      reduceMotion = values[SettingsPreferencePolicy.KEY_REDUCE_MOTION].orEmpty().toBoolean()
      confirmAddonEnable =
        values[SettingsPreferencePolicy.KEY_CONFIRM_ADDON_ENABLE].orEmpty().toBoolean()
      keepScreenAwake = values[SettingsPreferencePolicy.KEY_KEEP_SCREEN_AWAKE].orEmpty().toBoolean()
      updateAddonSystemEnabled(
        values[SettingsPreferencePolicy.KEY_ADDONS_ENABLED].orEmpty().toBoolean(),
        false,
      )
      val importedUrl = GameLaunchUrlPolicy.normalize(values[SettingsPreferencePolicy.KEY_GAME_URL])
      if (importedUrl != gameUrl) {
        gameUrl = importedUrl
        loadGameUrl(importedUrl)
      }
      onBackupStatus(resources.getString(R.string.settings_backup_imported))
    } else {
      onBackupStatus(resources.getString(R.string.settings_backup_import_failed))
    }
  }

  pendingSettingsImport?.let { import ->
    androidx.compose.material3.AlertDialog(
      onDismissRequest = {
        pendingSettingsImport = null
        onImportSettingsConsumed()
      },
      title = { Text(stringResource(R.string.settings_backup_import_confirm_title)) },
      text = { Text(stringResource(R.string.settings_backup_import_confirm_message)) },
      confirmButton = {
        TextButton(onClick = { applyImportedSettings(import) }) {
          Text(stringResource(R.string.settings_backup_import_confirm_confirm))
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            pendingSettingsImport = null
            onImportSettingsConsumed()
          },
        ) {
          Text(stringResource(R.string.action_cancel))
        }
      },
    )
  }

  val startGame: () -> Unit = {
    if (!addonSystemReady) {
      pendingInitialStart = true
    } else {
      pendingInitialStart = false
      if (addonSystemEnabled) {
        addonBridgeController.ensureInstalled(context) {
          if (addonSystemReady && addonSystemEnabled) {
            gameSessionController.startGame(context, gameUrl) { session ->
              addonBridgeController.setGameSession(session)
            }
            navigate(LauncherNavigationPolicy.startGame(navigation))
          } else if (!gameSessionController.uiState.hasLoadedGame) {
            pendingInitialStart = true
          }
        }
      } else {
        gameSessionController.startGame(context, gameUrl)
        navigate(LauncherNavigationPolicy.startGame(navigation))
      }
    }
  }

  val checkForUpdates: (Boolean) -> Unit = { showResult ->
    updateFailed = false
    isCheckingUpdate = true
    updateMessage = null
    onCheckUpdates { result ->
      isCheckingUpdate = false
      when (result) {
        is UpdateCheckResult.Available -> {
          availableUpdate = result.update
          updateMessage = null
        }
        is UpdateCheckResult.Failed -> {
          updateFailed = true
          updateMessage = result.message
        }
        UpdateCheckResult.NoUpdate -> {
          availableUpdate = null
          updateMessage = if (showResult) "You are using the latest version." else null
        }
      }
    }
  }

  val openUpdate: (Screen) -> Unit = { returnTo ->
    navigate(LauncherNavigationPolicy.openUpdate(navigation, returnTo))
  }

  val openSettings: (Screen) -> Unit = { returnTo ->
    navigate(LauncherNavigationPolicy.openSettings(navigation, returnTo))
  }

  val appWindowUiState =
    AppWindowPolicy.fromNavigation(
      LauncherNavigationPolicy.isGameplay(navigation.screen) &&
        GameLoadPolicy.keepsScreenAwake(gameSessionController.uiState.presentation),
    )
  SideEffect { onAppWindowUiChanged(appWindowUiState.copy(keepScreenAwake = keepScreenAwake)) }
  DisposableEffect(Unit) {
    onDispose { onAppWindowUiChanged(AppWindowUiState.Launcher) }
  }

  LaunchedEffect(Unit) {
    // Start/resume the game immediately, but wait for persisted addon shutdown when disabled.
    startGame()
  }
  LaunchedEffect(addonSystemReady, pendingInitialStart) {
    if (addonSystemReady && pendingInitialStart) startGame()
  }

  BackHandler(enabled = navigation.screen != Screen.Home || navigation.menuVisible) {
    navigate(LauncherNavigationPolicy.onBack(navigation))
  }

  val launcherPalette = LauncherThemes.palette(themeId, accentId)
  CompositionLocalProvider(LocalLauncherPalette provides launcherPalette) {
    MaterialTheme(
      colorScheme = launcherPalette.colorScheme(),
      shapes = DesignTokens.shapes,
      typography = DesignTokens.typography(),
    ) {
      when (navigation.screen) {
        Screen.Home ->
          HomeScreen(
            updateVersion = availableUpdate?.version,
            onStartGame = startGame,
            onOpenSettings = { openSettings(Screen.Home) },
            onOpenUpdate = { openUpdate(Screen.Home) },
            onExit = onExit,
            hapticsEnabled = hapticsEnabled,
          )

        Screen.Game -> {
          var animatorDurationScale by remember { mutableFloatStateOf(1f) }
          DisposableEffect(context) {
            val resolver = context.contentResolver
            val readAnimatorScale =
              Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            val listener =
              object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                  animatorDurationScale =
                    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                }
              }
            animatorDurationScale = readAnimatorScale
            resolver.registerContentObserver(
              Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
              false,
              listener,
            )
            onDispose { resolver.unregisterContentObserver(listener) }
          }
          val gameUiState = gameSessionController.uiState
          LaunchedEffect(navigation.menuVisible) {
            if (
              BackHintPolicy.shouldDismissOnMenuOpen(backHintDismissed) && navigation.menuVisible
            ) {
              dismissBackHint()
            }
          }
          Box(modifier = Modifier.fillMaxSize()) {
            GameScreen(
              session = gameSessionController.session,
              presentation = gameUiState.presentation,
              loadErrorCategory = gameUiState.loadErrorCategory,
              loadErrorCode = gameUiState.loadErrorCode,
              onRetry = reloadGame,
              onCancelNavigation = { gameSessionController.cancelNavigation() },
              onRestore = reloadGame,
              onCheckConnection = openAndCheckConnection,
            )
            AnimatedVisibility(
              visible = navigation.menuVisible,
              enter =
                fadeIn(
                  animationSpec =
                    tween(
                      durationMillis =
                        OverlayMotionPolicy.fadeInMillis(
                          SettingsPreferencePolicy.effectiveAnimatorDurationScale(
                            animatorDurationScale,
                            reduceMotion,
                          ),
                        ),
                    ),
                ),
              exit =
                fadeOut(
                  animationSpec =
                    tween(
                      durationMillis =
                        OverlayMotionPolicy.fadeOutMillis(
                          SettingsPreferencePolicy.effectiveAnimatorDurationScale(
                            animatorDurationScale,
                            reduceMotion,
                          ),
                        ),
                    ),
                ),
            ) {
              GameMenuScreen(
                onReload = {
                  reloadGame()
                  navigate(LauncherNavigationPolicy.afterReload(navigation))
                },
                onSettings = { openSettings(Screen.Game) },
                addonReloadRequired = addonReloadRequired,
                showAddonRuntimeNotice = gameUiState.showAddonRuntimeNotice,
                onReturnToGame = {
                  navigate(LauncherNavigationPolicy.returnToGame(navigation))
                },
              )
            }
            if (
              BackHintPolicy.shouldShow(
                backHintDismissed,
                navigation.menuVisible,
                gameUiState.presentation == GameLoadPresentation.Game,
              )
            ) {
              BackMenuHint(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                onDismiss = dismissBackHint,
              )
            }
          }
        }

        Screen.Settings ->
          SettingsScreen(
            usageMeter = usageMeter,
            themeId = themeId,
            accentId = accentId,
            onThemeChange = { selected ->
              if (
                preferences.edit().putString(SettingsPreferencePolicy.KEY_THEME, selected).commit()
              ) {
                themeId = selected
              }
            },
            onAccentChange = { selected ->
              if (
                preferences.edit().putString(SettingsPreferencePolicy.KEY_ACCENT, selected).commit()
              ) {
                accentId = selected
              }
            },
            selectedCategory = selectedSettingsCategory,
            onSelectedCategoryChange = { selected ->
              val persisted =
                SettingsCategoryPolicy.persist(selected) { key, value ->
                  preferences.edit().putString(key, value).commit()
                }
              if (persisted != null) selectedSettingsCategory = persisted
            },
            onOpenAddonManager = {
              navigate(
                LauncherNavigationPolicy.openAddonManager(
                  navigation,
                  Screen.Settings,
                  addonSystemEnabled,
                ),
              )
            },
            hapticsEnabled = hapticsEnabled,
            onHapticsEnabledChange = { enabled ->
              if (
                preferences
                  .edit()
                  .putBoolean(SettingsPreferencePolicy.KEY_HAPTICS_ENABLED, enabled)
                  .commit()
              ) {
                hapticsEnabled = enabled
              }
            },
            reduceMotion = reduceMotion,
            onReduceMotionChange = { enabled ->
              val saved =
                preferences
                  .edit()
                  .putBoolean(SettingsPreferencePolicy.KEY_REDUCE_MOTION, enabled)
                  .commit()
              if (saved) {
                reduceMotion = enabled
              }
            },
            confirmAddonEnable = confirmAddonEnable,
            onConfirmAddonEnableChange = { enabled ->
              val saved =
                preferences
                  .edit()
                  .putBoolean(SettingsPreferencePolicy.KEY_CONFIRM_ADDON_ENABLE, enabled)
                  .commit()
              if (saved) {
                confirmAddonEnable = enabled
              }
            },
            addonsEnabled = addonSystemEnabled,
            addonSystemReady = addonSystemReady,
            addonSystemDisableFailed = addonSystemDisableFailed,
            onAddonsEnabledChange = { enabled ->
              updateAddonSystemEnabled(enabled, true)
            },
            keepScreenAwake = keepScreenAwake,
            onKeepScreenAwakeChange = { enabled ->
              val saved =
                preferences
                  .edit()
                  .putBoolean(SettingsPreferencePolicy.KEY_KEEP_SCREEN_AWAKE, enabled)
                  .commit()
              if (saved) {
                keepScreenAwake = enabled
              }
            },
            gameUrl = gameUrl,
            onGameUrlChange = { selectedUrl ->
              if (selectedUrl == DEFAULT_GAME_URL || selectedUrl == ALTERNATE_GAME_URL) {
                if (
                  preferences
                    .edit()
                    .putString(SettingsPreferencePolicy.KEY_GAME_URL, selectedUrl)
                    .commit()
                ) {
                  gameUrl = selectedUrl
                  loadGameUrl(selectedUrl)
                }
              }
            },
            isCheckingUpdate = isCheckingUpdate,
            onBack = { navigate(LauncherNavigationPolicy.popToReturn(navigation)) },
            onOpenDiagnostics = {
              navigate(LauncherNavigationPolicy.openDiagnostics(navigation, Screen.Settings))
            },
            onOpenUpdates = { openUpdate(Screen.Settings) },
            onCheckUpdates = {
              openUpdate(Screen.Settings)
              checkForUpdates(true)
            },
            onExportSettings = onExportSettings,
            onImportSettings = onImportSettings,
            settingsBackupStatus = settingsBackupStatus,
            onBackupStatusConsumed = onBackupStatusConsumed,
          )

        Screen.AddonManager ->
          if (addonSystemEnabled) {
            AddonManagerHost(
              showAddonRuntimeNotice = gameSessionController.uiState.showAddonRuntimeNotice,
              confirmBeforeEnable = confirmAddonEnable,
              onBack = { libraryChanged ->
                if (libraryChanged) {
                  addonRevision += 1
                  addonReloadRequired = true
                  addonBridgeController.refreshSnapshot()
                }
                navigate(LauncherNavigationPolicy.popAddonManager(navigation))
              },
            )
          } else {
            LaunchedEffect(Unit) {
              navigate(LauncherNavigationPolicy.popAddonManager(navigation))
            }
          }

        Screen.Diagnostics ->
          DiagnosticsScreen(
            context = context,
            connectionBusy = connectionBusy,
            connectionResult = connectionResult,
            onCheckConnection = checkConnection,
            onBack = { navigate(LauncherNavigationPolicy.popToReturn(navigation)) },
            workerDiagnosticsController = addonBridgeController,
          )

        Screen.Update ->
          UpdateScreen(
            update = availableUpdate,
            message = updateMessage,
            updateFailed = updateFailed,
            onCheckConnection = openAndCheckConnection,
            isChecking = isCheckingUpdate,
            isDownloading = isDownloadingUpdate,
            downloadingDelta = downloadingDelta,
            progress = updateProgress,
            onBack = { navigate(LauncherNavigationPolicy.popToReturn(navigation)) },
            onDownload = { preferDelta ->
              val update = availableUpdate
              if (update != null) {
                updateFailed = false
                isDownloadingUpdate = true
                downloadingDelta = preferDelta
                updateProgress =
                  UpdateProgressState(
                    stage =
                      if (preferDelta && update.patch != null) UpdateStage.DIFFERENTIAL_DOWNLOAD
                      else UpdateStage.FULL_DOWNLOAD,
                  )
                updateMessage = null
                onDownloadUpdate(
                  update,
                  preferDelta,
                  { progress ->
                    updateProgress = progress
                    if (progress.stage == UpdateStage.FULL_DOWNLOAD && !progress.fallbackToFull) {
                      downloadingDelta = false
                    }
                  },
                ) { result ->
                  isDownloadingUpdate = false
                  result
                    .onSuccess { uri ->
                      availableUpdate = null
                      onInstallUpdate(uri)
                    }
                    .onFailure { error ->
                      updateFailed = true
                      updateMessage = error.message ?: "Update download failed"
                    }
                }
              }
            },
          )
      }
    }
  }
}

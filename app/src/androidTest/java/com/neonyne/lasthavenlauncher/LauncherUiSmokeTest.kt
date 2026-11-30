package com.neonyne.lasthavenlauncher

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherUiSmokeTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun addonManagerRendersEnabledDisabledAndBlockedStates() {
    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        AddonManagerScreen(
          snapshot =
            AddonLibrarySnapshot(
              revision = "test",
              addons =
                listOf(
                  addon(title = "Enabled Addon", folder = "EnabledAddon", enabled = true),
                  addon(title = "Disabled Addon", folder = "DisabledAddon", enabled = false),
                  addon(
                    title = "Blocked Addon",
                    folder = "BlockedAddon",
                    enabled = false,
                    dependencies = listOf("MissingDependency"),
                  ),
                ),
            ),
          busy = false,
          message = "Import failed",
          onImport = {},
          onToggle = { _, _ -> },
          onExport = {},
          onRemove = {},
          onBack = {},
        )
      }
    }

    compose.onNodeWithText("Enabled Addon").assertIsDisplayed()
    compose.onNodeWithText("Enabled").assertIsDisplayed()
    compose.onNodeWithText("Disabled").assertIsDisplayed()
    compose.onNodeWithText("Blocked").assertIsDisplayed()
    compose.onNodeWithText("Import failed").assertIsDisplayed()
    compose.onNodeWithText("Blocked Addon").performScrollTo()
    compose.onNodeWithContentDescription("More actions for Blocked Addon").performClick()
    compose.onNodeWithText("Details").performClick()
    compose.onNodeWithText("Check required dependencies: MissingDependency").assertIsDisplayed()
    compose.onNodeWithText("Test addon details").assertIsDisplayed()
    compose.onNodeWithText("Close").performClick()
  }

  @Test
  fun addonManagerInvokesToggleExportAndConfirmedRemovalCallbacks() {
    val toggles = mutableListOf<Pair<String, Boolean>>()
    val exports = mutableListOf<String>()
    val removals = mutableListOf<String>()
    val imports = mutableListOf<Boolean>()

    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        AddonManagerScreen(
          snapshot =
            AddonLibrarySnapshot(
              revision = "test",
              addons =
                listOf(addon(title = "Example Addon", folder = "ExampleAddon", enabled = true)),
            ),
          busy = false,
          message = null,
          onImport = { imports += true },
          onToggle = { folder, enabled -> toggles += folder to enabled },
          onExport = { exports += it },
          onRemove = { removals += it },
          onBack = {},
        )
      }
    }

    compose.onNodeWithText("Import ZIP").performClick()
    compose.onNodeWithContentDescription("Toggle Example Addon").performClick()
    compose.onNodeWithContentDescription("More actions for Example Addon").performClick()
    compose.onNodeWithText("Export ZIP").performClick()
    compose.onNodeWithContentDescription("More actions for Example Addon").performClick()
    compose.onNodeWithText("Remove").performClick()
    compose.onNodeWithText("Remove addon?").assertIsDisplayed()
    compose.onNodeWithText("Remove").performClick()

    assertEquals(listOf(true), imports)
    assertEquals(listOf("ExampleAddon" to false), toggles)
    assertEquals(listOf("ExampleAddon"), exports)
    assertEquals(listOf("ExampleAddon"), removals)
  }

  @Test
  fun addonSystemSwitchControlsManagerEntryAndSettingsSearch() {
    val addonsEnabled = mutableStateOf(true)
    var openManagerCalls = 0

    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        val activityContext = compose.activity
        CompositionLocalProvider(LocalContext provides ContextWrapper(activityContext)) {
          SettingsScreen(
            usageMeter = remember { AppUsageMeter(activityContext) },
            isCheckingUpdate = false,
            gameUrl = DEFAULT_GAME_URL,
            selectedCategory = "addons",
            addonsEnabled = addonsEnabled.value,
            onAddonsEnabledChange = { addonsEnabled.value = it },
            onOpenAddonManager = { openManagerCalls++ },
            onGameUrlChange = {},
            onBack = {},
            onOpenDiagnostics = {},
            onOpenUpdates = {},
            onCheckUpdates = {},
          )
        }
      }
    }

    compose.onNodeWithText("Enable Addon System").assertIsDisplayed()
    compose.onNodeWithContentDescription("Enable Addon System").assertIsOn()
    compose.onNodeWithText("Manage addons").assertIsDisplayed()
    compose.onNodeWithText("Search settings").performTextInput("Manage addons")
    // The query matches the search field value plus the manager entry and result.
    compose.onAllNodesWithText("Manage addons").assertCountEquals(3)
    compose.onNodeWithContentDescription("Enable Addon System").performClick()
    compose.onNodeWithContentDescription("Enable Addon System").assertIsOff()
    // Only the search field's current value remains; the manager entry and result are hidden.
    compose.onAllNodesWithText("Manage addons").assertCountEquals(1)
    assertEquals(0, openManagerCalls)
  }

  @Test
  fun settingsBackupSectionShowsExportAndImportActions() {
    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        val activityContext = compose.activity
        CompositionLocalProvider(LocalContext provides ContextWrapper(activityContext)) {
          SettingsScreen(
            usageMeter = remember { AppUsageMeter(activityContext) },
            isCheckingUpdate = false,
            gameUrl = DEFAULT_GAME_URL,
            onGameUrlChange = {},
            onBack = {},
            onOpenDiagnostics = {},
            onOpenUpdates = {},
            onCheckUpdates = {},
          )
        }
      }
    }

    compose.onNodeWithText("Advanced settings").performClick()
    compose.onNodeWithText("Settings backup").performScrollTo().assertIsDisplayed()
    compose.onNodeWithText("Export settings").performScrollTo().assertIsDisplayed()
    compose.onNodeWithText("Import settings").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun settingsNavigationGroupsSingleOptionPagesUnderAdvancedAndPinsControls() {
    var backCalls = 0
    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        val activityContext = compose.activity
        CompositionLocalProvider(LocalContext provides ContextWrapper(activityContext)) {
          SettingsScreen(
            usageMeter = remember { AppUsageMeter(activityContext) },
            isCheckingUpdate = false,
            gameUrl = DEFAULT_GAME_URL,
            onGameUrlChange = {},
            onBack = { backCalls++ },
            onOpenDiagnostics = {},
            onOpenUpdates = {},
            onCheckUpdates = {},
          )
        }
      }
    }

    compose.onNodeWithText("Settings").assertIsDisplayed()
    compose.onNodeWithText("Search settings").assertIsDisplayed()
    compose.onNodeWithText("Back").assertIsDisplayed()
    compose.onNodeWithText("Launcher theme").assertIsDisplayed()
    val contentX =
      compose.onNodeWithText("Reduce motion").fetchSemanticsNode().boundsInRoot.center.x
    val navigationX =
      compose.onNodeWithText("Advanced settings").fetchSemanticsNode().boundsInRoot.center.x
    assertTrue("Settings navigation rail must be on the right", navigationX > contentX)

    compose.onNodeWithText("Addon preferences").performClick()
    compose.onNodeWithText("Confirm before enabling addons").assertIsDisplayed()
    compose.onNodeWithText("Storage & data").performClick()
    compose.onNodeWithText("This app session").assertIsDisplayed()
    compose.onNodeWithText("Advanced settings").performClick()
    compose.onNodeWithText("App runtime heap").assertIsDisplayed()
    compose.onNodeWithText("Keep screen awake while playing").assertIsDisplayed()
    compose.onNodeWithText("Game server").performScrollTo().assertIsDisplayed()
    compose.onNodeWithText("Check for updates").performScrollTo().assertIsDisplayed()
    compose.onNodeWithText("App diagnostics").performScrollTo().assertIsDisplayed()

    compose.onNodeWithText("Search settings").assertIsDisplayed()
    compose.onNodeWithText("Back").assertIsDisplayed()
    compose.onNodeWithText("Back").performClick()
    assertEquals(1, backCalls)
  }

  @Test
  fun settingsAddonPreferencesOpensManagerAndReturnsToSameSection() {
    val selectedCategory = mutableStateOf("appearance")
    val managerVisible = mutableStateOf(false)

    compose.setContent {
      val activityContext = compose.activity
      CompositionLocalProvider(
        LocalContext provides ContextWrapper(activityContext),
        LocalLauncherPalette provides LauncherThemes.defaultPalette,
      ) {
        MaterialTheme(
          colorScheme = LauncherThemes.defaultPalette.colorScheme(),
          shapes = DesignTokens.shapes,
        ) {
          if (managerVisible.value) {
            TextButton(onClick = { managerVisible.value = false }) {
              androidx.compose.material3.Text("Back")
            }
          } else {
            SettingsScreen(
              usageMeter = remember { AppUsageMeter(activityContext) },
              isCheckingUpdate = false,
              gameUrl = DEFAULT_GAME_URL,
              selectedCategory = selectedCategory.value,
              onSelectedCategoryChange = { selectedCategory.value = it },
              onOpenAddonManager = { managerVisible.value = true },
              onGameUrlChange = {},
              onBack = {},
              onOpenDiagnostics = {},
              onOpenUpdates = {},
              onCheckUpdates = {},
            )
          }
        }
      }
    }

    compose.onNodeWithText("Addon preferences").performClick()
    compose.onNodeWithText("Manage addons").performClick()
    assertEquals(true, managerVisible.value)
    compose.onNodeWithText("Back").performClick()
    assertEquals("addons", selectedCategory.value)
    compose.onNodeWithText("Confirm before enabling addons").assertIsDisplayed()
  }

  @Test
  fun settingsSearchFindsServerAndDropdownConfirmsBeforeChangingSession() {
    var selectedUrl: String? = null
    compose.setContent {
      val activityContext = compose.activity
      CompositionLocalProvider(
        LocalContext provides ContextWrapper(activityContext),
        LocalLauncherPalette provides LauncherThemes.defaultPalette,
      ) {
        MaterialTheme(
          colorScheme = LauncherThemes.defaultPalette.colorScheme(),
          shapes = DesignTokens.shapes,
        ) {
          SettingsScreen(
            usageMeter = remember { AppUsageMeter(activityContext) },
            isCheckingUpdate = false,
            gameUrl = DEFAULT_GAME_URL,
            onGameUrlChange = { selectedUrl = it },
            onBack = {},
            onOpenDiagnostics = {},
            onOpenUpdates = {},
            onCheckUpdates = {},
          )
        }
      }
    }

    compose.onNodeWithText("Search settings").performTextInput("server")
    compose.onNodeWithText("Game server").performClick()
    compose.onNodeWithText("Default — lasthavens.com").performScrollTo().performClick()
    compose.onNodeWithText("Alternate — alt.lasthavens.com").performClick()
    compose.onNodeWithText("Change game server?").assertIsDisplayed()
    assertEquals(null, selectedUrl)
    compose.onNodeWithText("Switch server").performClick()
    assertEquals(ALTERNATE_GAME_URL, selectedUrl)
  }

  @Test
  fun themeSelectionInvokesPersistableThemeAndAccentCallbacks() {
    val themes = mutableListOf<String>()
    val accents = mutableListOf<String>()
    compose.setContent {
      val activityContext = compose.activity
      CompositionLocalProvider(
        LocalContext provides ContextWrapper(activityContext),
        LocalLauncherPalette provides LauncherThemes.defaultPalette,
      ) {
        MaterialTheme(
          colorScheme = LauncherThemes.defaultPalette.colorScheme(),
          shapes = DesignTokens.shapes,
        ) {
          SettingsScreen(
            usageMeter = remember { AppUsageMeter(activityContext) },
            isCheckingUpdate = false,
            gameUrl = DEFAULT_GAME_URL,
            themeId = LauncherThemes.DEFAULT_THEME,
            accentId = LauncherThemes.DEFAULT_ACCENT,
            onThemeChange = { themes += it },
            onAccentChange = { accents += it },
            onGameUrlChange = {},
            onBack = {},
            onOpenDiagnostics = {},
            onOpenUpdates = {},
            onCheckUpdates = {},
          )
        }
      }
    }

    compose.onNodeWithText("Royal Gold").performClick()
    compose.onNodeWithText("Violet").performScrollTo()
    compose.onNodeWithText("Violet").performClick()
    assertEquals(listOf("royal-gold"), themes)
    assertEquals(listOf("violet"), accents)
  }

  @Test
  fun diagnosticsClearRequiresConfirmationAndCancelPreservesLogs() {
    val context = compose.activity.applicationContext
    val preservedEntry = "clear-confirm-cancel-preserves-entry"
    val rotatedEntry = "clear-confirm-rotated-entry"
    Diagnostics.info(context, "Smoke", preservedEntry)
    val rotatedLog = File(context.filesDir, "diagnostics/lasthavenplus.log.1")
    rotatedLog.parentFile?.mkdirs()
    rotatedLog.writeText(rotatedEntry)

    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        DiagnosticsScreen(
          context = context,
          connectionBusy = false,
          connectionResult = null,
          onCheckConnection = {},
          onBack = {},
        )
      }
    }

    compose.waitUntil(5_000L) {
      runCatching { compose.onNodeWithText("Clear logs").assertIsEnabled() }.isSuccess
    }
    fun assertClearConfirmationVisible() {
      compose.waitUntil(5_000L) {
        compose.onAllNodesWithText("Clear diagnostic logs").fetchSemanticsNodes().isNotEmpty()
      }
      compose.onNodeWithText("Clear diagnostic logs").assertIsDisplayed()
    }

    fun assertClearConfirmationHidden() {
      compose.waitUntil(5_000L) {
        compose.onAllNodesWithText("Clear diagnostic logs").fetchSemanticsNodes().isEmpty()
      }
      compose.onAllNodesWithText("Clear diagnostic logs").assertCountEquals(0)
    }

    // The diagnostics page exceeds the landscape viewport; reveal the action before tapping.
    compose.onNodeWithText("Clear logs").performScrollTo().performClick()

    assertClearConfirmationVisible()
    compose
      .onNodeWithText(
        "This permanently deletes all diagnostic logs stored on this device, including current " +
          "and rotated files. This cannot be undone.",
      )
      .assertIsDisplayed()
    compose.onNodeWithText("Cancel").performClick()
    assertClearConfirmationHidden()
    compose.onAllNodesWithText("Logs cleared.").assertCountEquals(0)
    assertTrue(Diagnostics.read(context).contains(preservedEntry))
    assertTrue(rotatedLog.isFile)
    assertTrue(rotatedLog.readText().contains(rotatedEntry))

    // Back dismisses the confirmation without clearing either retained log generation.
    compose.onNodeWithText("Clear logs").performScrollTo().performClick()
    assertClearConfirmationVisible()
    InstrumentationRegistry.getInstrumentation()
      .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
    assertClearConfirmationHidden()
    compose.onAllNodesWithText("Logs cleared.").assertCountEquals(0)
    assertTrue(Diagnostics.read(context).contains(preservedEntry))
    assertTrue(rotatedLog.isFile)
    assertTrue(rotatedLog.readText().contains(rotatedEntry))

    // A tap outside the dialog is also a dismissal, not an implicit confirmation.
    compose.onNodeWithText("Clear logs").performScrollTo().performClick()
    assertClearConfirmationVisible()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val downTime = SystemClock.uptimeMillis()
    fun sendTouch(action: Int) {
      val event =
        MotionEvent.obtain(
          downTime,
          SystemClock.uptimeMillis(),
          action,
          1f,
          80f,
          0,
        )
      try {
        instrumentation.sendPointerSync(event)
      } finally {
        event.recycle()
      }
    }
    sendTouch(MotionEvent.ACTION_DOWN)
    sendTouch(MotionEvent.ACTION_UP)
    assertClearConfirmationHidden()
    compose.onAllNodesWithText("Logs cleared.").assertCountEquals(0)
    assertTrue(Diagnostics.read(context).contains(preservedEntry))
    assertTrue(rotatedLog.isFile)
    assertTrue(rotatedLog.readText().contains(rotatedEntry))

    compose.onNodeWithText("Clear logs").performScrollTo().performClick()
    compose.onNodeWithText("Clear").performClick()
    compose.waitUntil(10_000L) {
      compose.onAllNodesWithText("Logs cleared.").fetchSemanticsNodes().isNotEmpty()
    }
    compose.onNodeWithText("Logs cleared.").assertIsDisplayed()
    assertFalse(Diagnostics.read(context).contains(preservedEntry))
    assertFalse(rotatedLog.exists())
  }

  @Test
  fun addonManagerCanRequireConfirmationBeforeEnabling() {
    val toggles = mutableListOf<Pair<String, Boolean>>()
    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        AddonManagerScreen(
          snapshot =
            AddonLibrarySnapshot(
              revision = "test",
              addons = listOf(addon(title = "Safe Addon", folder = "SafeAddon", enabled = false)),
            ),
          busy = false,
          message = null,
          onImport = {},
          onToggle = { folder, enabled -> toggles += folder to enabled },
          onExport = {},
          onRemove = {},
          onBack = {},
          confirmBeforeEnable = true,
        )
      }
    }

    compose.onNodeWithContentDescription("Toggle Safe Addon").performClick()
    compose.onNodeWithText("Enable addon?").assertIsDisplayed()
    assertEquals(emptyList<Pair<String, Boolean>>(), toggles)
    compose.onNodeWithText("Enable addon").performClick()
    assertEquals(listOf("SafeAddon" to true), toggles)
  }

  private fun workerSnapshot(
    workers: List<WorkerDiagnosticsEntry> =
      listOf(WorkerDiagnosticsEntry(7L, "em-pthread", "ready", 10_000L, 20_000L)),
  ): WorkerDiagnosticsSnapshot =
    WorkerDiagnosticsSnapshot(
      liveWorkers = workers.size.toLong(),
      maxWorkers = 512L,
      bootedTotal = 2L,
      failedTotal = 1L,
      terminatedTotal = 0L,
      hardwareConcurrency = 4,
      requestGranted = 1L,
      requestPeakGranted = 2L,
      requestQueued = 0L,
      requestPeakQueued = 1L,
      maxInflightRequests = 16L,
      maxPendingRequests = 32L,
      maskShared = true,
      maskBytes = 64L,
      maxMaskBytes = 128L,
      maskBootsServed = 3L,
      maskFallbackCopies = 0L,
      maskAggregateBytes = 64L,
      workers = workers,
      capturedAtMs = 50_000L,
    )

  @Test
  fun workerDiagnosticsRendersSnapshotRowsAndManualRefresh() {
    val callbacks = CopyOnWriteArrayList<(WorkerDiagnosticsSnapshot?) -> Unit>()
    val provider = WorkerDiagnosticsProvider { callback -> callbacks += callback }

    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        WorkerDiagnosticsSection(provider)
      }
    }

    compose.onNodeWithText("Reading worker diagnostics…").assertIsDisplayed()
    compose.runOnIdle {
      assertEquals(1, callbacks.size)
      callbacks.single()(workerSnapshot())
    }
    compose.onNodeWithText("Live workers: 1 of 512").assertIsDisplayed()
    compose.onNodeWithText("Lifecycle totals (booted/failed/terminated): 2/1/0").assertIsDisplayed()
    compose.onNodeWithText("#7 · em-pthread · ready · up 40s · changed 30s ago").assertIsDisplayed()
    compose.onNodeWithText("Emscripten pthread occupancy: unknown").assertIsDisplayed()

    compose.onNodeWithText("Refresh").performClick()
    compose.runOnIdle {
      assertEquals(2, callbacks.size)
      callbacks[1](workerSnapshot())
    }
  }

  @Test
  fun workerDiagnosticsShowsUnavailableAndEmptyStates() {
    val callbacks = CopyOnWriteArrayList<(WorkerDiagnosticsSnapshot?) -> Unit>()
    val provider = WorkerDiagnosticsProvider { callback -> callbacks += callback }

    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        WorkerDiagnosticsSection(provider)
      }
    }

    compose.runOnIdle {
      assertEquals(1, callbacks.size)
      callbacks[0](null)
    }
    compose
      .onNodeWithText("Worker diagnostics unavailable (no active game session).")
      .assertIsDisplayed()

    compose.onNodeWithText("Refresh").performClick()
    compose.runOnIdle {
      assertEquals(2, callbacks.size)
      callbacks[1](workerSnapshot(emptyList()))
    }
    compose.onNodeWithText("Live workers: 0 of 512").assertIsDisplayed()
    compose.onNodeWithText("No live intercepted workers.").assertIsDisplayed()
  }

  @Test
  fun workerDiagnosticsPollingStopsWhenBackgroundedAndWhenSectionIsRemoved() {
    val callbacks = mutableListOf<(WorkerDiagnosticsSnapshot?) -> Unit>()
    val provider = WorkerDiagnosticsProvider { callback -> callbacks += callback }
    val visible = mutableStateOf(true)
    val lifecycleContext = TestLifecycleContext(compose.activity)
    compose.runOnIdle { lifecycleContext.registry.currentState = Lifecycle.State.STARTED }

    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        CompositionLocalProvider(LocalContext provides lifecycleContext) {
          if (visible.value) WorkerDiagnosticsSection(provider, pollIntervalMs = 50L)
        }
      }
    }

    compose.waitUntil(2_000) { callbacks.isNotEmpty() }
    compose.runOnIdle { callbacks.first()(workerSnapshot()) }
    compose.waitUntil(2_000) { callbacks.size >= 2 }
    compose.runOnIdle {
      callbacks[1](workerSnapshot())
      lifecycleContext.registry.currentState = Lifecycle.State.CREATED
    }
    val callbacksWhenBackgrounded = callbacks.size
    Thread.sleep(180)
    compose.runOnIdle { assertEquals(callbacksWhenBackgrounded, callbacks.size) }

    compose.runOnIdle { lifecycleContext.registry.currentState = Lifecycle.State.STARTED }
    compose.waitUntil(2_000) { callbacks.size > callbacksWhenBackgrounded }
    compose.runOnIdle {
      callbacks.last()(workerSnapshot())
      visible.value = false
    }
    val callbacksWhenHidden = callbacks.size
    Thread.sleep(180)
    compose.runOnIdle { assertEquals(callbacksWhenHidden, callbacks.size) }
  }

  @Test
  fun settingsNavigationRailMirrorsToTheStartInRtlLayout() {
    compose.setContent {
      val activityContext = compose.activity
      CompositionLocalProvider(
        LocalContext provides ContextWrapper(activityContext),
        LocalLauncherPalette provides LauncherThemes.defaultPalette,
      ) {
        MaterialTheme(
          colorScheme = LauncherThemes.defaultPalette.colorScheme(),
          shapes = DesignTokens.shapes,
        ) {
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            SettingsScreen(
              usageMeter = remember { AppUsageMeter(activityContext) },
              isCheckingUpdate = false,
              gameUrl = DEFAULT_GAME_URL,
              onGameUrlChange = {},
              onBack = {},
              onOpenDiagnostics = {},
              onOpenUpdates = {},
              onCheckUpdates = {},
            )
          }
        }
      }
    }

    compose.onNodeWithText("Settings").assertIsDisplayed()
    val contentX =
      compose.onNodeWithText("Reduce motion").fetchSemanticsNode().boundsInRoot.center.x
    val navigationX =
      compose.onNodeWithText("Advanced settings").fetchSemanticsNode().boundsInRoot.center.x
    assertTrue("RTL settings navigation rail must mirror to the right", navigationX > contentX)
  }

  @Test
  fun settingsNavigationKeepsCoreControlsVisibleAtLargeFontScale() {
    compose.setContent {
      val activityContext = compose.activity
      CompositionLocalProvider(
        LocalContext provides ContextWrapper(activityContext),
        LocalLauncherPalette provides LauncherThemes.defaultPalette,
        LocalDensity provides
          Density(
            density = compose.activity.resources.displayMetrics.density,
            fontScale = 1.5f,
          ),
      ) {
        MaterialTheme(
          colorScheme = LauncherThemes.defaultPalette.colorScheme(),
          shapes = DesignTokens.shapes,
        ) {
          SettingsScreen(
            usageMeter = remember { AppUsageMeter(activityContext) },
            isCheckingUpdate = false,
            gameUrl = DEFAULT_GAME_URL,
            onGameUrlChange = {},
            onBack = {},
            onOpenDiagnostics = {},
            onOpenUpdates = {},
            onCheckUpdates = {},
          )
        }
      }
    }

    compose.onNodeWithText("Settings").assertIsDisplayed()
    compose.onNodeWithText("Search settings").assertIsDisplayed()
    compose.onNodeWithText("Advanced settings").performClick()
    compose.onNodeWithText("Reduce motion").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun translatedAddonRemovalDialogRemainsReadableAtLargeFontScale() {
    val configuration =
      Configuration(compose.activity.resources.configuration).apply {
        setLocale(Locale("es"))
      }
    val localizedContext = compose.activity.createConfigurationContext(configuration)
    compose.setContent {
      CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides configuration,
        LocalResources provides localizedContext.resources,
        LocalLauncherPalette provides LauncherThemes.defaultPalette,
        LocalDensity provides
          Density(
            density = compose.activity.resources.displayMetrics.density,
            fontScale = 1.5f,
          ),
      ) {
        MaterialTheme(
          colorScheme = LauncherThemes.defaultPalette.colorScheme(),
          shapes = DesignTokens.shapes,
        ) {
          AddonManagerScreen(
            snapshot =
              AddonLibrarySnapshot(
                revision = "test",
                addons =
                  listOf(
                    addon(title = "Example Addon", folder = "ExampleAddon", enabled = true),
                  ),
              ),
            busy = false,
            message = null,
            onImport = {},
            onToggle = { _, _ -> },
            onExport = {},
            onRemove = {},
            onBack = {},
          )
        }
      }
    }

    compose.onNodeWithContentDescription("Más acciones de Example Addon").performClick()
    // The popup and confirmation dialog both use the Spanish resources supplied to Compose.
    compose.onNodeWithText("Eliminar").performClick()
    compose
      .onNodeWithText(
        "¿Eliminar ExampleAddon de este dispositivo? Esta acción no se puede deshacer.",
      )
      .assertIsDisplayed()
  }

  private class TestLifecycleContext(base: Context) : ContextWrapper(base), LifecycleOwner {
    val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
      get() = registry
  }

  private fun addon(
    title: String,
    folder: String,
    enabled: Boolean,
    dependencies: List<String> = emptyList(),
  ) =
    AddonLibraryItem(
      title = title,
      folder = folder,
      version = "1.0",
      interfaceVersion = "30300",
      notes = "Test addon details",
      dependencies = dependencies,
      sizeBytes = 1024L,
      filesCount = 1,
      enabled = enabled,
      importedAt = 1L,
      warnings = emptyList(),
    )
}

package com.neonyne.lasthavenlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-contract regressions for the Addon Manager's same-session integration (issue #170). */
class AddonManagerIntegrationTest {
  private val sourceRoot =
    File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")

  private fun source(name: String): String =
    File(sourceRoot, "com/neonyne/lasthavenlauncher/$name").readText()

  @Test
  fun managerReturnRefreshesBridgeSnapshotWithoutStartingOrReplacingGameSession() {
    val main = source("MainActivity.kt")
    val managerBranch =
      main.substringAfter("Screen.AddonManager ->").substringBefore("Screen.Diagnostics ->")
    assertTrue(managerBranch.contains("addonBridgeController.refreshSnapshot()"))
    assertTrue(managerBranch.contains("LauncherNavigationPolicy.popAddonManager(navigation)"))
    assertTrue(!managerBranch.contains("startGame("))
    assertTrue(!managerBranch.contains("restoreGame("))
  }

  @Test
  fun managerChangesAreMarkedPendingAndOnlyClearedAfterSuccessfulExplicitReload() {
    val main = source("MainActivity.kt")
    assertTrue(main.contains("var addonReloadRequired by remember { mutableStateOf(false) }"))
    assertTrue(main.contains("addonReloadRequired = true"))
    val reload =
      main.substringAfter("val reloadGame: () -> Unit =").substringBefore("val loadGameUrl:")
    assertTrue(
      reload.contains(
        "if (refreshed && requestedAddonRevision == addonRevision) addonReloadRequired = false",
      ),
    )
    val controller = source("GameSessionController.kt")
    val pageStop =
      controller.substringAfter("override fun onPageStop").substringBefore("override fun onCrash")
    assertTrue(pageStop.contains("attempt.onPageStop(callbackGeneration, success)"))
    assertTrue(pageStop.contains("attempt.onUnmatchedPageStop(success)"))
    val completion =
      controller
        .substringAfter("private fun completeNavigation")
        .substringBefore("private fun failReload")
    assertTrue(
      completion
        .substringAfter("if (succeeded)")
        .substringBefore("else")
        .contains("completed?.invoke()"),
    )
    val cancellation =
      controller
        .substringAfter("internal fun cancelNavigation")
        .substringBefore("internal fun setProcessRecoveryAction")
    assertTrue(cancellation.contains("cancelReload()"))
    assertTrue(cancellation.contains("session?.stop()"))
  }

  @Test
  fun managerHostReportsLibraryRevisionChangesAndKeepsOperationsSerialized() {
    val host = source("AddonManagerHost.kt")
    assertTrue(host.contains("initialRevision"))
    assertTrue(host.contains("libraryChanged = true"))
    assertTrue(host.contains("BackHandler {"))
    assertTrue(host.contains("if (!busy) onBack(libraryChanged)"))
    assertTrue(host.contains("executor.execute"))
  }

  @Test
  fun archiveImportExposesEveryRequiredOperationStage() {
    val archive = source("AddonArchive.kt")
    val repository = source("AddonLibraryRepository.kt")
    val host = source("AddonManagerHost.kt")
    listOf(
        "COPYING_ARCHIVE",
        "VALIDATING_ARCHIVE",
        "EXTRACTING_FILES",
        "INDEXING_ADDONS",
      )
      .forEach { stage ->
        assertTrue(archive.contains("onStage(AddonImportStage.$stage)"))
        assertTrue(host.contains("AddonImportStage.$stage ->"))
      }
    assertTrue(repository.contains("onStage(AddonImportStage.COMMITTING)"))
    assertTrue(repository.contains("onStage(AddonImportStage.COMPLETE)"))
  }

  @Test
  fun replacementRequiresNamedUserConfirmationBeforeLibraryTransaction() {
    val repository = source("AddonLibraryRepository.kt")
    val host = source("AddonManagerHost.kt")
    val screen = source("AddonManagerScreen.kt")
    val preflight = repository.indexOf("fun preflightImportZip")
    val commit = repository.indexOf("fun commitImportZip")
    val cancel = repository.indexOf("fun cancelImportZip")
    assertTrue(preflight >= 0 && commit > preflight && cancel > commit)
    assertTrue(repository.contains("current.revision == pending.indexRevision"))
    assertTrue(!host.contains("CompletableFuture"))
    assertTrue(host.contains("pendingImport"))
    assertTrue(screen.contains("folders.forEach"))
    assertTrue(screen.contains("onCancelReplacement"))
  }

  @Test
  fun runtimeNoticeNavigationIgnoresCallbacksFromReplacedOrCrashedSessions() {
    val controller = source("GameSessionController.kt")
    assertTrue(
      controller.contains(
        "fun isStaleSessionCallback(): Boolean = !callbackGate.accepts(callbackGeneration)",
      ),
    )
    val locationChange =
      controller
        .substringAfter("override fun onLocationChange")
        .substringBefore("override fun onLoadRequest")
    val guard = locationChange.indexOf("if (isStaleSessionCallback() || sessionCrashed) return")
    val update =
      locationChange.indexOf("transition { GameSessionActions.onLocationChange(it, url) }")
    assertTrue(guard >= 0 && update > guard)
  }

  @Test
  fun existingGameSessionControllerRemainsCompositionScopedAcrossManagerNavigation() {
    val main = source("MainActivity.kt")
    assertTrue(main.contains("val gameSessionController = remember { GameSessionController() }"))
    assertTrue(main.contains("session = gameSessionController.session"))
    assertTrue(main.contains("AddonManagerHost("))
    assertTrue(main.contains("val sessionLifecycleHost = remember"))
    assertTrue(main.contains("CompositionSessionLifecycleHost<org.mozilla.geckoview.GeckoSession>"))
    assertTrue(
      main.contains(
        "SideEffect { sessionLifecycleHost.updateSession(gameSessionController.session) }",
      ),
    )
    assertTrue(main.contains("DisposableEffect(sessionLifecycleHost)"))
    assertTrue(main.contains("onDispose { sessionLifecycleHost.dispose() }"))
    assertTrue(main.split("sessionLifecycleHost.dispose()").size == 2)
  }
}

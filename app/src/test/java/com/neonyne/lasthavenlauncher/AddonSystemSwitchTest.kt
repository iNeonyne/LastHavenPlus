package com.neonyne.lasthavenlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-contract regressions for the addon system master switch (issue #350). */
class AddonSystemSwitchTest {
  private val sourceRoot =
    File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")

  private fun source(name: String): String =
    File(sourceRoot, "com/neonyne/lasthavenlauncher/$name").readText()

  @Test
  fun `main activity persists the switch and waits for shutdown before reloading`() {
    val main = source("MainActivity.kt")

    assertTrue(
      main.contains("SettingsPreferencePolicy.KEY_ADDONS_ENABLED,") &&
        main.contains("SettingsPreferencePolicy.DEFAULT_ADDONS_ENABLED,"),
    )
    val update =
      main
        .substringAfter("val updateAddonSystemEnabled: (Boolean, Boolean) -> Unit = {")
        .substringBefore("val checkForUpdates")
    assertTrue(update.contains("KEY_ADDONS_ENABLED, enabled"))
    assertTrue(update.contains("addonBridgeController.activate()"))
    assertTrue(update.contains("addonBridgeController.deactivate(context)"))
    assertTrue(update.contains("gameSessionController.cancelNavigation()"))
    assertTrue(update.contains("gameSessionController.cancelReload()"))
    assertTrue(update.contains("if (ready && shouldReload) reloadGame()"))
    assertTrue(main.contains("LaunchedEffect(Unit) {\n    if (!addonSystemEnabled)"))
    assertTrue(
      main.contains(
        "updateAddonSystemEnabled(\n        values[SettingsPreferencePolicy.KEY_ADDONS_ENABLED]",
      ),
    )
    assertTrue(main.contains("pendingInitialStart"))
    assertTrue(main.contains("LaunchedEffect(addonSystemReady, pendingInitialStart)"))
  }

  @Test
  fun `disabled state skips bridge preparation before game navigation`() {
    val main = source("MainActivity.kt")

    val start =
      main.substringAfter("val startGame: () -> Unit = {").substringBefore("val checkForUpdates")
    assertTrue(start.contains("if (addonSystemEnabled) {"))
    assertTrue(start.contains("addonBridgeController.ensureInstalled(context) {"))
    assertTrue(start.indexOf("if (addonSystemEnabled)") < start.indexOf("ensureInstalled"))
    assertTrue(
      "the disabled path must still start the game and navigate",
      start.contains("gameSessionController.startGame(context, gameUrl)") &&
        start.contains("LauncherNavigationPolicy.startGame(navigation)"),
    )

    val load =
      main
        .substringAfter("val loadGameUrl: (String) -> Unit = {")
        .substringBefore("var pendingSettingsImport")
    assertTrue(load.contains("if (addonSystemEnabled) {"))
    assertTrue(load.contains("} else if (selection == gameUrlRevision &&"))
    assertTrue(load.contains("gameSessionController.loadGameUrl(context, selectedUrl)"))

    val reload =
      main.substringAfter("val reloadGame: () -> Unit = {").substringBefore("val loadGameUrl")
    assertTrue(reload.contains("if (addonSystemEnabled) {"))
    assertTrue(reload.contains("onComplete(true)"))
    assertTrue(reload.contains("addonBridgeController.ensureInstalled(context)"))
    assertTrue(reload.contains("addonBridgeController.refreshSnapshot(requireFresh = true) {"))
    assertTrue(
      "session binding stays wired so re-enabling binds on the next load",
      reload.contains("onSessionReady = addonBridgeController::setGameSession"),
    )
  }

  @Test
  fun `disabled state hides and guards every addon manager entry point`() {
    val main = source("MainActivity.kt")

    assertTrue(
      Regex(
          "LauncherNavigationPolicy\\.openAddonManager\\(\\s*navigation," +
            "\\s*Screen\\.Settings,\\s*addonSystemEnabled,",
        )
        .containsMatchIn(main),
    )
    val managerBranch =
      main.substringAfter("Screen.AddonManager ->").substringBefore("Screen.Diagnostics ->")
    assertTrue(managerBranch.contains("if (addonSystemEnabled) {"))
    assertTrue(managerBranch.contains("LaunchedEffect(Unit) {"))
    assertTrue(managerBranch.contains("LauncherNavigationPolicy.popAddonManager(navigation)"))

    val settings = source("SettingsDialogs.kt")
    val section =
      settings
        .substringAfter("SettingsDestination.ADDON_PREFERENCES -> {")
        .substringBefore("SettingsDestination.STORAGE_DATA")
    assertTrue(section.contains("settings_addons_enabled"))
    assertTrue(section.contains("checked = addonsEnabled,"))
    assertTrue(section.contains("if (addonsEnabled) {"))
    assertTrue(section.contains("OutlinedButton(onClick = onOpenAddonManager"))
    val search =
      settings.substringAfter("val managerEntry =").substringBefore(".filter { \"${'$'}{it.title}")
    assertTrue(search.contains("if (addonsEnabled) {"))
    assertTrue(search.contains("settings_manage_addons"))
    assertTrue(search.contains("} else {") && search.contains("emptyList()"))
  }

  @Test
  fun `deactivation waits for in-flight installation and removes persisted extensions`() {
    val controller = source("AddonBridgeController.kt")
    val deactivate =
      controller
        .substringAfter("fun deactivate(context: Context, onComplete: (Boolean) -> Unit = {})")
        .substringBefore("private fun failInstallationCallbacks()")
    val ensure =
      controller
        .substringAfter("fun ensureInstalled(context: Context")
        .substringBefore("fun setGameSession")

    assertTrue(deactivate.contains("deactivationInFlight = true"))
    assertTrue(deactivate.contains("pendingInstallation"))
    assertTrue(deactivate.contains("completeSnapshot(false)"))
    assertTrue(deactivate.contains("disconnectAllPorts()"))
    assertTrue(deactivate.contains("clearPendingRequests()"))
    assertTrue(deactivate.contains("gameSession = null"))
    assertTrue(deactivate.contains("uninstallPersistedExtension(context)"))
    assertTrue(deactivate.contains("uninstallExtension(context, installed)"))
    assertTrue(ensure.contains("if (!addonSystemEnabled || deactivationInFlight)"))
    assertTrue(
      ensure.indexOf("if (!addonSystemEnabled || deactivationInFlight)") <
        ensure.indexOf("GeckoRuntimeProvider.get(context)"),
    )
    assertTrue(
      ensure.indexOf("if (!addonSystemEnabled || deactivationInFlight)") <
        ensure.indexOf("ensureBuiltIn("),
    )
    assertTrue(deactivate.contains("addonSystemEnabled = false"))
    assertTrue(deactivate.contains("bridgeExtension = null"))
    assertTrue(deactivate.contains("setMessageDelegate(null"))
    val setSession =
      controller.substringAfter("fun setGameSession(session: GeckoSession?)").substringBefore("fun")
    val refresh =
      controller
        .substringAfter("fun refreshSnapshot")
        .substringBefore("private fun completeSnapshot")
    val messageDelegate =
      controller
        .substringAfter("private val messageDelegate")
        .substringBefore("private val portDelegate")
    val portDelegate =
      controller
        .substringAfter("private val portDelegate")
        .substringBefore("private companion object")

    assertTrue(setSession.contains("if (!addonSystemEnabled || deactivationInFlight)"))
    assertTrue(refresh.contains("if (!addonSystemEnabled || deactivationInFlight)"))
    assertTrue(messageDelegate.contains("!addonSystemEnabled"))
    assertTrue(portDelegate.contains("!addonSystemEnabled || deactivationInFlight"))
    assertTrue(
      "deactivation clears runtime payloads without deleting installed addon files",
      deactivate.contains("cachedSnapshot = null") &&
        deactivate.contains("payloadErrorCode = \"unavailable\"") &&
        !deactivate.contains("deleteRecursively"),
    )
  }

  @Test
  fun `backup treats the addon switch as an additive optional version one key`() {
    val backup = source("SettingsBackup.kt")

    assertTrue(
      backup.contains("SettingsPreferencePolicy.KEY_ADDONS_ENABLED to SettingType.BOOLEAN,"),
    )
    val decode =
      backup
        .substringAfter("fun decode(text: String)")
        .substringBefore("private fun normalizeString")
    assertTrue(decode.contains("key in optionalKeys"))
    assertTrue(
      backup.contains(
        "private val optionalKeys = setOf(SettingsPreferencePolicy.KEY_ADDONS_ENABLED)",
      ),
    )
  }
}

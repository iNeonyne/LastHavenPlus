package com.neonyne.lasthavenlauncher

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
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
          message = null,
          onImport = {},
          onToggle = { _, _ -> },
          onExport = {},
          onRemove = {},
          onBack = {},
        )
      }
    }

    compose.onNodeWithText("Enabled Addon").assertIsDisplayed()
    compose.onNodeWithText("Enabled").assertExists()
    compose.onNodeWithText("Disabled").assertExists()
    compose.onNodeWithText("Blocked").assertExists()
  }

  @Test
  fun addonManagerInvokesToggleExportAndConfirmedRemovalCallbacks() {
    val toggles = mutableListOf<Pair<String, Boolean>>()
    val exports = mutableListOf<String>()
    val removals = mutableListOf<String>()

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
          onImport = {},
          onToggle = { folder, enabled -> toggles += folder to enabled },
          onExport = exports::add,
          onRemove = removals::add,
          onBack = {},
        )
      }
    }

    compose.onNodeWithContentDescription("Toggle Example Addon").performClick()
    compose.onNodeWithContentDescription("More actions for Example Addon").performClick()
    compose.onNodeWithText("Export ZIP").performClick()
    compose.onNodeWithContentDescription("More actions for Example Addon").performClick()
    compose.onNodeWithText("Remove").performClick()
    compose.onNodeWithText("Remove addon?").assertIsDisplayed()
    compose.onNodeWithText("Remove").performClick()

    assertEquals(listOf("ExampleAddon" to false), toggles)
    assertEquals(listOf("ExampleAddon"), exports)
    assertEquals(listOf("ExampleAddon"), removals)
  }

  @Test
  fun settingsNavigationShowsSeparateGameNetworkAndApplicationDestinations() {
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

    compose.onNodeWithText("Game server").assertIsDisplayed()
    compose.onNodeWithText("Network & storage").performClick()
    compose.onNodeWithText("This app session").assertIsDisplayed()
    compose.onNodeWithText("Lifetime total (tracked)").assertExists()
    compose.onNodeWithText("Application").performClick()
    compose.onNodeWithText("Game engine: Mozilla GeckoView 161 Stable").assertIsDisplayed()
    compose.onNodeWithText("Check for updates").assertExists()
    compose.onNodeWithText("App diagnostics").assertExists()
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

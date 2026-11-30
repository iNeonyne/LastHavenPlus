package com.neonyne.lasthavenlauncher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-contract regressions for the Android Back menu discovery hint (issue #222). */
class GameBackHintContractTest {
  private val sourceRoot =
    File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")

  private fun source(name: String): String =
    File(sourceRoot, "com/neonyne/lasthavenlauncher/$name").readText()

  @Test
  fun `hint dismissal is persisted once and stays out of backups`() {
    val main = source("MainActivity.kt")
    val state =
      main
        .substringAfter("var backHintDismissed by remember {")
        .substringBefore("val dismissBackHint")
    assertTrue(
      state.contains("SettingsPreferencePolicy.KEY_BACK_MENU_HINT_DISMISSED,") &&
        state.contains("SettingsPreferencePolicy.DEFAULT_BACK_MENU_HINT_DISMISSED,"),
    )
    val dismiss =
      main
        .substringAfter("val dismissBackHint: () -> Unit = {")
        .substringBefore("\n  }")
    assertTrue(
      dismiss.contains(".putBoolean(SettingsPreferencePolicy.KEY_BACK_MENU_HINT_DISMISSED, true)") &&
        dismiss.contains(".commit()"),
    )
    val backup = source("SettingsBackup.kt")
    assertFalse(
      "one-time UI state must stay out of the settings backup allowlist",
      backup.contains("KEY_BACK_MENU_HINT_DISMISSED"),
    )
  }

  @Test
  fun `hint renders only through the policy gate on the presented game`() {
    val main = source("MainActivity.kt")
    val gate = main.substringAfter("BackHintPolicy.shouldShow(").substringBefore("BackMenuHint(")
    assertTrue(gate.contains("backHintDismissed,"))
    assertTrue(gate.contains("navigation.menuVisible,"))
    assertTrue(gate.contains("gameUiState.presentation == GameLoadPresentation.Game"))
    assertTrue(main.contains("BackMenuHint("))
    assertTrue(main.contains("Modifier.align(Alignment.BottomCenter)"))
    val gameBranch = main.substringAfter("Screen.Game -> {").substringBefore("Screen.Settings ->")
    assertTrue(gameBranch.contains("GameScreen("))
    assertTrue(gameBranch.contains("session = gameSessionController.session"))
    assertTrue(gameBranch.contains("Box(modifier = Modifier.fillMaxSize())"))
  }

  @Test
  fun `opening the menu counts as discovery and dismisses the hint`() {
    val main = source("MainActivity.kt")
    val effect =
      main
        .substringAfter("LaunchedEffect(navigation.menuVisible)")
        .substringBefore("Box(modifier = Modifier.fillMaxSize())")
    assertTrue(effect.contains("BackHintPolicy.shouldDismissOnMenuOpen(backHintDismissed)"))
    assertTrue(effect.contains("dismissBackHint()"))
  }

  @Test
  fun `hint auto dismisses without stealing focus and stays out of the menu`() {
    val screen = source("GameScreen.kt")
    val hint = screen.substringAfter("internal fun BackMenuHint(")
    assertTrue(hint.contains("delay(BackHintPolicy.AUTO_DISMISS_MS)"))
    assertTrue(hint.contains("onDismiss()"))
    assertTrue(hint.contains("LiveRegionMode.Polite"))
    assertFalse(hint.contains("FocusRequester"))
    val menu = source("GameMenuScreen.kt")
    assertFalse("the menu itself must not carry the hint", menu.contains("BackMenuHint"))
  }

  private fun defaultStrings(): String =
    (File("src/main/res/values/strings.xml").takeIf(File::isFile)
      ?: File("app/src/main/res/values/strings.xml"))
      .readText()

  @Test
  fun `hint resources are declared once and the menu stays intact`() {
    val strings = defaultStrings()
    assertEquals(1, Regex("name=\"back_menu_hint\"").findAll(strings).count())
    assertEquals(1, Regex("name=\"action_dismiss\"").findAll(strings).count())
    val menu = source("GameMenuScreen.kt")
    assertTrue(menu.contains("onReload"))
    assertTrue(menu.contains("onSettings"))
    assertTrue(menu.contains("onReturnToGame"))
  }
}

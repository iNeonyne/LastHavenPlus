package com.neonyne.lasthavenlauncher

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackMenuHintUiTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun hintIsPoliteToTalkBackAndDismissesOnRequest() {
    var dismissed = false
    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        BackMenuHint(onDismiss = { dismissed = true })
      }
    }

    val hint = compose.onNodeWithText("Tip: Android Back opens the launcher menu.")
    hint.assertIsDisplayed()
    assertEquals(
      LiveRegionMode.Polite,
      hint.fetchSemanticsNode().config[SemanticsProperties.LiveRegion],
    )
    compose.onNodeWithText("Dismiss").performClick()
    assertTrue(dismissed)
  }

  @Test
  fun hintAutoDismissesAfterItsShortDisplayWindow() {
    var dismissed = false
    compose.setContent {
      MaterialTheme(colorScheme = DesignTokens.colorScheme(), shapes = DesignTokens.shapes) {
        BackMenuHint(onDismiss = { dismissed = true })
      }
    }

    compose.waitForIdle()
    compose.mainClock.advanceTimeBy(BackHintPolicy.AUTO_DISMISS_MS + 1L)
    compose.waitForIdle()

    assertTrue(dismissed)
  }
}

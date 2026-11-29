package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherHapticsPolicyTest {
  @Test
  fun `disabled haptics never invoke Play feedback`() {
    var feedbackCount = 0

    LauncherHapticsPolicy.performPlayFeedback(enabled = false) { feedbackCount += 1 }

    assertEquals(0, feedbackCount)
  }

  @Test
  fun `enabled haptics invoke Play feedback once`() {
    var feedbackCount = 0

    LauncherHapticsPolicy.performPlayFeedback(enabled = true) { feedbackCount += 1 }

    assertEquals(1, feedbackCount)
  }
}

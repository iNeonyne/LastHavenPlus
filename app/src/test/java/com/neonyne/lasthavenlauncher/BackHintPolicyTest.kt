package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackHintPolicyTest {
  @Test
  fun hintShowsOnlyForUndismissedPresentedGameWithClosedMenu() {
    assertTrue(
      BackHintPolicy.shouldShow(dismissed = false, menuVisible = false, gamePresented = true),
    )
    assertFalse(
      BackHintPolicy.shouldShow(dismissed = true, menuVisible = false, gamePresented = true),
    )
    assertFalse(
      BackHintPolicy.shouldShow(dismissed = false, menuVisible = true, gamePresented = true),
    )
    assertFalse(
      BackHintPolicy.shouldShow(dismissed = false, menuVisible = false, gamePresented = false),
    )
    assertFalse(
      BackHintPolicy.shouldShow(dismissed = true, menuVisible = true, gamePresented = false),
    )
  }

  @Test
  fun menuOpenAlwaysDismissesTheHintWhileItIsStillEligible() {
    assertTrue(BackHintPolicy.shouldDismissOnMenuOpen(dismissed = false))
    assertFalse(BackHintPolicy.shouldDismissOnMenuOpen(dismissed = true))
  }

  @Test
  fun autoDismissStaysBriefAndNonBlocking() {
    assertTrue(BackHintPolicy.AUTO_DISMISS_MS > 0L)
    assertTrue(BackHintPolicy.AUTO_DISMISS_MS <= 10_000L)
  }
}

package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Test
import org.mozilla.geckoview.WebRequestError

/** Pin of the coarse GeckoView load-error categorization shown on the game screen (issue #12). */
class GameLoadErrorPolicyTest {
  @Test
  fun `network category maps to Network`() {
    assertEquals(
      GameLoadErrorCategory.Network,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_NETWORK),
    )
  }

  @Test
  fun `security category maps to Security`() {
    assertEquals(
      GameLoadErrorCategory.Security,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_SECURITY),
    )
  }

  @Test
  fun `content and proxy categories map to Server`() {
    assertEquals(
      GameLoadErrorCategory.Server,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_CONTENT),
    )
    assertEquals(
      GameLoadErrorCategory.Server,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_PROXY),
    )
  }

  @Test
  fun `unknown safebrowsing and uri categories fail safe to Unknown`() {
    assertEquals(
      GameLoadErrorCategory.Unknown,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_UNKNOWN),
    )
    assertEquals(
      GameLoadErrorCategory.Unknown,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_SAFEBROWSING),
    )
    assertEquals(
      GameLoadErrorCategory.Unknown,
      GameLoadErrorPolicy.categorize(WebRequestError.ERROR_CATEGORY_URI),
    )
  }

  @Test
  fun `unrecognized category values fail safe to Unknown`() {
    assertEquals(GameLoadErrorCategory.Unknown, GameLoadErrorPolicy.categorize(12345))
    assertEquals(GameLoadErrorCategory.Unknown, GameLoadErrorPolicy.categorize(-1))
    assertEquals(GameLoadErrorCategory.Unknown, GameLoadErrorPolicy.categorize(Int.MAX_VALUE))
  }

  @Test
  fun `pinned artifact exposes the WebRequestError category constants used by the policy`() {
    val type = Class.forName("org.mozilla.geckoview.WebRequestError")
    listOf(
        "ERROR_CATEGORY_UNKNOWN",
        "ERROR_CATEGORY_SECURITY",
        "ERROR_CATEGORY_NETWORK",
        "ERROR_CATEGORY_CONTENT",
        "ERROR_CATEGORY_URI",
        "ERROR_CATEGORY_PROXY",
        "ERROR_CATEGORY_SAFEBROWSING",
    )
    .forEach { name ->
        val field = type.getField(name)
        assertEquals(
            "WebRequestError.$name must remain an int constant",
            Int::class.java,
            field.type,
        )
    }
  }
}

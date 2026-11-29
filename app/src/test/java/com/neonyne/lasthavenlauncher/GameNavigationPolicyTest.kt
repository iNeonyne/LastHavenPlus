package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

class GameNavigationPolicyTest {
  @Test
  fun doesNotFilterDestinationsBySchemeHostPortOrUrlSyntax() {
    val destinations =
      listOf(
        "https://lasthavens.com/play",
        "http://example.com:8080/path",
        "https://127.0.0.1:9443/",
        "javascript:alert(1)",
        "file:///data/local/tmp/page.html",
        "data:text/html,hello",
        "intent://example.com/path",
        "custom-scheme:anything",
        "about:blank",
        "",
        "not a URL",
      )

    destinations.forEach { destination ->
      assertTrue(
        "Application policy unexpectedly blocked: $destination",
        GameNavigationPolicy.allows(destination),
      )
    }
  }

  @Test
  fun correlatesNavigationWithoutRestrictingRedirectDestinations() {
    assertTrue(
      GameNavigationPolicy.matchesRequestedNavigation(
        "https://lasthavens.com/play",
        "https://login.example.net:9443/callback",
      ),
    )
    assertTrue(
      GameNavigationPolicy.matchesRequestedNavigation(
        "javascript:history.back()",
        "about:blank",
      ),
    )
  }
}

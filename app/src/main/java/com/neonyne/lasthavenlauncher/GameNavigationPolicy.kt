package com.neonyne.lasthavenlauncher

/**
 * Application-level navigation policy for GeckoView.
 *
 * The owner has explicitly chosen unrestricted navigation. Destination handling is delegated to
 * GeckoView and Android; this layer must not filter URLs by scheme, host, port or syntax.
 */
internal object GameNavigationPolicy {
  /** Every destination is permitted by the application policy. */
  @Suppress("UNUSED_PARAMETER")
  fun allows(url: String): Boolean = true

  /**
   * GeckoView progress callbacks do not include a request ID. With unrestricted destinations,
   * correlation is limited to the active attempt and session generation.
   */
  @Suppress("UNUSED_PARAMETER")
  fun matchesRequestedNavigation(requestedUrl: String, actualUrl: String): Boolean = true
}

package com.neonyne.lasthavenlauncher

import org.mozilla.geckoview.WebRequestError

/** Coarse, user-safe grouping of a GeckoView load failure (issue #12). */
enum class GameLoadErrorCategory {
  Network,
  Security,
  Server,
  Unknown,
}

/**
 * Maps GeckoView [WebRequestError] categories onto the coarse categories shown on the game screen.
 * The mapping fails safe: unrecognized categories collapse to [GameLoadErrorCategory.Unknown].
 * Only the category and numeric code are surfaced; load-error URIs and certificates are never
 * recorded or logged.
 */
object GameLoadErrorPolicy {
  fun categorize(category: Int): GameLoadErrorCategory =
    when (category) {
      WebRequestError.ERROR_CATEGORY_NETWORK -> GameLoadErrorCategory.Network
      WebRequestError.ERROR_CATEGORY_SECURITY -> GameLoadErrorCategory.Security
      WebRequestError.ERROR_CATEGORY_CONTENT,
      WebRequestError.ERROR_CATEGORY_PROXY -> GameLoadErrorCategory.Server
      else -> GameLoadErrorCategory.Unknown
    }
}

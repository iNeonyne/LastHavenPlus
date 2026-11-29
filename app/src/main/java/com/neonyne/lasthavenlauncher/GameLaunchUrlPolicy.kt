package com.neonyne.lasthavenlauncher

import java.net.URI

/** Keeps persisted game-server selections on the supported /play entry point. */
internal object GameLaunchUrlPolicy {
  fun normalize(url: String?): String =
    if (validatedHost(url) == "alt.lasthavens.com") ALTERNATE_GAME_URL else DEFAULT_GAME_URL

  fun validatedHost(url: String?): String? {
    val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    if (uri.rawUserInfo != null || (uri.port != -1 && uri.port != 443)) return null
    if (uri.rawQuery != null || uri.rawFragment != null) return null

    return when (val host = uri.host?.lowercase()) {
      "lasthavens.com",
      "alt.lasthavens.com" -> host
      else -> null
    }
  }
}

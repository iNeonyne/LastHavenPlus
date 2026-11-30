package com.neonyne.lasthavenlauncher

import java.util.UUID

internal class StartupDiagnostics(private val now: () -> Long) {
  private var attempt = UUID.randomUUID()
  private var started = now()
  private val reported = mutableSetOf<String>()
  private var versionReported = false

  fun begin() {
    attempt = UUID.randomUUID()
    started = now()
    reported.clear()
  }

  fun event(label: String): String = "Startup $attempt +${now() - started}ms | $label"

  fun versionEvent(): String? {
    if (versionReported) return null
    versionReported = true
    return event(
      "GeckoView ${org.mozilla.geckoview.BuildConfig.GRE_MILESTONE} " +
        "(build ${org.mozilla.geckoview.BuildConfig.MOZ_APP_BUILDID})",
    )
  }

  fun pageDetail(detail: String): String? {
    if (detail.length > 80 || !allowed.matches(detail)) return null
    if (reported.size >= 16 || !reported.add(detail)) return null
    return event(detail)
  }

  private companion object {
    val allowed =
      Regex(
        "uncaught (?:error|typeerror|referenceerror|syntaxerror|rangeerror|errorevent) " +
          "(?:unknown|(?:main|game|index)\\.js) [0-9]{1,6}:[0-9]{1,6}" +
          "(?: (?:unknown|(?:main|game|index)\\.js) [0-9]{1,6}:[0-9]{1,6}){0,3}" +
          "|unhandled rejection" +
          "|bridge (?:publish_failed|plan_failed|bundle_failed|startup_timeout" +
            "|handshake_failed|reconnect_failed|port_disconnected)",
      )
  }
}

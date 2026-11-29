package com.neonyne.lasthavenlauncher

import java.util.UUID

internal class StartupDiagnostics(private val now: () -> Long) {
  private var attempt = UUID.randomUUID()
  private var started = now()
  private val reported = mutableSetOf<String>()

  fun begin() {
    attempt = UUID.randomUUID()
    started = now()
    reported.clear()
  }

  fun event(label: String): String = "Startup $attempt +${now() - started}ms | $label"

  fun pageDetail(detail: String): String? {
    if (detail.length > 80 || !allowed.matches(detail)) return null
    if (reported.size >= 16 || !reported.add(detail)) return null
    return event(detail)
  }

  private companion object {
    val allowed =
      Regex(
        """uncaught (?:error|typeerror|referenceerror|syntaxerror|rangeerror|errorevent) (?:unknown|(?:main|game|index)\.js) [0-9]{1,6}:[0-9]{1,6}|unhandled rejection|bridge (?:publish_failed|plan_failed|bundle_failed|startup_timeout|handshake_failed|reconnect_failed|port_disconnected)""",
      )
  }
}

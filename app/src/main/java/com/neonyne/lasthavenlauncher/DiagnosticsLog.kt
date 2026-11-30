package com.neonyne.lasthavenlauncher

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val DIAGNOSTICS_REFRESH_INTERVAL_SECONDS = 3
internal const val DIAGNOSTICS_REFRESH_INTERVAL_MS = DIAGNOSTICS_REFRESH_INTERVAL_SECONDS * 1_000L

internal data class DiagnosticsSummary(
  val entries: Int,
  val warnings: Int,
  val errors: Int,
)

private val diagnosticLevelPattern = Regex("""^[0-9 .:-]+ ([IWE])/""")

internal fun summarizeDiagnosticEntries(content: String): DiagnosticsSummary {
  var entries = 0
  var warnings = 0
  var errors = 0
  content.lineSequence().forEach { line ->
    val level = diagnosticLevelPattern.find(line)?.groupValues?.getOrNull(1) ?: return@forEach
    entries++
    when (level) {
      "W" -> warnings++
      "E" -> errors++
    }
  }
  return DiagnosticsSummary(entries, warnings, errors)
}

internal enum class DiagnosticsAction {
  READ,
  CLEAR,
}

internal sealed interface DiagnosticsState {
  // Each accepted request needs its own identity for the composition effect.
  class Loading(val action: DiagnosticsAction) : DiagnosticsState

  data class Loaded(val content: String) : DiagnosticsState {
    val displayText: String by lazy { formatStartupEntries(content) }
  }

  data object Cleared : DiagnosticsState

  data class Failed(val action: DiagnosticsAction) : DiagnosticsState
}

internal class DiagnosticsLog(
  private val read: () -> String,
  private val clear: () -> Unit,
  private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  constructor(
    context: Context,
  ) : this(LocalDiagnosticsStorage(context))

  constructor(
    storage: DiagnosticsStorage,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
  ) : this({ storage.read() }, { storage.clear() }, dispatcher)

  suspend fun execute(action: DiagnosticsAction): DiagnosticsState =
    withContext(dispatcher) {
      try {
        when (action) {
          DiagnosticsAction.READ -> DiagnosticsState.Loaded(read())
          DiagnosticsAction.CLEAR -> {
            clear()
            DiagnosticsState.Cleared
          }
        }
      } catch (_: IOException) {
        DiagnosticsState.Failed(action)
      } catch (_: SecurityException) {
        DiagnosticsState.Failed(action)
      }
    }
}

private val startupLine =
  Regex("""^([0-9 .:-]+) ([IWE])/[^:]+: Startup ([0-9a-f-]{36}) (\+[0-9]+ms) \| (.+)$""")

internal fun formatStartupEntries(content: String): String = buildString {
  var currentAttempt: String? = null
  for (line in content.lineSequence()) {
    val entry = startupLine.matchEntire(line)
    if (entry == null) {
      appendLine(line)
      continue
    }
    val (timestamp, level, attempt, elapsed, detail) = entry.destructured
    if (currentAttempt != attempt) {
      appendLine()
      appendLine("Startup $attempt")
      currentAttempt = attempt
    }
    val severity =
      when (level) {
        "E" -> "Error"
        "W" -> "Warning"
        else -> "Info"
      }
    appendLine("$timestamp  $elapsed  $severity  $detail")
  }
}
  .removeSuffix("\n")

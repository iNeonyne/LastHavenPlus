package com.neonyne.lasthavenlauncher

import android.content.Context
import java.io.File

/** Allowlisted severity a structured diagnostic event may carry. */
enum class DiagnosticsEventLevel {
  INFO,
  WARNING,
  ERROR,
}

internal fun DiagnosticsEventLevel.toLevelCode(): String =
  when (this) {
    DiagnosticsEventLevel.INFO -> "I"
    DiagnosticsEventLevel.WARNING -> "W"
    DiagnosticsEventLevel.ERROR -> "E"
  }

/**
 * Structured diagnostic event for producers. The allowlisted fields are the level, the component
 * tag and a short message; recording stays on the existing sanitized, capped write path and never
 * adds fields to the persisted log format.
 */
data class DiagnosticsEvent(
  val level: DiagnosticsEventLevel,
  val tag: String,
  val message: String,
)

/**
 * Minimal storage and export boundary for the diagnostics log. There is one production
 * implementation; tests inject fakes to exercise read, clear and export failure paths.
 */
internal interface DiagnosticsStorage {
  /** Enqueues one event without blocking. Returns false when submission failed; never throws. */
  fun record(event: DiagnosticsEvent): Boolean

  fun read(): String

  fun clear()

  fun export(): String
}

internal class LocalDiagnosticsStorage(private val context: Context) : DiagnosticsStorage {
  override fun record(event: DiagnosticsEvent): Boolean =
    runCatching { Diagnostics.record(context, event) }.getOrDefault(false)

  override fun read(): String = Diagnostics.read(context)

  override fun clear() {
    Diagnostics.clear(context)
  }

  override fun export(): String = Diagnostics.exportEntries(diagnosticsDirectory(context))
}

internal fun diagnosticsDirectory(context: Context): File =
  File(context.applicationContext.filesDir, "diagnostics")

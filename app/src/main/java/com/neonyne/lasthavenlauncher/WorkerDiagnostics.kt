package com.neonyne.lasthavenlauncher

/**
 * Bounded, parsed view of the addon worker diagnostics snapshot relayed from the game page
 * (issue #293). Every field is clamped to safe ranges; values the runtime cannot observe reliably
 * (Emscripten pthread occupancy) are never surfaced as measured state.
 */
internal data class WorkerDiagnosticsSnapshot(
  val liveWorkers: Long,
  val maxWorkers: Long,
  val bootedTotal: Long,
  val failedTotal: Long,
  val terminatedTotal: Long,
  val hardwareConcurrency: Int?,
  val requestGranted: Long,
  val requestPeakGranted: Long,
  val requestQueued: Long,
  val requestPeakQueued: Long,
  val maxInflightRequests: Long,
  val maxPendingRequests: Long,
  val maskShared: Boolean,
  val maskBytes: Long,
  val maxMaskBytes: Long,
  val maskBootsServed: Long,
  val maskFallbackCopies: Long,
  val maskAggregateBytes: Long,
  val workers: List<WorkerDiagnosticsEntry>,
  val capturedAtMs: Long,
)

internal data class WorkerDiagnosticsEntry(
  val id: Long,
  val name: String,
  val state: String,
  val createdAtMs: Long,
  val lastChangeMs: Long,
)

/**
 * Strict allowlist parser for worker diagnostics snapshots. The snapshot crosses the addon bridge
 * from the page world, so only known primitive fields are accepted and every value is
 * bounds-checked before display.
 */
internal object WorkerDiagnosticsParser {
  const val MAX_WORKERS = 512
  private const val MAX_COUNT = 1000000000L
  private const val MAX_CORES = 1024
  private const val MAX_TIMESTAMP_MS = 4102444800000L
  private const val MAX_NAME_CHARS = 32
  private const val DEFAULT_WORKER_NAME = "pthread"
  private const val UNKNOWN_STATE = "unknown"
  private val KNOWN_STATES = setOf("booting", "ready", "failed", "terminated")
  private val NAME_PATTERN = Regex("[^A-Za-z0-9._-]")

  /** Parses a sanitized snapshot map; returns null when required fields are missing. */
  fun parse(snapshot: Any?): WorkerDiagnosticsSnapshot? {
    if (snapshot !is Map<*, *>) return null
    val totals = snapshot["totals"] as? Map<*, *> ?: return null
    val workersJson = snapshot["workers"] as? List<*> ?: return null
    val pressure = snapshot["requestPressure"] as? Map<*, *>
    val mask = snapshot["mask"] as? Map<*, *>
    val workers = ArrayList<WorkerDiagnosticsEntry>()
    for (raw in workersJson) {
      if (workers.size >= MAX_WORKERS) break
      parseEntry(raw)?.let { workers.add(it) }
    }
    return WorkerDiagnosticsSnapshot(
      liveWorkers = boundedCount(snapshot["liveWorkers"]),
      maxWorkers = boundedCount(snapshot["maxWorkers"]),
      bootedTotal = boundedCount(totals["booted"]),
      failedTotal = boundedCount(totals["failed"]),
      terminatedTotal = boundedCount(totals["terminated"]),
      hardwareConcurrency = boundedCores(snapshot["hardwareConcurrency"]),
      requestGranted = boundedCount(pressure?.get("granted")),
      requestPeakGranted = boundedCount(pressure?.get("peakGranted")),
      requestQueued = boundedCount(pressure?.get("queued")),
      requestPeakQueued = boundedCount(pressure?.get("peakQueued")),
      maxInflightRequests = boundedCount(pressure?.get("maxInflight")),
      maxPendingRequests = boundedCount(pressure?.get("maxPending")),
      maskShared = mask?.get("shared") == true,
      maskBytes = boundedCount(mask?.get("maskBytes")),
      maxMaskBytes = boundedCount(mask?.get("maxMaskBytes")),
      maskBootsServed = boundedCount(mask?.get("bootsServed")),
      maskFallbackCopies = boundedCount(mask?.get("fallbackCopies")),
      maskAggregateBytes = boundedCount(mask?.get("aggregateMaskBytesAllocated")),
      workers = workers,
      capturedAtMs = boundedTimestamp(snapshot["capturedAt"]),
    )
  }

  private fun parseEntry(raw: Any?): WorkerDiagnosticsEntry? {
    val fields = raw as? Map<*, *> ?: return null
    return WorkerDiagnosticsEntry(
      id = boundedCount(fields["id"]),
      name = safeName(fields["name"]),
      state = safeState(fields["state"]),
      createdAtMs = boundedTimestamp(fields["createdAt"]),
      lastChangeMs = boundedTimestamp(fields["lastChange"]),
    )
  }

  /** Accept integral numeric values only; never silently truncate a fractional JSON number. */
  private fun integralLong(value: Any?): Long? {
    val number = value as? Number ?: return null
    val doubleValue = number.toDouble()
    if (!doubleValue.isFinite()) return null
    val longValue = number.toLong()
    return longValue.takeIf { doubleValue == it.toDouble() }
  }

  private fun boundedCount(value: Any?): Long {
    val count = integralLong(value) ?: return 0L
    return if (count in 0..MAX_COUNT) count else 0L
  }

  private fun boundedCores(value: Any?): Int? {
    val cores = integralLong(value) ?: return null
    return if (cores in 1..MAX_CORES) cores.toInt() else null
  }

  private fun boundedTimestamp(value: Any?): Long {
    val timestamp = integralLong(value) ?: return 0L
    return if (timestamp in 0..MAX_TIMESTAMP_MS) timestamp else 0L
  }

  private fun safeName(value: Any?): String {
    if (value !is String) return DEFAULT_WORKER_NAME
    return NAME_PATTERN.replace(value, "").take(MAX_NAME_CHARS).ifEmpty { DEFAULT_WORKER_NAME }
  }

  private fun safeState(value: Any?): String {
    return if (value is String && value in KNOWN_STATES) value else UNKNOWN_STATE
  }
}

/** Read-only request seam so diagnostics UI states can be exercised without GeckoView. */
internal fun interface WorkerDiagnosticsProvider {
  fun requestWorkerDiagnostics(onResult: (WorkerDiagnosticsSnapshot?) -> Unit)
}

package com.neonyne.lasthavenlauncher

/**
 * Correlated, chronological view over the already-sanitized local diagnostic text (issue #351).
 * The parser is pure and stateless per line: every entry keeps the correlation identifier embedded
 * in its own persisted line, so a stale or misordered line can never be attached to a newer
 * attempt, and entries without correlation are represented explicitly instead of being guessed.
 * Filters and copy operate only on these sanitized fields; nothing here reads raw log bytes.
 * Filters match sanitized detail, component and correlation fields — never raw content.
 */

/** Severity of one timeline entry; unparsed legacy lines get [TimelineLevel.UNKNOWN]. */
internal enum class TimelineLevel(val label: String) {
  INFO("Info"),
  WARNING("Warning"),
  ERROR("Error"),
  UNKNOWN("Unknown"),
}

/** Correlation identity carried by the entry's own line, if any. */
internal data class TimelineCorrelation(
  val kind: String,
  val id: String,
  val elapsedMs: Long,
)

internal data class TimelineEntry(
  val raw: String,
  val timestamp: String?,
  val level: TimelineLevel,
  val component: String,
  val eventName: String,
  val detail: String,
  val correlation: TimelineCorrelation?,
)

internal data class TimelineGroup(
  val kind: String,
  val id: String,
  val entries: List<TimelineEntry>,
  val firstElapsedMs: Long?,
  val lastElapsedMs: Long?,
)

internal data class TimelineSummary(
  val navigationFailures: Int,
  val recoveryAttempts: Int,
  val javascriptErrors: Int,
  val bridgeFailures: Int,
)

internal object DiagnosticsTimeline {
  /** Keeps viewer rendering and copy bounded even with a full 512 KiB retained log. */
  const val RENDER_LIMIT = 400

  const val UNCORRELATED_COMPONENT = "Unparsed"
  const val NO_ENTRIES_SENTINEL = "No diagnostic entries yet."

  private val linePattern =
    Regex("""^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}) ([IWE])/([^:]{1,64}): (.*)$""")
  private val correlationPattern =
    Regex("""^(Startup|Navigation) ([0-9a-f-]{36}) \+(\d{1,7})ms \| (.*)$""")

  /** Parses sanitized log text; blank and sentinel-only input produce no entries. */
  fun parse(content: String): List<TimelineEntry> =
    content
      .lineSequence()
      .map { it.trimEnd('\r') }
      .filter { it.isNotBlank() }
      .filter { it != NO_ENTRIES_SENTINEL }
      .map(::parseLine)
      .toList()

  private fun parseLine(line: String): TimelineEntry {
    val parsed = linePattern.matchEntire(line)
    if (parsed == null) {
      return TimelineEntry(
        raw = line,
        timestamp = null,
        level = TimelineLevel.UNKNOWN,
        component = UNCORRELATED_COMPONENT,
        eventName = stableEventName(line),
        detail = line,
        correlation = null,
      )
    }
    val (timestamp, level, component, detail) = parsed.destructured
    val correlationMatch = correlationPattern.matchEntire(detail)
    if (correlationMatch == null) {
      return TimelineEntry(
        raw = line,
        timestamp = timestamp,
        level = levelOf(level),
        component = component,
        eventName = stableEventName(detail),
        detail = detail,
        correlation = null,
      )
    }
    val (kind, id, elapsed, label) = correlationMatch.destructured
    return TimelineEntry(
      raw = line,
      timestamp = timestamp,
      level = levelOf(level),
      component = component,
      eventName = stableEventName(label),
      detail = label,
      correlation = TimelineCorrelation(kind, id, elapsed.toLong()),
    )
  }

  /** Maps the persisted single-letter level to a display severity. */
  private fun levelOf(level: String): TimelineLevel =
    when (level) {
      "I" -> TimelineLevel.INFO
      "W" -> TimelineLevel.WARNING
      "E" -> TimelineLevel.ERROR
      else -> TimelineLevel.UNKNOWN
    }

  /**
   * Stable, human-readable event name for filtering: the detail's leading words up to the first
   * dynamic fragment (digit, parenthesis or colon), falling back to the whole bounded detail.
   */
  internal fun stableEventName(detail: String): String {
    val bounded = detail.take(120)
    val cut = bounded.indexOfFirst { it.isDigit() || it == '(' || it == ':' }
    return if (cut <= 0) bounded.trim() else bounded.substring(0, cut).trim()
  }

  /** Groups correlated entries by their own line's identifier, keeping first-seen group order. */
  fun group(entries: List<TimelineEntry>): List<TimelineGroup> {
    val order = LinkedHashMap<String, MutableList<TimelineEntry>>()
    entries.forEach { entry ->
      val correlation = entry.correlation ?: return@forEach
      order.getOrPut(correlation.id) { mutableListOf() }.add(entry)
    }
    return order.map { (id, members) ->
      val first = members.first()
      val elapseds = members.mapNotNull { it.correlation?.elapsedMs }
      TimelineGroup(
        kind = first.correlation?.kind ?: "",
        id = id,
        entries = members,
        firstElapsedMs = elapseds.minOrNull(),
        lastElapsedMs = elapseds.maxOrNull(),
      )
    }
  }

  fun summarize(entries: List<TimelineEntry>): TimelineSummary {
    var navigationFailures = 0
    var recoveryAttempts = 0
    var javascriptErrors = 0
    var bridgeFailures = 0
    entries.forEach { entry ->
      val detail = entry.detail
      val isNavigationFailure =
        detail == "navigation failed" ||
          detail.startsWith("navigation request failed") ||
          detail.startsWith("reload failed")
      if (isNavigationFailure) navigationFailures++
      if (detail.startsWith("GeckoView automatic recovery attempt")) recoveryAttempts++
      if (detail.startsWith("uncaught ") || detail == "unhandled rejection") javascriptErrors++
      val isBridgeFailure =
        detail.startsWith("bridge ") &&
          (detail.contains("_failed") || detail.contains("port_disconnected"))
      if (isBridgeFailure) bridgeFailures++
    }
    return TimelineSummary(navigationFailures, recoveryAttempts, javascriptErrors, bridgeFailures)
  }

  /** Renders one entry for the viewer list and for clipboard copy (same sanitized fields). */
  fun renderEntry(entry: TimelineEntry): String =
    buildString {
      append(entry.timestamp ?: "-")
      append("  ")
      append(entry.level.label)
      append("  ")
      append(entry.component)
      append("  ")
      entry.correlation?.let {
        append(it.kind)
        append(' ')
        append(it.id)
        append(" +")
        append(it.elapsedMs)
        append("ms")
        append("  ")
      }
      append(entry.detail)
    }

  /** Keeps only the most recent [DiagnosticsTimeline.RENDER_LIMIT] entries, in log order. */
  fun bounded(entries: List<TimelineEntry>): List<TimelineEntry> =
    if (entries.size <= RENDER_LIMIT) entries else entries.takeLast(RENDER_LIMIT)

  /** Applies the viewer's severity, component and text filters. Text search matches the sanitized
   * detail, component and correlation fields only — never any raw, unsanitized content.
   */
  fun filtered(
    entries: List<TimelineEntry>,
    severity: TimelineLevel?,
    component: String?,
    query: String,
  ): List<TimelineEntry> {
    val needle = query.trim().lowercase()
    return entries.filter { entry ->
      if (severity != null && entry.level != severity) return@filter false
      if (component != null && entry.component != component) return@filter false
      if (needle.isNotEmpty()) {
        val haystack =
          buildString {
            append(entry.detail)
            append(' ')
            append(entry.component)
            append(' ')
            entry.correlation?.let { append(it.kind).append(' ').append(it.id) }
          }.lowercase()
        if (needle !in haystack) return@filter false
      }
      true
    }
  }

  /** Readable clipboard text for the selected scope; correlated rows include their full id. */
  fun formatForCopy(entries: List<TimelineEntry>): String =
    if (entries.isEmpty()) "" else entries.joinToString("\n") { renderEntry(it) }

  /**
   * Viewer grouping: correlated entries in first-seen group order, followed by one explicit
   * trailing group that collects every uncorrelated entry so nothing silently disappears.
   */
  fun groupForViewer(entries: List<TimelineEntry>): List<TimelineGroup> {
    val groups = group(entries).toMutableList()
    val uncorrelated = entries.filter { it.correlation == null }
    if (uncorrelated.isNotEmpty()) {
      groups.add(
        TimelineGroup(
          kind = "",
          id = "",
          entries = uncorrelated,
          firstElapsedMs = null,
          lastElapsedMs = null,
        ),
      )
    }
    return groups
  }

  /** Compact elapsed range for group headers; a missing range renders as a dash. */
  fun formatElapsedRange(first: Long?, last: Long?): String =
    when {
      first == null || last == null -> "-"
      first == last -> "+$first ms"
      else -> "+$first ms…+$last ms"
    }
}

package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regressions for the correlated diagnostic timeline parser (issue #351). Correlation is derived
 * from the tokens already persisted by StartupDiagnostics/GameSessionState:
 * `Startup <uuid> +Xms | label` and `Navigation <uuid> +Xms | label`.
 */
class DiagnosticsTimelineTest {
  private val startupId = "11111111-2222-3333-4444-555555555555"
  private val navigationId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"

  private fun startupLine(
    elapsed: Long,
    label: String,
    level: String = "I",
    tag: String = "LastHavenLauncher",
  ) =
    "2026-11-29 12:00:00." + elapsed.toString().padStart(3, '0') +
    " $level/$tag: Startup $startupId +${elapsed}ms | $label"

  private fun navigationLine(
    elapsed: Long,
    label: String,
    level: String = "E",
    tag: String = "GameSession",
  ) =
    "2026-11-29 12:00:01." + elapsed.toString().padStart(3, '0') +
    " $level/$tag: Navigation $navigationId +${elapsed}ms | $label"

  private fun plainLine(
    level: String = "I",
    tag: String = "Updater",
    message: String = "Update check done",
  ) = "2026-11-29 12:00:02.000 $level/$tag: $message"

  @Test
  fun `parses timestamp level component and detail`() {
    val entries = DiagnosticsTimeline.parse(plainLine())
    assertEquals(1, entries.size)
    val entry = entries.single()
    assertEquals("2026-11-29 12:00:02.000", entry.timestamp)
    assertEquals(TimelineLevel.INFO, entry.level)
    assertEquals("Updater", entry.component)
    assertEquals("Update check done", entry.detail)
    assertNull(entry.correlation)
  }

  @Test
  fun `correlates startup and navigation attempts from their own lines`() {
    val content =
      listOf(
          startupLine(0, "session begin"),
          navigationLine(120, "navigation failed"),
        )
        .joinToString("\n")
    val entries = DiagnosticsTimeline.parse(content)
    assertEquals(2, entries.size)
    val startup = entries[0].correlation
    assertEquals("Startup", startup?.kind)
    assertEquals(startupId, startup?.id)
    assertEquals(0L, startup?.elapsedMs)
    val navigation = entries[1].correlation
    assertEquals("Navigation", navigation?.kind)
    assertEquals(navigationId, navigation?.id)
    assertEquals(120L, navigation?.elapsedMs)
    assertEquals(TimelineLevel.ERROR, entries[1].level)
  }

  @Test
  fun `stale lines never attach to a newer attempt`() {
    val content =
      listOf(
          navigationLine(10, "page started"),
          navigationLine(90, "navigation failed"),
        )
        .joinToString("\n")
    val groups = DiagnosticsTimeline.group(DiagnosticsTimeline.parse(content))
    // Both lines share one attempt id by construction, so use distinct ids instead.
    val otherId = "99999999-8888-7777-6666-555555555555"
    val mixed =
      listOf(
          navigationLine(10, "page started"),
          "2026-11-29 12:00:01.090 E/GameSession: Navigation $otherId +90ms | navigation failed",
        )
        .joinToString("\n")
    val mixedGroups = DiagnosticsTimeline.group(DiagnosticsTimeline.parse(mixed))
    assertEquals(2, mixedGroups.size)
    assertEquals(navigationId, mixedGroups[0].id)
    assertEquals(otherId, mixedGroups[1].id)
    assertEquals(listOf("page started"), groups.single().entries.map { it.detail })
    assertTrue(mixedGroups.all { it.entries.size == 1 })
  }

  @Test
  fun `groups keep first seen order and min max elapsed`() {
    val content =
      listOf(
          navigationLine(200, "navigation failed"),
          plainLine(),
          navigationLine(40, "page started"),
          navigationLine(150, "reload failed"),
        )
        .joinToString("\n")
    val groups = DiagnosticsTimeline.group(DiagnosticsTimeline.parse(content))
    assertEquals(1, groups.size)
    val group = groups.single()
    assertEquals(40L, group.firstElapsedMs)
    assertEquals(200L, group.lastElapsedMs)
    assertEquals(3, group.entries.size)
  }

  @Test
  fun `malformed and legacy lines become explicit uncorrelated unknown entries`() {
    val content =
      listOf(
          "some legacy line without a timestamp",
          startupLine(0, "session begin"),
          "2026-11-29 12:00:02.000 X/Broken: unknown level marker",
        )
        .joinToString("\n")
    val entries = DiagnosticsTimeline.parse(content)
    assertEquals(3, entries.size)
    val legacy = entries[0]
    assertEquals(DiagnosticsTimeline.UNCORRELATED_COMPONENT, legacy.component)
    assertEquals(TimelineLevel.UNKNOWN, legacy.level)
    assertNull(legacy.timestamp)
    assertNull(legacy.correlation)
    val unknownLevel = entries[2]
    assertEquals(TimelineLevel.UNKNOWN, unknownLevel.level)
    assertEquals("Broken", unknownLevel.component)
    assertNull(unknownLevel.correlation)
  }

  @Test
  fun `blank and sentinel only content produce no entries`() {
    assertEquals(0, DiagnosticsTimeline.parse("").size)
    assertEquals(0, DiagnosticsTimeline.parse("\n \n").size)
    assertEquals(
      0,
      DiagnosticsTimeline.parse("${DiagnosticsTimeline.NO_ENTRIES_SENTINEL}\n").size,
    )
  }

  @Test
  fun `summarize counts the four pinned failure categories`() {
    val content =
      listOf(
          navigationLine(10, "navigation failed"),
          navigationLine(20, "navigation request failed: blocked by policy"),
          navigationLine(30, "reload failed"),
          plainLine(message = "GeckoView automatic recovery attempt 1 of 2"),
          plainLine(message = "uncaught TypeError main.js 12:3"),
          plainLine(message = "unhandled rejection"),
          plainLine(message = "bridge attach_failed"),
          plainLine(message = "bridge port_disconnected"),
          plainLine(message = "bridge attach ok"),
        )
        .joinToString("\n")
    val summary = DiagnosticsTimeline.summarize(DiagnosticsTimeline.parse(content))
    assertEquals(3, summary.navigationFailures)
    assertEquals(1, summary.recoveryAttempts)
    assertEquals(2, summary.javascriptErrors)
    assertEquals(2, summary.bridgeFailures)
  }

  @Test
  fun `stable event names cut at the first dynamic fragment`() {
    assertEquals("navigation failed", DiagnosticsTimeline.stableEventName("navigation failed"))
    assertEquals(
      "GeckoView automatic recovery attempt",
      DiagnosticsTimeline.stableEventName("GeckoView automatic recovery attempt 1 of 2"),
    )
    assertEquals(
      "navigation request failed",
      DiagnosticsTimeline.stableEventName("navigation request failed: blocked by policy"),
    )
    assertEquals(
      "Update check done",
      DiagnosticsTimeline.stableEventName("Update check done (attempt 3)"),
    )
  }

  @Test
  fun `filters narrow by severity component and sanitized text search`() {
    val content =
      listOf(
          plainLine(message = "Update check done"),
          plainLine(level = "E", tag = "GameSession", message = "navigation failed"),
          startupLine(0, "session begin"),
        )
        .joinToString("\n")
    val entries = DiagnosticsTimeline.parse(content)

    assertEquals(2, DiagnosticsTimeline.filtered(entries, TimelineLevel.ERROR, null, "").size)
    assertEquals(
      1,
      DiagnosticsTimeline.filtered(entries, null, "GameSession", "").size,
    )
    assertEquals(
      listOf("navigation failed"),
      DiagnosticsTimeline.filtered(entries, null, null, "navigation failed").map { it.detail },
    )
    // Search covers correlation kind and id, still sanitized only.
    assertEquals(
      1,
      DiagnosticsTimeline.filtered(entries, null, null, startupId).size,
    )
    assertEquals(0, DiagnosticsTimeline.filtered(entries, TimelineLevel.WARNING, null, "").size)
    assertEquals(3, DiagnosticsTimeline.filtered(entries, null, null, "").size)
  }

  @Test
  fun `bounding keeps the most recent render limit`() {
    val entries =
      DiagnosticsTimeline.parse(
        (1..(DiagnosticsTimeline.RENDER_LIMIT + 25)).joinToString("\n") { index ->
          plainLine(message = "entry $index")
        },
      )
    val bounded = DiagnosticsTimeline.bounded(entries)
    assertEquals(DiagnosticsTimeline.RENDER_LIMIT, bounded.size)
    assertTrue(bounded.first().detail.endsWith("entry 26"))
    assertTrue(bounded.last().detail.endsWith("entry ${DiagnosticsTimeline.RENDER_LIMIT + 25}"))
  }

  @Test
  fun `render entry and copy output carry the same sanitized fields`() {
    val entries =
      DiagnosticsTimeline.parse(
        listOf(navigationLine(120, "navigation failed"), plainLine()).joinToString("\n"),
      )
    val rendered = DiagnosticsTimeline.renderEntry(entries.first())
    assertTrue(rendered.contains("2026-11-29 12:00:01.120"))
    assertTrue(rendered.contains("Error"))
    assertTrue(rendered.contains("GameSession"))
    assertTrue(rendered.contains("Navigation $navigationId +120ms"))
    assertTrue(rendered.contains("navigation failed"))
    val copied = DiagnosticsTimeline.formatForCopy(entries)
    assertEquals(
      entries.joinToString("\n") { DiagnosticsTimeline.renderEntry(it) },
      copied,
    )
    assertEquals("", DiagnosticsTimeline.formatForCopy(emptyList()))
  }

  @Test
  fun `elapsed ranges render compactly`() {
    assertEquals("-", DiagnosticsTimeline.formatElapsedRange(null, null))
    assertEquals("+40 ms", DiagnosticsTimeline.formatElapsedRange(40, 40))
    assertEquals("+40 ms…+200 ms", DiagnosticsTimeline.formatElapsedRange(40, 200))
  }

  @Test
  fun `viewer grouping appends one explicit uncorrelated bucket`() {
    val entries =
      DiagnosticsTimeline.parse(
        listOf(
            navigationLine(10, "page started"),
            plainLine(message = "Update check done"),
            navigationLine(20, "navigation failed"),
          )
          .joinToString("\n"),
      )
    val groups = DiagnosticsTimeline.groupForViewer(entries)
    assertEquals(2, groups.size)
    assertEquals(navigationId, groups.first().id)
    assertEquals(2, groups.first().entries.size)
    assertEquals("", groups.last().kind)
    assertEquals("", groups.last().id)
    assertEquals(listOf("Update check done"), groups.last().entries.map { it.detail })
    assertNull(groups.last().firstElapsedMs)
    assertNull(groups.last().lastElapsedMs)
    assertEquals(1, DiagnosticsTimeline.groupForViewer(entries.take(1)).size)
  }
}

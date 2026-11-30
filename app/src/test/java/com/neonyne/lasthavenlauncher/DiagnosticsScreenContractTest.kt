package com.neonyne.lasthavenlauncher

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-contract regressions for the searchable diagnostics timeline viewer (issue #351). */
class DiagnosticsScreenContractTest {
  private val sourceRoot =
    File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")

  private fun source(name: String): String =
    File(sourceRoot, "com/neonyne/lasthavenlauncher/$name").readText()

  private fun screen(): String = source("SettingsDialogs.kt")

  private fun copyBlock(): String =
    screen()
      .substringAfter("DiagnosticsState.Loaded ?: return@OutlinedButton")
      .substringBefore("enabled = !busy && currentState is DiagnosticsState.Loaded,")

  @Test
  fun `copy uses the system clipboard and reports success empty and failure states`() {
    val copy = copyBlock()
    assertTrue(copy.contains("getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager"))
    assertTrue(copy.contains("setPrimaryClip("))
    assertTrue(copy.contains("ClipData.newPlainText(\"diagnostics\", text)"))
    assertTrue(copy.contains("R.string.diagnostics_copy_done"))
    assertTrue(copy.contains("R.string.diagnostics_copy_empty"))
    assertTrue(copy.contains("R.string.diagnostics_copy_failed"))
  }

  @Test
  fun `copy parses the same sanitized content and applies the active filters`() {
    val copy = copyBlock()
    assertTrue(copy.contains("DiagnosticsTimeline.parse(loaded.content)"))
    assertTrue(copy.contains("DiagnosticsTimeline.filtered("))
    assertTrue(copy.contains("severityFilter,"))
    assertTrue(copy.contains("componentFilter,"))
    assertTrue(copy.contains("timelineSearch,"))
    assertTrue(copy.contains("DiagnosticsTimeline.formatForCopy("))
    // Without filters the whole sanitized log content is copied verbatim.
    assertTrue(copy.contains("loaded.content"))
  }

  @Test
  fun `copy work stays off the main thread and only runs when the log is loaded`() {
    val copy = copyBlock()
    assertTrue(copy.contains("withContext(Dispatchers.IO)"))
    // Everything between the copy onClick guard and the copy label is the copy button itself,
    // including its own enabled line; the Share button below must not satisfy this slice.
    val button =
      screen()
        .substringAfter("return@OutlinedButton")
        .substringBefore("Text(stringResource(R.string.diagnostics_copy_logs))")
    assertTrue(
      "the copy button is disabled while busy or unloaded",
      button.contains("enabled = !busy && currentState is DiagnosticsState.Loaded,"),
    )
    assertFalse(copy.contains("Diagnostics.read("))
  }

  @Test
  fun `viewer renders through the pure timeline module with bounded rendering`() {
    val screen = screen()
    assertTrue(screen.contains("DiagnosticsTimeline.bounded(filteredEntries)"))
    assertTrue(screen.contains("DiagnosticsTimeline.RENDER_LIMIT"))
    assertTrue(screen.contains("DiagnosticsTimeline.renderEntry(entry)"))
    assertTrue(screen.contains("DiagnosticsTimeline.groupForViewer(boundedEntries)"))
    assertTrue(screen.contains("DiagnosticsTimeline.summarize(timelineEntries)"))
    val module = source("DiagnosticsTimeline.kt")
    assertTrue(module.contains("const val RENDER_LIMIT = 400"))
    assertTrue(module.contains("entries.takeLast(RENDER_LIMIT)"))
  }

  @Test
  fun `severity component and search filters stay wired to pure filtering`() {
    val screen = screen()
    assertTrue(screen.contains("import androidx.compose.material3.FilterChip"))
    assertTrue(
      screen.contains(
        "DiagnosticsTimeline.filtered(" +
          "timelineEntries, severityFilter, componentFilter, timelineSearch)",
      ),
    )
    assertTrue(screen.contains("onValueChange = { timelineSearch = it },"))
    assertTrue(screen.contains("R.string.diagnostics_timeline_search"))
    assertTrue(screen.contains("R.string.diagnostics_severity_all"))
    assertTrue(screen.contains("R.string.diagnostics_severity_warning"))
    assertTrue(screen.contains("R.string.diagnostics_severity_error"))
    assertTrue(screen.contains("R.string.diagnostics_component_all"))
    assertTrue(screen.contains("timelineComponents.forEach { component ->"))
  }

  @Test
  fun `grouped mode shows correlated attempts and an explicit uncorrelated bucket`() {
    val screen = screen()
    assertTrue(screen.contains("private fun TimelineGroupSection(group: TimelineGroup)"))
    assertTrue(screen.contains("R.string.diagnostics_timeline_group_header"))
    assertTrue(screen.contains("R.string.diagnostics_timeline_uncorrelated"))
    assertTrue(screen.contains("group.id.take(8)"))
    assertTrue(
      screen.contains(
        "DiagnosticsTimeline.formatElapsedRange(group.firstElapsedMs, group.lastElapsedMs)",
      ),
    )
    assertTrue(screen.contains("R.string.diagnostics_group_attempts"))
  }

  @Test
  fun `existing log behavior is preserved reads stay async via diagnostics log`() {
    val screen = screen()
    assertTrue(screen.contains("log.execute(currentState.action)"))
    assertTrue(screen.contains("log.execute(DiagnosticsAction.READ)"))
    assertTrue(screen.contains("DIAGNOSTICS_REFRESH_INTERVAL_MS"))
    assertTrue(screen.contains("R.string.action_refresh"))
    assertTrue(screen.contains("R.string.diagnostics_clear"))
    assertTrue(screen.contains("confirmClearLogs"))
    assertTrue(screen.contains("Diagnostics.shareIntent(context)"))
    assertTrue(screen.contains("summarizeDiagnosticEntries"))
    assertTrue(screen.contains("R.string.diagnostics_privacy_hint"))
    assertTrue(screen.contains("R.string.diagnostics_timeline_no_matches"))
  }

  @Test
  fun `timeline parsing keeps the existing log emission formats untouched`() {
    val log = source("DiagnosticsLog.kt")
    val startup = source("StartupDiagnostics.kt")
    val state = source("GameSessionState.kt")
    assertTrue(log.contains("private val startupLine ="))
    assertTrue(startup.contains("\"Startup \$attempt +\${now() - started}ms | \$label\""))
    assertTrue(state.contains("\"Navigation \$id +\${elapsedMs}ms | \$label\""))
    assertTrue(
      "the pure parser and the log writer must agree on the sentinel",
      DiagnosticsTimeline.NO_ENTRIES_SENTINEL == "No diagnostic entries yet." &&
        source("Diagnostics.kt").contains(DiagnosticsTimeline.NO_ENTRIES_SENTINEL),
    )
  }
}

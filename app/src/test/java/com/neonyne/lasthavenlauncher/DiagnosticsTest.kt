package com.neonyne.lasthavenlauncher

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticsTest {
  @get:Rule val temporaryFolder = TemporaryFolder()

  @Test
  fun enqueueWriteReturnsBeforeAnyDiskIoAndRunsQueuedWorkInOrder() {
    val directory = Files.createTempDirectory("diagnostics-enqueue").toFile()
    try {
      val queued = mutableListOf<Runnable>()
      val manual = Executor { command -> queued.add(command) }
      Diagnostics.enqueueWrite(directory, "I", "Test", "first token=secret", manual)
      Diagnostics.enqueueWrite(directory, "W", "Test", "second", manual)

      assertEquals("No diagnostic entries yet.", Diagnostics.readEntries(directory))
      assertEquals(2, queued.size)

      queued.forEach { it.run() }
      val disk = Diagnostics.readEntries(directory)
      assertTrue(disk.indexOf("first") in 0 until disk.indexOf("second"))
      assertTrue(disk.contains("token=[REDACTED]"))
      assertFalse(disk.contains("secret"))
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun flushDrainsEnqueuedWritesSoReadsAndClearsObserveThem() {
    val directory = Files.createTempDirectory("diagnostics-flush").toFile()
    try {
      Diagnostics.enqueueWrite(directory, "I", "Test", "flushed-entry")
      Diagnostics.flush()
      assertTrue(Diagnostics.readEntries(directory).contains("flushed-entry"))

      Diagnostics.enqueueWrite(directory, "I", "Test", "cleared-too")
      Diagnostics.flush()
      Diagnostics.clearEntries(directory)
      assertEquals("No diagnostic entries yet.", Diagnostics.readEntries(directory))
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun enqueuedWritesFromManyThreadsKeepEveryEntryWithoutLoss() {
    val directory = Files.createTempDirectory("diagnostics-concurrent").toFile()
    try {
      val writers =
        (1..4).map { id ->
          Thread {
            repeat(25) { n -> Diagnostics.enqueueWrite(directory, "I", "T$id", "entry $id-$n") }
          }
        }
      writers.forEach { it.start() }
      writers.forEach { it.join(10_000) }
      Diagnostics.flush()

      val disk = Diagnostics.readEntries(directory)
      for (id in 1..4) {
        for (n in 0 until 25) {
          assertTrue(disk.contains("entry $id-$n"))
        }
      }
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun redactsAuthorizationCookiesTokensAndSensitiveQueryParameters() {
    val sanitized =
      Diagnostics.sanitize(
        "Authorization: Bearer abc123\n" +
          "cookie=crumbs token=xyz access_token=hidden\n" +
          "https://example.invalid/play?session_id=private&view=game",
      )

    assertTrue(sanitized.contains("Authorization: [REDACTED]"))
    assertTrue(sanitized.contains("cookie=[REDACTED]"))
    assertTrue(sanitized.contains("token=[REDACTED]"))
    assertTrue(sanitized.contains("access_token=[REDACTED]"))
    assertTrue(sanitized.contains("[URL]"))
    assertFalse(sanitized.contains("abc123"))
    assertFalse(sanitized.contains("crumbs"))
    assertFalse(sanitized.contains("hidden"))
    assertFalse(sanitized.contains("private"))
  }

  @Test
  fun redactsCompleteCookieHeaders() {
    val sanitized =
      Diagnostics.sanitize(
        "Cookie: session=first-secret; auth=second-secret\n" +
          "Set-Cookie: refresh=third-secret; HttpOnly",
      )

    assertTrue(sanitized.contains("Cookie: [REDACTED]"))
    assertTrue(sanitized.contains("Set-Cookie: [REDACTED]"))
    assertFalse(sanitized.contains("first-secret"))
    assertFalse(sanitized.contains("second-secret"))
    assertFalse(sanitized.contains("third-secret"))
  }

  @Test
  fun redactsJsonCredentialFields() {
    val sanitized =
      Diagnostics.sanitize("""{"access_token":"json-secret","session_id":"session-secret"}""")

    assertTrue(sanitized.contains("access_token"))
    assertTrue(sanitized.contains("session_id"))
    assertFalse(sanitized.contains("json-secret"))
    assertFalse(sanitized.contains("session-secret"))
  }

  @Test
  fun redactsKeySpellingVariantsAndBearerPrefixes() {
    val sanitized =
      Diagnostics.sanitize(
        "api_key=variant-one api-key=variant-two apikey=variant-three " +
          "session=plain-session session-id=dashed-session sessionid=joined-session " +
          "session_id=underscored-session refresh_token=rt-secret " +
          "token: Bearer prefixed-secret",
      )

    assertFalse(sanitized.contains("variant-"))
    assertFalse(sanitized.contains("plain-session"))
    assertFalse(sanitized.contains("dashed-session"))
    assertFalse(sanitized.contains("joined-session"))
    assertFalse(sanitized.contains("underscored-session"))
    assertFalse(sanitized.contains("rt-secret"))
    assertFalse(sanitized.contains("prefixed-secret"))
    assertTrue(sanitized.contains("token: [REDACTED]"))
  }

  @Test
  fun redactsAllQueryParameters() {
    val sanitized =
      Diagnostics.sanitize(
        "https://example.invalid/play?auth=query-secret&key=key-secret&code=code-secret" +
          "&refresh_token=refresh-secret&password=password-secret&token=token-secret&view=game",
      )

    assertFalse(sanitized.contains("query-secret"))
    assertFalse(sanitized.contains("key-secret"))
    assertFalse(sanitized.contains("code-secret"))
    assertFalse(sanitized.contains("refresh-secret"))
    assertFalse(sanitized.contains("password-secret"))
    assertFalse(sanitized.contains("token-secret"))
    assertFalse(sanitized.contains("view=game"))
  }

  @Test
  fun redactsSingleQuotedAndUnquotedJsonSecrets() {
    val singleQuoted = Diagnostics.sanitize("'access_token':'single-secret'")
    val unquoted = Diagnostics.sanitize("{access_token: \"unquoted-secret\"}")

    assertFalse(singleQuoted.contains("single-secret"))
    assertFalse(unquoted.contains("unquoted-secret"))
    assertTrue(singleQuoted.contains("access_token"))
    assertTrue(unquoted.contains("access_token"))
  }

  @Test
  fun keepsNonSensitiveContentIntact() {
    val content = "Interface: 30300 view=game status=ok count=42"
    assertEquals(content, Diagnostics.sanitize(content))
  }

  @Test
  fun redactsEntireUrlsIncludingOrdinaryQueryParameters() {
    val content =
      "Opening https://guest:password@example.invalid/play and " +
        "wss://guest%40mail:p%40ss%2Fword@[::1]:8443/socket?view=game#ready"

    assertEquals(
      "Opening [URL] and [URL]",
      Diagnostics.sanitize(content),
    )
  }

  @Test
  fun redactsStandaloneBearerCredentialsWithoutConsumingFollowingText() {
    val content = "Request rejected (bEaReR\tabc.DEF+/_~-==), retrying in 5 seconds."

    assertEquals(
      "Request rejected (bEaReR\t[REDACTED]), retrying in 5 seconds.",
      Diagnostics.sanitize(content),
    )
  }

  @Test
  fun redactsCredentialsFromExceptionMessagesBeforeWriting() {
    val directory = temporaryFolder.newFolder("exception-redaction")
    val error = IOException("https://guest:password@example.invalid/play rejected Bearer abc123")

    Diagnostics.writeEntry(directory, "E", "Test", "Request failed: ${error.message}")

    val line = File(directory, "lasthavenplus.log").readText()
    assertTrue(
      line.endsWith(
        "E/Test: Request failed: [URL] rejected Bearer [REDACTED]\n",
      ),
    )
  }

  @Test
  fun redactsCompleteBasicAndBearerAuthorizationHeaders() {
    val content = "Authorization: Basic dXNlcjpwYXNz\nauthorization: Bearer abc123\nstatus=failed"

    assertEquals(
      "Authorization: [REDACTED]\nauthorization: [REDACTED]\nstatus=failed",
      Diagnostics.sanitize(content),
    )
  }

  @Test
  fun keepsSimilarWordsAndAtSignsOutsideUrlAuthoritiesIntact() {
    val content =
      "BearerToken enabled, pallbearer ready, bearer_mode=on. " + "guest@example.invalid"

    assertEquals(content, Diagnostics.sanitize(content))
  }

  @Test
  fun truncatesOversizedMessagesToTheEntryCap() {
    val directory = temporaryFolder.newFolder("entry-cap")
    Diagnostics.writeEntry(directory, "I", "Test", "a".repeat(6_000))

    val line = File(directory, "lasthavenplus.log").readText().trim()

    assertTrue(line.contains("a".repeat(4_000)))
    assertFalse(line.contains("a".repeat(4_001)))
  }

  @Test
  fun rotatesLogAtSizeBoundaryAndKeepsASinglePreviousFile() {
    val directory = temporaryFolder.newFolder("rotation")
    Diagnostics.writeEntry(directory, "I", "Test", "first-entry")
    val current = File(directory, "lasthavenplus.log")
    current.appendText("x".repeat(512 * 1024))

    Diagnostics.writeEntry(directory, "I", "Test", "second-entry")

    val previous = File(directory, "lasthavenplus.log.1")
    assertTrue(previous.isFile)
    assertTrue(previous.readText().contains("first-entry"))
    assertFalse(current.readText().contains("first-entry"))
    assertTrue(current.readText().contains("second-entry"))

    current.appendText("x".repeat(512 * 1024))
    Diagnostics.writeEntry(directory, "I", "Test", "third-entry")

    assertFalse(File(directory, "lasthavenplus.log.2").exists())
    assertTrue(File(directory, "lasthavenplus.log.1").readText().contains("second-entry"))
    assertTrue(current.readText().contains("third-entry"))
    assertFalse(current.readText().contains("second-entry"))
  }

  @Test
  fun rotationFallsBackToTruncationWhenRenameFails() {
    val directory = temporaryFolder.newFolder("rotation-failure")
    val stuckPrevious = File(directory, "lasthavenplus.log.1")
    assertTrue(stuckPrevious.mkdirs())
    File(stuckPrevious, "occupied").writeText("blocked")
    val current = File(directory, "lasthavenplus.log")
    current.writeText("stale-content")
    current.appendText("x".repeat(512 * 1024))

    Diagnostics.writeEntry(directory, "I", "Test", "after-failure")

    assertTrue(stuckPrevious.isDirectory)
    assertTrue(current.readText().contains("after-failure"))
    assertFalse(current.readText().contains("stale-content"))
  }

  @Test
  fun writeEntryFailsWhenDirectoryPathIsOccupiedByAFile() {
    val blocked = temporaryFolder.newFile("blocked")

    assertThrows(IOException::class.java) {
      Diagnostics.writeEntry(blocked, "I", "Test", "unwritable")
    }
  }

  @Test
  fun exportIncludesBothRetainedFilesAndRedactsLegacyUrls() {
    val directory = temporaryFolder.newFolder("complete-export")
    File(directory, "lasthavenplus.log.1")
      .writeText("older https://private.invalid/play?secret=hidden\n")
    val recent = "event\n".repeat(20_000)
    File(directory, "lasthavenplus.log").writeText(recent)
    assertEquals("older [URL]\n$recent", Diagnostics.exportEntries(directory))
  }

  @Test
  fun readEntriesReturnsPlaceholderWhenNoLogsExist() {
    val directory = temporaryFolder.newFolder("empty-read")

    assertEquals("No diagnostic entries yet.", Diagnostics.readEntries(directory))
  }

  @Test
  fun readEntriesBoundsOutputToNewestEightyThousandChars() {
    val directory = temporaryFolder.newFolder("read-bound")
    File(directory, "lasthavenplus.log").writeText("y".repeat(90_000))

    val content = Diagnostics.readEntries(directory)

    assertEquals(80 * 1024, content.length)
    assertTrue(content.endsWith("y"))
  }

  @Test
  fun readEntriesReturnsPlaceholderForEmptyLogs() {
    val directory = temporaryFolder.newFolder()
    File(directory, "lasthavenplus.log").writeText("")
    File(directory, "lasthavenplus.log.1").writeText("")

    assertEquals("No diagnostic entries yet.", Diagnostics.readEntries(directory))
  }

  @Test
  fun readEntriesKeepsTheNewestCharactersAcrossOversizedUtf8Logs() {
    val directory = temporaryFolder.newFolder()
    val previous = "界".repeat(512 * 1024) + "🙂".repeat(100)
    val current = "newer\n"
    File(directory, "lasthavenplus.log.1").writeText(previous)
    File(directory, "lasthavenplus.log").writeText(current)

    assertEquals((previous + current).takeLast(80 * 1024), Diagnostics.readEntries(directory))
  }

  @Test
  fun readEntriesReturnsRotatedLogBeforeCurrentLog() {
    val directory = temporaryFolder.newFolder("read-order")
    File(directory, "lasthavenplus.log.1").writeText("older\n")
    File(directory, "lasthavenplus.log").writeText("newer\n")

    assertEquals("older\nnewer\n", Diagnostics.readEntries(directory))
  }

  @Test
  fun clearEntriesRemovesCurrentAndRotatedLogs() {
    val directory = temporaryFolder.newFolder("clear")
    File(directory, "lasthavenplus.log").writeText("current")
    File(directory, "lasthavenplus.log.1").writeText("previous")

    Diagnostics.clearEntries(directory)

    assertFalse(File(directory, "lasthavenplus.log").exists())
    assertFalse(File(directory, "lasthavenplus.log.1").exists())
    assertEquals("No diagnostic entries yet.", Diagnostics.readEntries(directory))
  }

  @Test
  fun exportHeaderContainsOnlyTheApprovedFields() {
    val header =
      Diagnostics.buildExportHeader(
        DiagnosticsExportMetadata(
          appVersion = "1.2.3",
          androidApiLevel = 34,
          geckoViewBuild = "milestone 133 (build 20241127000000)",
          exportedAt = "2025-01-01T00:00:00Z",
        ),
      )

    assertEquals(
      listOf(
        "LastHavenPlus diagnostics export",
        "App version: 1.2.3",
        "Android API level: 34",
        "GeckoView build: milestone 133 (build 20241127000000)",
        "Exported: 2025-01-01T00:00:00Z",
      ),
      header.lines(),
    )
  }

  @Test
  fun exportHeaderOmitsTheGeckoViewLineWhenTheBuildIsUnavailable() {
    val header =
      Diagnostics.buildExportHeader(
        DiagnosticsExportMetadata(
          appVersion = null,
          androidApiLevel = 29,
          geckoViewBuild = null,
          exportedAt = "2025-01-01T00:00:00Z",
        ),
      )

    assertEquals(
      listOf(
        "LastHavenPlus diagnostics export",
        "App version: unknown",
        "Android API level: 29",
        "Exported: 2025-01-01T00:00:00Z",
      ),
      header.lines(),
    )
  }

  @Test
  fun exportPrependsTheHeaderOnlyToTheExportRepresentation() {
    val directory = temporaryFolder.newFolder("export-header")
    Diagnostics.writeEntry(directory, "I", "Test", "persisted entry")
    val metadata =
      DiagnosticsExportMetadata(
        appVersion = "1.2.3",
        androidApiLevel = 34,
        geckoViewBuild = "milestone 133",
        exportedAt = "2025-01-01T00:00:00Z",
      )

    val exported = Diagnostics.buildExportText(directory, metadata)

    assertTrue(exported.startsWith("LastHavenPlus diagnostics export\n"))
    assertTrue(exported.contains("App version: 1.2.3"))
    assertTrue(exported.contains("persisted entry"))

    val persisted = Diagnostics.readEntries(directory)
    assertTrue(persisted.contains("persisted entry"))
    assertFalse(persisted.contains("LastHavenPlus diagnostics export"))
    assertFalse(persisted.contains("App version:"))
  }

  @Test
  fun exportCoversEmptyLogsAndBothRetainedGenerations() {
    val empty = temporaryFolder.newFolder("export-empty")
    val metadata =
      DiagnosticsExportMetadata("1.2.3", 34, "milestone 133", "2025-01-01T00:00:00Z")

    assertEquals(
      buildExportHeader(metadata) + "\n" + "No diagnostic entries yet.",
      Diagnostics.buildExportText(empty, metadata),
    )

    val rotated = temporaryFolder.newFolder("export-generations")
    File(rotated, "lasthavenplus.log.1").writeText("legacy older entry\n")
    Diagnostics.writeEntry(rotated, "I", "Test", "newer entry")

    val exported = Diagnostics.buildExportText(rotated, metadata)
    assertTrue(exported.indexOf("legacy older entry") < exported.indexOf("newer entry"))
  }

  @Test
  fun exportHeaderPrecedesEntriesAlsoForLargeExports() {
    val directory = temporaryFolder.newFolder("export-large")
    repeat(25) {
      Diagnostics.writeEntry(directory, "I", "Test", "bulk entry ${"x".repeat(10_000)}")
    }
    val metadata =
      DiagnosticsExportMetadata("1.2.3", 34, "milestone 133", "2025-01-01T00:00:00Z")

    val exported = Diagnostics.buildExportText(directory, metadata)

    assertTrue(exported.length > 80 * 1024)
    assertTrue(exported.startsWith("LastHavenPlus diagnostics export\n"))
    assertTrue(exported.contains("bulk entry"))
  }

  @Test
  fun recordEnqueuesStructuredEventsOnTheExistingWritePath() {
    val directory = temporaryFolder.newFolder("record")

    assertTrue(
      Diagnostics.recordEvent(
        directory,
        DiagnosticsEvent(DiagnosticsEventLevel.WARNING, "Test", "structured token=secret"),
      ),
    )
    Diagnostics.flush()

    val disk = Diagnostics.readEntries(directory)
    assertTrue(disk.contains("W/Test: structured token=[REDACTED]"))
    assertFalse(disk.contains("secret"))
  }

  @Test
  fun recordReportsSubmissionFailuresInsteadOfThrowing() {
    val directory = temporaryFolder.newFolder("record-rejected")
    val rejected = Executor { throw java.util.concurrent.RejectedExecutionException("closed") }

    assertFalse(
      Diagnostics.enqueueWrite(directory, "I", "Test", "after shutdown", rejected),
    )
    assertFalse(
      Diagnostics.recordEvent(
        directory,
        DiagnosticsEvent(DiagnosticsEventLevel.ERROR, "Test", "after shutdown"),
        executor = rejected,
      ),
    )
  }
}

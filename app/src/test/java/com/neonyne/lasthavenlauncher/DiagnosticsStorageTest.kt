package com.neonyne.lasthavenlauncher

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticsStorageTest {
  @get:Rule val temporaryFolder = TemporaryFolder()

  private class ThrowingStorage(private val error: IOException) : DiagnosticsStorage {
    override fun record(event: DiagnosticsEvent): Boolean = false

    override fun read(): String = throw error

    override fun clear() = throw error

    override fun export(): String = throw error
  }

  @Test
  fun storageReadAndClearFailuresMapToFailedStatesWithoutCrashing() = runBlocking {
    val log = DiagnosticsLog(ThrowingStorage(IOException("disk unavailable")))

    assertEquals(
      DiagnosticsState.Failed(DiagnosticsAction.READ),
      log.execute(DiagnosticsAction.READ),
    )
    assertEquals(
      DiagnosticsState.Failed(DiagnosticsAction.CLEAR),
      log.execute(DiagnosticsAction.CLEAR),
    )
  }

  @Test
  fun storageReadFailuresRunOnTheInjectedDispatcher() = runBlocking {
    val callerThread = Thread.currentThread()
    val log =
      DiagnosticsLog(
        object : DiagnosticsStorage {
          override fun record(event: DiagnosticsEvent): Boolean = true

          override fun read(): String {
            assertFalse(Thread.currentThread() == callerThread)
            throw IOException("blocked")
          }

          override fun clear() = Unit

          override fun export(): String = "unused"
        },
        Dispatchers.Default,
      )

    assertEquals(
      DiagnosticsState.Failed(DiagnosticsAction.READ),
      log.execute(DiagnosticsAction.READ),
    )
  }

  @Test
  fun fileProviderKeepsGrantingDiagnosticExportPaths() {
    val resourcesRoot =
      sequenceOf(File("src/main/res"), File("app/src/main/res")).firstOrNull { it.isDirectory }
        ?: error("Could not locate src/main/res from the unit-test working directory")

    val xml = File(resourcesRoot, "xml/update_file_paths.xml").readText()
    assertTrue(xml.contains("name=\"diagnostic_exports\""))
    assertTrue(xml.contains("path=\"diagnostic-exports/\""))
  }
}

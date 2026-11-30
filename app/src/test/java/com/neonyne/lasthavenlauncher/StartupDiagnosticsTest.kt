package com.neonyne.lasthavenlauncher

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupDiagnosticsTest {
  @Test
  fun attemptsShareTimingAndBoundPageEvents() {
    var clock = 100L
    val startup = StartupDiagnostics { clock }
    startup.begin()
    val id = startup.event("start").substringBefore(" +")
    clock += 23
    val detail = "uncaught typeerror main.js 12:2"
    assertEquals("$id +23ms | $detail", startup.pageDetail(detail))
    assertNull(startup.pageDetail(detail))
    repeat(15) { startup.pageDetail("uncaught error unknown $it:0") }
    assertNull(startup.pageDetail("unhandled rejection"))
    startup.begin()
    assertNotEquals(id, startup.event("start").substringBefore(" +"))
    assertTrue(startup.pageDetail(detail)!!.endsWith("+0ms | $detail"))
  }

  @Test
  fun reportsPinnedGeckoViewRuntimeVersionOnce() {
    var clock = 0L
    val startup = StartupDiagnostics { clock }
    val version = startup.versionEvent()!!
    assertTrue(version.startsWith("Startup "))
    assertTrue(version.endsWith("+0ms | GeckoView 161.0 (build 20261118180411)"))
    clock += 7
    assertNull(startup.versionEvent())
    startup.begin()
    clock += 3
    assertNull(startup.versionEvent())
  }

  @Test
  fun pageDetailsAcceptBoundedStackFramesAndRejectUnknownShapes() {
    val startup = StartupDiagnostics { 0 }
    assertNotNull(startup.pageDetail("uncaught typeerror main.js 1:25803 game.js 44:10"))
    assertNotNull(startup.pageDetail("uncaught error unknown 198:18"))
    assertNull(
      startup.pageDetail(
        "uncaught error main.js 1:2 main.js 3:4 main.js 5:6 main.js 7:8 main.js 9:10",
      ),
    )
    assertNull(startup.pageDetail("uncaught error https://host.invalid/game.js 1:2"))
    assertNull(startup.pageDetail("uncaught error main.js 1:25803; game.js 44:10"))
  }

  @Test
  fun onlyAllowlistedDetailsReachDiskAndExport() {
    val directory = Files.createTempDirectory("startup-test").toFile()
    try {
      val startup = StartupDiagnostics { 0 }
      val privateValues =
        listOf(
          "https://user:pass@host/game.js?q=x",
          "Cookie: private",
          "token=secret",
          "addon body",
          "x".repeat(10000),
        )
      for (detail in privateValues + "unhandled rejection") {
        startup.pageDetail(detail)?.let { Diagnostics.writeEntry(directory, "E", "Game", it) }
      }
      val disk = directory.listFiles()!!.single().readText()
      assertTrue(disk.contains("unhandled rejection"))
      val display = formatStartupEntries(disk)
      assertTrue(display.contains("Startup "))
      assertTrue(display.contains("+0ms  Error  unhandled rejection"))
      assertEquals(disk, Diagnostics.readEntries(directory))
      privateValues.forEach { assertFalse(disk.contains(it)) }
    } finally {
      directory.deleteRecursively()
    }
  }
}

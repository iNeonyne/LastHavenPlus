package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerDiagnosticsParserTest {
  private fun snapshot(
    overrides: Map<String, Any?> = emptyMap(),
    workers: List<Any?> = listOf(entryMap(1, "em-pthread", "ready", 10L, 20L)),
  ): Map<String, Any?> =
    mapOf(
        "liveWorkers" to 1L,
        "maxWorkers" to 512L,
        "totals" to mapOf("booted" to 1L, "failed" to 0L, "terminated" to 0L),
        "pthreadPool" to null,
        "hardwareConcurrency" to 4,
        "requestPressure" to
          mapOf(
            "granted" to 1L,
            "peakGranted" to 2L,
            "queued" to 0L,
            "peakQueued" to 1L,
            "maxInflight" to 16L,
            "maxPending" to 32L,
          ),
        "mask" to
          mapOf(
            "shared" to true,
            "maskBytes" to 64L,
            "maxMaskBytes" to 128L,
            "bootsServed" to 3L,
            "fallbackCopies" to 0L,
            "aggregateMaskBytesAllocated" to 64L,
          ),
        "workers" to workers,
        "capturedAt" to 50L,
      )
      .plus(overrides)

  private fun entryMap(
    id: Long,
    name: String,
    state: String,
    createdAt: Long,
    lastChange: Long,
  ): Map<String, Any?> =
    mapOf(
      "id" to id,
      "name" to name,
      "state" to state,
      "createdAt" to createdAt,
      "lastChange" to lastChange,
    )

  @Test
  fun `parses a full valid snapshot`() {
    val parsed = WorkerDiagnosticsParser.parse(snapshot())!!
    assertEquals(1L, parsed.liveWorkers)
    assertEquals(512L, parsed.maxWorkers)
    assertEquals(1L, parsed.bootedTotal)
    assertEquals(0L, parsed.failedTotal)
    assertEquals(0L, parsed.terminatedTotal)
    assertEquals(4, parsed.hardwareConcurrency)
    assertEquals(1L, parsed.requestGranted)
    assertEquals(2L, parsed.requestPeakGranted)
    assertEquals(0L, parsed.requestQueued)
    assertEquals(1L, parsed.requestPeakQueued)
    assertEquals(16L, parsed.maxInflightRequests)
    assertEquals(32L, parsed.maxPendingRequests)
    assertTrue(parsed.maskShared)
    assertEquals(64L, parsed.maskBytes)
    assertEquals(128L, parsed.maxMaskBytes)
    assertEquals(3L, parsed.maskBootsServed)
    assertEquals(0L, parsed.maskFallbackCopies)
    assertEquals(64L, parsed.maskAggregateBytes)
    assertEquals(50L, parsed.capturedAtMs)
    assertEquals(1, parsed.workers.size)
    assertEquals(
      WorkerDiagnosticsEntry(1L, "em-pthread", "ready", 10L, 20L),
      parsed.workers.first(),
    )
  }

  @Test
  fun `rejects non-map and structurally incomplete snapshots`() {
    assertNull(WorkerDiagnosticsParser.parse(null))
    assertNull(WorkerDiagnosticsParser.parse("not-a-map"))
    assertNull(WorkerDiagnosticsParser.parse(emptyMap<String, Any?>()))
    assertNull(WorkerDiagnosticsParser.parse(snapshot().minus("totals")))
    assertNull(WorkerDiagnosticsParser.parse(snapshot().minus("workers")))
    assertNull(
      WorkerDiagnosticsParser.parse(
        mapOf("workers" to "not-a-list", "totals" to emptyMap<String, Any?>()),
      ),
    )
  }

  @Test
  fun `clamps out-of-range counts to zero`() {
    val parsed =
      WorkerDiagnosticsParser.parse(
        snapshot(
          overrides =
            mapOf(
              "liveWorkers" to -5L,
              "maxWorkers" to 2000000000L,
              "capturedAt" to -1L,
            ),
        ),
      )!!
    assertEquals(0L, parsed.liveWorkers)
    assertEquals(0L, parsed.maxWorkers)
    assertEquals(0L, parsed.capturedAtMs)
  }

  @Test
  fun `rejects fractional counts and timestamps instead of truncating them`() {
    val fractionalWorker =
      mapOf(
        "id" to 1.5,
        "name" to "em-pthread",
        "state" to "ready",
        "createdAt" to 10.25,
        "lastChange" to 20.75,
      )
    val parsed =
      WorkerDiagnosticsParser.parse(
        snapshot(
          overrides =
            mapOf(
              "liveWorkers" to 1.5,
              "capturedAt" to 50.5,
              "requestPressure" to mapOf("granted" to 2.9),
            ),
          workers = listOf(fractionalWorker),
        ),
      )!!
    assertEquals(0L, parsed.liveWorkers)
    assertEquals(0L, parsed.capturedAtMs)
    assertEquals(0L, parsed.requestGranted)
    assertEquals(0L, parsed.workers.single().id)
    assertEquals(0L, parsed.workers.single().createdAtMs)
    assertEquals(0L, parsed.workers.single().lastChangeMs)
  }

  @Test
  fun `treats missing optional sections as unavailable`() {
    val parsed =
      WorkerDiagnosticsParser.parse(
        snapshot(
          overrides =
            mapOf(
              "requestPressure" to null,
              "mask" to null,
              "hardwareConcurrency" to null,
            ),
        ),
      )!!
    assertEquals(0L, parsed.requestGranted)
    assertEquals(0L, parsed.maxInflightRequests)
    assertEquals(0L, parsed.maxPendingRequests)
    assertTrue(!parsed.maskShared)
    assertEquals(0L, parsed.maskBytes)
    assertNull(parsed.hardwareConcurrency)
  }

  @Test
  fun `accepts only sane hardware concurrency hints`() {
    assertEquals(
      null,
      WorkerDiagnosticsParser.parse(snapshot(overrides = mapOf("hardwareConcurrency" to 0)))!!
        .hardwareConcurrency,
    )
    assertEquals(
      null,
      WorkerDiagnosticsParser.parse(snapshot(overrides = mapOf("hardwareConcurrency" to 1025)))!!
        .hardwareConcurrency,
    )
    assertEquals(
      null,
      WorkerDiagnosticsParser.parse(snapshot(overrides = mapOf("hardwareConcurrency" to "4")))!!
        .hardwareConcurrency,
    )
    assertEquals(
      1,
      WorkerDiagnosticsParser.parse(snapshot(overrides = mapOf("hardwareConcurrency" to 1)))!!
        .hardwareConcurrency,
    )
    assertEquals(
      1024,
      WorkerDiagnosticsParser.parse(snapshot(overrides = mapOf("hardwareConcurrency" to 1024)))!!
        .hardwareConcurrency,
    )
  }

  @Test
  fun `sanitizes worker names, states and bounds`() {
    val parsed =
      WorkerDiagnosticsParser.parse(
        snapshot(
          workers =
            listOf(
              entryMap(1, "good-pthread", "ready", 5L, 6L),
              entryMap(2, "bad name/path?x=1", "bogus", -1L, 99999999999999L),
              entryMap(3, "", "booting", 0L, 0L),
              "not-a-map",
            ),
        ),
      )!!
    assertEquals(3, parsed.workers.size)
    assertEquals("good-pthread", parsed.workers[0].name)
    assertEquals("ready", parsed.workers[0].state)
    assertEquals("badnamepathx1", parsed.workers[1].name)
    assertEquals("unknown", parsed.workers[1].state)
    assertEquals(0L, parsed.workers[1].createdAtMs)
    assertEquals(0L, parsed.workers[1].lastChangeMs)
    assertEquals("pthread", parsed.workers[2].name)
    assertEquals("booting", parsed.workers[2].state)
  }

  @Test
  fun `caps the worker list at the parser bound`() {
    val workers = (1L..600L).map { id -> entryMap(id, "em-pthread", "ready", 0L, 0L) }
    val parsed = WorkerDiagnosticsParser.parse(snapshot(workers = workers))!!
    assertEquals(WorkerDiagnosticsParser.MAX_WORKERS, parsed.workers.size)
    assertEquals(512L, parsed.workers.last().id)
    assertEquals(1L, parsed.workers.first().id)
  }
}

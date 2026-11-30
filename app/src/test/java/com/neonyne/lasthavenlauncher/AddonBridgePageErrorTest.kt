package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonBridgePageErrorTest {
  private fun fields(
    kind: Any? = "typeerror",
    frames: Any? = listOf(mapOf("file" to "main.js", "line" to 1, "column" to 25803)),
    type: Any? = "pageError",
  ): Map<String, Any?> = mapOf("type" to type, "kind" to kind, "frames" to frames)

  @Test
  fun `parses bounded frames from the flat page error schema`() {
    val parsed =
      AddonBridgePageError.parse(
        fields(
          frames =
            listOf(
              mapOf("file" to "main.js", "line" to 1, "column" to 25803),
              mapOf("file" to "unknown", "line" to 198, "column" to 18),
              mapOf("file" to "game.js", "line" to 999999, "column" to 1),
            ),
        ),
      )!!

    assertEquals("typeerror", parsed.first)
    assertEquals(
      listOf(
        AddonBridgePageError.Frame("main.js", 1, 25803),
        AddonBridgePageError.Frame("unknown", 198, 18),
        AddonBridgePageError.Frame("game.js", 999999, 1),
      ),
      parsed.second,
    )
  }

  @Test
  fun `rejects extra missing or malformed keys and values`() {
    assertNull(AddonBridgePageError.parse(emptyMap()))
    assertNull(AddonBridgePageError.parse(fields(type = "startupDiagnostic")))
    assertNull(AddonBridgePageError.parse(fields() + mapOf("extra" to "x")))
    assertNull(AddonBridgePageError.parse(mapOf("type" to "pageError", "kind" to "typeerror")))
    assertNull(AddonBridgePageError.parse(fields(kind = " SyntaxError")))
    assertNull(AddonBridgePageError.parse(fields(kind = "unknown")))
    assertNull(AddonBridgePageError.parse(fields(frames = listOf("main.js:1:2"))))
    assertNull(AddonBridgePageError.parse(fields(frames = listOf(mapOf("file" to "main.js")))))
    assertNull(
      AddonBridgePageError.parse(
        fields(
          frames = listOf(mapOf("file" to "main.js", "line" to 1, "column" to 2, "name" to "f")),
        ),
      ),
    )
    assertNull(
      AddonBridgePageError.parse(
        fields(frames = listOf(mapOf("file" to "main.js", "line" to 1.5, "column" to 2))),
      ),
    )
    assertNull(
      AddonBridgePageError.parse(
        fields(frames = listOf(mapOf("file" to "main.js", "line" to "1", "column" to 2))),
      ),
    )
  }

  @Test
  fun `rejects unbounded coordinates frame counts and unvalidated filenames`() {
    assertNull(
      AddonBridgePageError.parse(
        fields(frames = listOf(mapOf("file" to "main.js", "line" to 0, "column" to 1))),
      ),
    )
    assertNull(
      AddonBridgePageError.parse(
        fields(frames = listOf(mapOf("file" to "main.js", "line" to 1, "column" to 1000000))),
      ),
    )
    assertNull(
      AddonBridgePageError.parse(
        fields(
          frames =
            listOf(
              mapOf("file" to "https://evil.invalid/x.js", "line" to 1, "column" to 2),
            ),
        ),
      ),
    )
    assertNull(AddonBridgePageError.parse(fields(frames = emptyList<Any?>())))
    assertNull(
      AddonBridgePageError.parse(
        fields(frames = (1..5).map { mapOf("file" to "main.js", "line" to it, "column" to 1) }),
      ),
    )
  }

  @Test
  fun `describe emits the startup allowlist format and drops frames past the cap`() {
    val frames =
      listOf(
        AddonBridgePageError.Frame("main.js", 1, 25803),
        AddonBridgePageError.Frame("unknown", 198, 18),
        AddonBridgePageError.Frame("game.js", 44, 10),
        AddonBridgePageError.Frame("unknown", 999999, 999999),
      )
    val described = AddonBridgePageError.describe("typeerror", frames)

    assertTrue(described.startsWith("uncaught typeerror main.js 1:25803"))
    assertTrue(described.length <= 80)
    assertTrue(described.contains("main.js 1:25803"))
    assertTrue(described.contains("unknown 198:18"))
    assertTrue(described.contains("game.js 44:10"))
    assertFalse(described.contains("999999:999999"))
    assertNotNull(startupDiagnosticsAccepts(described))
  }

  @Test
  fun `describe never includes urls messages or secrets`() {
    val described =
      AddonBridgePageError.describe("error", listOf(AddonBridgePageError.Frame("unknown", 12, 34)))

    assertEquals("uncaught error unknown 12:34", described)
    assertFalse(described.contains("http"))
    assertFalse(described.contains("token"))
    assertFalse(described.contains("@"))
  }

  private fun startupDiagnosticsAccepts(detail: String): String? {
    val startup = StartupDiagnostics { 0 }
    return startup.pageDetail(detail)
  }
}

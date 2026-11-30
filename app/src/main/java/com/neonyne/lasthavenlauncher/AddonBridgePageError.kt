package com.neonyne.lasthavenlauncher

/**
 * Pure schema for trusted page JavaScript error frames relayed by the addon bridge (issue #349).
 *
 * Only an allowlisted error kind and a bounded list of sanitized frames are accepted. Frames carry
 * a validated script basename (or `unknown`) plus positive line/column numbers; exception
 * messages, function names, URLs, query strings and addon source are discarded before anything
 * leaves the page. The background script and this native layer validate the exact same schema
 * independently.
 */
internal object AddonBridgePageError {
  const val TYPE = "pageError"
  const val KEY_TYPE = "type"
  const val KEY_KIND = "kind"
  const val KEY_FRAMES = "frames"
  const val KEY_FILE = "file"
  const val KEY_LINE = "line"
  const val KEY_COLUMN = "column"
  const val MAX_FRAMES = 4
  const val MAX_COORDINATE = 999_999
  const val MAX_DETAIL_CHARS = 80

  private val kinds =
    setOf("error", "typeerror", "referenceerror", "syntaxerror", "rangeerror", "errorevent")
  private val files = setOf("unknown", "main.js", "game.js", "index.js")

  data class Frame(val file: String, val line: Int, val column: Int)

  /** Accepts exactly `{type, kind, frames}` with allowlisted scalars and bounded frames. */
  fun parse(fields: Map<String, Any?>): Pair<String, List<Frame>>? {
    if (fields.keys != setOf(KEY_TYPE, KEY_KIND, KEY_FRAMES)) return null
    if (fields[KEY_TYPE] != TYPE) return null
    val kind = fields[KEY_KIND] as? String ?: return null
    if (kind !in kinds) return null
    val raw = fields[KEY_FRAMES] as? List<*> ?: return null
    if (raw.isEmpty() || raw.size > MAX_FRAMES) return null
    val frames =
      raw.map { entry ->
        if (entry !is Map<*, *>) return null
        if (entry.keys != setOf(KEY_FILE, KEY_LINE, KEY_COLUMN)) return null
        val file = entry[KEY_FILE] as? String ?: return null
        val line = entry[KEY_LINE] as? Int ?: return null
        val column = entry[KEY_COLUMN] as? Int ?: return null
        if (file !in files) return null
        if (line !in 1..MAX_COORDINATE || column !in 1..MAX_COORDINATE) return null
        Frame(file, line, column)
      }
    return kind to frames
  }

  /** Formats the bounded startup-diagnostic line; frames are dropped past the detail cap. */
  fun describe(kind: String, frames: List<Frame>): String {
    val text = StringBuilder("uncaught ").append(kind)
    for (frame in frames) {
      val part = " ${frame.file} ${frame.line}:${frame.column}"
      if (text.length + part.length > MAX_DETAIL_CHARS) break
      text.append(part)
    }
    return text.toString()
  }
}

package com.neonyne.lasthavenlauncher

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Bounded, local-only diagnostic log with basic credential/session redaction. */
object Diagnostics {
  private const val MAX_LOG_BYTES = 512L * 1024L
  private const val MAX_READ_CHARS = 80 * 1024
  // UTF-8 uses at most three bytes per UTF-16 code unit. Allow for a split code point.
  private const val MAX_READ_BYTES = MAX_READ_CHARS * 3 + 4
  private const val LOG_FILE = "lasthavenplus.log"

  private val urlPattern = Regex("""(?i)\b[a-z][a-z0-9+.-]*://[^\s<>"']+""")
  private val secretHeaderPattern =
    Regex("""(?im)(\b(?:authorization|cookie|set-cookie)\s*:\s*)[^\r\n]+""")
  private val bearerPattern = Regex("""(?i)(\bbearer[ \t]+)[a-z0-9._~+/-]+=*""")
  private val secretPattern =
    Regex(
      """(?i)((?:access[_-]?token|refresh[_-]?token|password|passwd|authorization|set-cookie|cookie|session(?:[_-]?id)?|token|secret|api[_-]?key)(\s*[=:]\s*))(?:bearer\s+)?([^&\s,;]+)""",
    )
  private val jsonSecretPattern =
    Regex(
      """(?i)(["']?(?:access[_-]?token|refresh[_-]?token|password|passwd|authorization|set-cookie|cookie|session(?:[_-]?id)?|token|secret|api[_-]?key)["']\s*:\s*["']?)([^"'&\s,;}]+)""",
    )
  private val querySecretPattern =
    Regex(
      """(?i)([?&](?:access[_-]?token|refresh[_-]?token|token|session(?:[_-]?id)?|auth|api[_-]?key|key|code|password|secret)=)[^&#\s]+""",
    )

  /**
   * Single writer thread for every diagnostics operation (append, read, clear, export) so event
   * ordering is preserved, callers never perform disk I/O synchronously, and reads and clears
   * serialize against pending writes. The thread is a daemon: normal lifecycle transitions keep the
   * process alive long enough for accepted entries to drain; only process death can drop the last
   * unwritten entries, which is acceptable for diagnostics.
   */
  private val operations: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "diagnostics-writer").apply { isDaemon = true }
  }

  fun log(context: Context, level: String, tag: String, message: String) {
    enqueueWrite(diagnosticsDirectory(context), level, tag, message)
  }

  /** Records one allowlisted structured event on the existing sanitized write path. */
  fun record(context: Context, event: DiagnosticsEvent): Boolean =
    recordEvent(diagnosticsDirectory(context), event)

  internal fun recordEvent(
    directory: File,
    event: DiagnosticsEvent,
    executor: Executor = operations,
  ): Boolean =
    enqueueWrite(
      directory,
      event.level.toLevelCode(),
      event.tag,
      event.message,
      executor,
    )

  fun info(context: Context, tag: String, message: String) = log(context, "I", tag, message)

  fun warn(context: Context, tag: String, message: String) = log(context, "W", tag, message)

  fun error(context: Context, tag: String, message: String) = log(context, "E", tag, message)

  /**
   * Enqueues one append without performing disk I/O on the calling thread. The [executor] parameter
   * exists so tests can intercept submission; production always uses the shared writer.
   */
  internal fun enqueueWrite(
    directory: File,
    level: String,
    tag: String,
    message: String,
    executor: Executor = operations,
  ): Boolean =
    runCatching {
      executor.execute { runCatching { writeEntry(directory, level, tag, message) } }
      true
    }
      .getOrDefault(false)

  /** Blocks until every previously accepted operation has completed. */
  internal fun flush() {
    await {}
  }

  fun read(context: Context): String {
    val directory = diagnosticsDirectory(context)
    return await { readEntries(directory) }
  }

  fun clear(context: Context) {
    val directory = diagnosticsDirectory(context)
    await {
      removeExports(context)
      clearEntries(directory)
    }
  }

  private fun <T> await(operation: () -> T): T =
    try {
      operations.submit(Callable(operation)).get()
    } catch (error: ExecutionException) {
      throw error.cause ?: error
    } catch (error: InterruptedException) {
      Thread.currentThread().interrupt()
      throw IllegalStateException("Diagnostics operation was interrupted.", error)
    }

  private fun removeExports(context: Context) {
    File(context.cacheDir, "diagnostic-exports").listFiles()?.forEach {
      Files.deleteIfExists(it.toPath())
    }
  }

  internal fun shareIntent(
    context: Context,
    metadata: DiagnosticsExportMetadata = currentExportMetadata(context),
  ): android.content.Intent {
    val directory = diagnosticsDirectory(context)
    return await { buildShareIntent(context, directory, metadata) }
  }

  private fun buildShareIntent(
    context: Context,
    directory: File,
    metadata: DiagnosticsExportMetadata,
  ): android.content.Intent {
    val text = buildExportText(directory, metadata)
    removeExports(context)
    return android.content.Intent(android.content.Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(
        android.content.Intent.EXTRA_SUBJECT,
        context.getString(R.string.diagnostics_share_subject),
      )
      if (text.length <= MAX_READ_CHARS) {
        putExtra(android.content.Intent.EXTRA_TEXT, text)
      } else {
        val exports = File(context.cacheDir, "diagnostic-exports")
        Files.createDirectories(exports.toPath())
        val file = File.createTempFile("startup-", ".txt", exports)
        file.writeText(text)
        val uri =
          androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.updates",
            file,
          )
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    }
  }

  /** Export representation: metadata header followed by the persisted, sanitized entries. */
  @Synchronized
  internal fun buildExportText(directory: File, metadata: DiagnosticsExportMetadata): String =
    buildExportHeader(metadata) + "\n" + exportEntries(directory)

  @Synchronized
  internal fun exportEntries(directory: File): String =
    listOf("$LOG_FILE.1", LOG_FILE)
      .joinToString("") { name ->
        val file = File(directory, name)
        if (file.exists())
          file.bufferedReader().useLines { lines ->
            lines.joinToString("") { sanitize(it) + "\n" }
          }
        else ""
      }
      .ifBlank { "No diagnostic entries yet." }

  @Synchronized
  internal fun writeEntry(directory: File, level: String, tag: String, message: String) {
    if (!directory.exists() && !directory.mkdirs()) return
    val file = File(directory, LOG_FILE)
    if (file.length() >= MAX_LOG_BYTES) {
      val previous = File(directory, "$LOG_FILE.1")
      previous.delete()
      if (!file.renameTo(previous)) file.writeText("")
    }
    val safeMessage = sanitize(message).take(4_000)
    val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
    file.appendText("$timestamp $level/$tag: $safeMessage\n")
  }

  @Synchronized
  internal fun readEntries(directory: File): String {
    val previous = readTail(File(directory, "$LOG_FILE.1"))
    val current = readTail(File(directory, LOG_FILE))
    return sanitize(previous + current).takeLast(MAX_READ_CHARS).ifBlank {
      "No diagnostic entries yet."
    }
  }

  private fun readTail(file: File): String {
    val path = file.toPath()
    try {
      if (!Files.readAttributes(path, BasicFileAttributes::class.java).isRegularFile) {
        throw IOException("Invalid diagnostics log file.")
      }
      return Files.newByteChannel(path).use { channel ->
        val size = channel.size()
        val bytes = ByteBuffer.allocate(minOf(size, MAX_READ_BYTES.toLong()).toInt())
        channel.position(size - bytes.capacity())
        while (bytes.hasRemaining() && channel.read(bytes) > 0) {
          // Fill the buffer, including when a read returns fewer bytes than requested.
        }
        bytes.array().decodeToString(endIndex = bytes.position())
      }
    } catch (_: NoSuchFileException) {
      return ""
    }
  }

  @Synchronized
  internal fun clearEntries(directory: File) {
    try {
      Files.deleteIfExists(File(directory, LOG_FILE).toPath())
    } finally {
      Files.deleteIfExists(File(directory, "$LOG_FILE.1").toPath())
    }
  }

  internal fun sanitize(value: String): String =
    value
      .replace(urlPattern, "[URL]")
      .replace(secretHeaderPattern) { match -> "${match.groupValues[1]}[REDACTED]" }
      .replace(bearerPattern) { match -> "${match.groupValues[1]}[REDACTED]" }
      .replace(secretPattern) { match -> "${match.groupValues[1]}[REDACTED]" }
      .replace(jsonSecretPattern) { match -> "${match.groupValues[1]}[REDACTED]" }
      .replace(querySecretPattern) { match -> "${match.groupValues[1]}[REDACTED]" }
}

/** Safe build/runtime facts for the user-initiated diagnostics export header. */
internal data class DiagnosticsExportMetadata(
  val appVersion: String?,
  val androidApiLevel: Int,
  val geckoViewBuild: String?,
  val exportedAt: String,
)

/** Builds the clearly labeled export header. Only the approved fields may appear. */
internal fun buildExportHeader(metadata: DiagnosticsExportMetadata): String =
  buildString {
    appendLine("LastHavenPlus diagnostics export")
    append("App version: ")
    appendLine(metadata.appVersion ?: "unknown")
    append("Android API level: ")
    appendLine(metadata.androidApiLevel)
    metadata.geckoViewBuild?.let { build ->
      append("GeckoView build: ")
      appendLine(build)
    }
    append("Exported: ")
    appendLine(metadata.exportedAt)
  }
    .removeSuffix("\n")

internal fun currentExportMetadata(context: Context): DiagnosticsExportMetadata =
  DiagnosticsExportMetadata(
    appVersion =
      runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        .getOrNull(),
    androidApiLevel = android.os.Build.VERSION.SDK_INT,
    geckoViewBuild =
      "milestone ${org.mozilla.geckoview.BuildConfig.GRE_MILESTONE} " +
        "(build ${org.mozilla.geckoview.BuildConfig.MOZ_APP_BUILDID})",
    exportedAt = exportTimestamp(),
  )

private fun exportTimestamp(): String =
  SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    .format(Date())

package com.neonyne.lasthavenlauncher

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption

/** Validates and restores a persisted, user-confirmed Android installer handoff. */
internal interface PendingInstallerStateStore {
  fun getString(key: String): String?

  /** Returns false when SharedPreferences could not durably commit the removal. */
  fun remove(key: String): Boolean
}

internal object UpdateInstallerStatePolicy {
  fun validatedPendingUri(
    rawUri: String?,
    packageName: String,
    updatesDirectory: File,
  ): String? {
    if (rawUri.isNullOrBlank()) return null
    val parsed = runCatching { URI(rawUri) }.getOrNull() ?: return null
    if (
      parsed.scheme != "content" ||
        parsed.rawAuthority != "$packageName.updates" ||
        parsed.rawQuery != null ||
        parsed.rawFragment != null
    ) {
      return null
    }
    val segments = parsed.rawPath?.split("/")?.filter(String::isNotEmpty) ?: return null
    val name = UpdateFileCleanup.managedApkName(
      parsed.scheme,
      parsed.rawAuthority,
      segments,
      packageName,
    ) ?: return null
    val directory = runCatching { updatesDirectory.canonicalFile }.getOrNull() ?: return null
    val apk = File(updatesDirectory, name)
    if (
      Files.isSymbolicLink(apk.toPath()) ||
        !Files.isRegularFile(apk.toPath(), LinkOption.NOFOLLOW_LINKS)
    ) {
      return null
    }
    val canonicalApk = runCatching { apk.canonicalFile }.getOrNull() ?: return null
    if (canonicalApk.parentFile != directory) return null
    return rawUri
  }

  fun loadPendingUri(
    store: PendingInstallerStateStore,
    packageName: String,
    updatesDirectory: File,
    onInvalid: () -> Unit,
    onClearFailure: () -> Unit,
  ): String? {
    val rawUri = store.getString(UpdateFileCleanup.KEY_PENDING_UPDATE_URI) ?: return null
    val validated = validatedPendingUri(rawUri, packageName, updatesDirectory)
    if (validated != null) return validated
    onInvalid()
    if (!store.remove(UpdateFileCleanup.KEY_PENDING_UPDATE_URI)) onClearFailure()
    return null
  }

  fun shouldResumeInstaller(canRequestInstalls: Boolean, pendingUri: String?): Boolean =
    canRequestInstalls && pendingUri != null
}

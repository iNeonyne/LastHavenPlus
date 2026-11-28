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

internal data class InstallerHandoffSnapshot(
  val pendingUri: String?,
  val handoffApkName: String?,
  val candidateApkName: String?,
)

internal object UpdateInstallerStatePolicy {
  fun commitSafely(commit: () -> Boolean): Boolean = runCatching(commit).getOrDefault(false)

  fun prepareCandidate(
    previousHandoffApkName: String?,
    candidateApkName: String,
  ): InstallerHandoffSnapshot =
    InstallerHandoffSnapshot(
      pendingUri = null,
      handoffApkName = previousHandoffApkName?.takeIf(UpdateFileCleanup::isManagedApkName),
      candidateApkName = candidateApkName.takeIf(UpdateFileCleanup::isManagedApkName),
    )

  fun restoreAfterLaunchFailure(
    candidateState: InstallerHandoffSnapshot,
    pendingUri: String,
    previousHandoffApkName: String?,
  ): InstallerHandoffSnapshot =
    candidateState.copy(
      pendingUri = pendingUri,
      handoffApkName = previousHandoffApkName?.takeIf(UpdateFileCleanup::isManagedApkName),
      candidateApkName = null,
    )

  fun promoteAfterLaunch(candidateState: InstallerHandoffSnapshot): InstallerHandoffSnapshot =
    candidateState.copy(
      pendingUri = null,
      handoffApkName = candidateState.candidateApkName,
      candidateApkName = null,
    )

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
    val name =
      UpdateFileCleanup.managedApkName(
        parsed.scheme,
        parsed.rawAuthority,
        segments,
        packageName,
      ) ?: return null
    if (parsed.rawPath != "/update_apks/$name") return null
    val directory = runCatching { updatesDirectory.canonicalFile }.getOrNull() ?: return null
    val apk = File(updatesDirectory, name)
    val isSafeRegularFile = runCatching {
      !Files.isSymbolicLink(apk.toPath()) &&
        Files.isRegularFile(apk.toPath(), LinkOption.NOFOLLOW_LINKS)
    }
      .getOrDefault(false)
    if (!isSafeRegularFile) return null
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
    val key = UpdateFileCleanup.KEY_PENDING_UPDATE_URI
    val rawUri =
      try {
        store.getString(key)
      } catch (_: Exception) {
        onInvalid()
        if (!runCatching { store.remove(key) }.getOrDefault(false)) onClearFailure()
        return null
      } ?: return null
    val validated = validatedPendingUri(rawUri, packageName, updatesDirectory)
    if (validated != null) return validated
    onInvalid()
    if (!runCatching { store.remove(key) }.getOrDefault(false)) onClearFailure()
    return null
  }

  fun shouldResumeInstaller(canRequestInstalls: Boolean, pendingUri: String?): Boolean =
    canRequestInstalls && pendingUri != null
}

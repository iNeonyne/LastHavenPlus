package com.neonyne.lasthavenlauncher

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateInstallerStatePolicyTest {
  private val packageName = "com.neonyne.lasthavenlauncher"

  private fun apkName() =
    "LastHavenPlus-update-123-12345678-1234-1234-1234-123456789abc.apk"

  private fun uri(name: String = apkName()) =
    "content://$packageName.updates/update_apks/$name"

  @Test
  fun preferenceCommitsReturnFalseInsteadOfThrowing() {
    assertTrue(UpdateInstallerStatePolicy.commitSafely { true })
    assertFalse(UpdateInstallerStatePolicy.commitSafely { false })
    assertFalse(
      UpdateInstallerStatePolicy.commitSafely {
        throw IllegalStateException("preference disk write failed")
      },
    )
  }

  @Test
  fun acceptsOnlyExistingRegularApksFromTheExpectedProviderRoot() {
    val directory = Files.createTempDirectory("installer-state").toFile()
    try {
      File(directory, apkName()).writeText("verified")
      assertEquals(
        uri(),
        UpdateInstallerStatePolicy.validatedPendingUri(uri(), packageName, directory),
      )
      assertNull(
        UpdateInstallerStatePolicy.validatedPendingUri(
          "content://other.package.updates/update_apks/${apkName()}",
          packageName,
          directory,
        ),
      )
      assertNull(
        UpdateInstallerStatePolicy.validatedPendingUri(
          "content://$packageName.updates/other_root/${apkName()}",
          packageName,
          directory,
        ),
      )
      assertNull(
        UpdateInstallerStatePolicy.validatedPendingUri(
          "content://$packageName.updates/update_apks/missing.apk",
          packageName,
          directory,
        ),
      )
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun rejectsMalformedUnmanagedAndQueryBearingUrisWithoutThrowing() {
    val directory = Files.createTempDirectory("installer-state").toFile()
    try {
      for (value in listOf("%%%not-a-uri", "file:///tmp/update.apk", uri() + "?token=secret")) {
        assertNull(UpdateInstallerStatePolicy.validatedPendingUri(value, packageName, directory))
      }
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun rejectsSymlinkedPendingApk() {
    val directory = Files.createTempDirectory("installer-state").toFile()
    val outside = Files.createTempFile("installer-target", ".apk")
    try {
      Files.createSymbolicLink(File(directory, apkName()).toPath(), outside)
      assertNull(UpdateInstallerStatePolicy.validatedPendingUri(uri(), packageName, directory))
    } finally {
      directory.deleteRecursively()
      Files.deleteIfExists(outside)
    }
  }

  @Test
  fun invalidPersistedUriIsClearedAndCommitFailureIsReportedWithoutThrowing() {
    class Store(var value: String?, var commitSucceeds: Boolean) : PendingInstallerStateStore {
      override fun getString(key: String): String? = value

      override fun remove(key: String): Boolean {
        if (commitSucceeds) value = null
        return commitSucceeds
      }
    }

    val directory = Files.createTempDirectory("installer-state").toFile()
    try {
      val store = Store("not a content uri", commitSucceeds = false)
      var invalidReported = false
      var clearFailureReported = false
      val result =
        UpdateInstallerStatePolicy.loadPendingUri(
          store,
          packageName,
          directory,
          onInvalid = { invalidReported = true },
          onClearFailure = { clearFailureReported = true },
        )
      assertNull(result)
      assertTrue(invalidReported)
      assertTrue(clearFailureReported)
      assertEquals("not a content uri", store.value)
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun successfullyClearsMalformedPendingUri() {
    class Store(var value: String?) : PendingInstallerStateStore {
      override fun getString(key: String): String? = value

      override fun remove(key: String): Boolean {
        value = null
        return true
      }
    }

    val directory = Files.createTempDirectory("installer-state").toFile()
    try {
      val store = Store("not a content uri")
      val result =
        UpdateInstallerStatePolicy.loadPendingUri(
          store,
          packageName,
          directory,
          onInvalid = {},
          onClearFailure = { throw AssertionError("successful preference removal must not fail") },
        )
      assertNull(result)
      assertNull(store.value)
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun preferenceTypeAndRemovalExceptionsDoNotEscapeActivityResume() {
    val directory = Files.createTempDirectory("installer-state").toFile()
    try {
      val store =
        object : PendingInstallerStateStore {
          override fun getString(key: String): String? =
            throw ClassCastException("wrong persisted preference type")

          override fun remove(key: String): Boolean =
            throw IllegalStateException("preference store unavailable")
        }
      var invalidReported = false
      var clearFailureReported = false
      assertNull(
        UpdateInstallerStatePolicy.loadPendingUri(
          store,
          packageName,
          directory,
          onInvalid = { invalidReported = true },
          onClearFailure = { clearFailureReported = true },
        ),
      )
      assertTrue(invalidReported)
      assertTrue(clearFailureReported)
    } finally {
      directory.deleteRecursively()
    }
  }

  @Test
  fun installerHandoffTransitionsRetainCandidateUntilPromotionAndRestoreOnFailure() {
    val previous = "LastHavenPlus-update-1-12345678-1234-1234-1234-123456789abc.apk"
    val candidate = "LastHavenPlus-update-2-22345678-1234-1234-1234-123456789abc.apk"
    val pending = uri(candidate)

    val beforeLaunch =
      UpdateInstallerStatePolicy.prepareCandidate(previous, candidate)
    assertNull(beforeLaunch.pendingUri)
    assertEquals(previous, beforeLaunch.handoffApkName)
    assertEquals(candidate, beforeLaunch.candidateApkName)
    assertEquals(
      setOf(previous, candidate),
      UpdateFileCleanup.protectedApkNames(
        beforeLaunch.pendingUri,
        beforeLaunch.handoffApkName,
        beforeLaunch.candidateApkName,
      ),
    )

    val afterLaunchFailure =
      UpdateInstallerStatePolicy.restoreAfterLaunchFailure(beforeLaunch, pending, previous)
    assertEquals(pending, afterLaunchFailure.pendingUri)
    assertEquals(previous, afterLaunchFailure.handoffApkName)
    assertNull(afterLaunchFailure.candidateApkName)

    val afterSuccessfulLaunch = UpdateInstallerStatePolicy.promoteAfterLaunch(beforeLaunch)
    assertNull(afterSuccessfulLaunch.pendingUri)
    assertEquals(candidate, afterSuccessfulLaunch.handoffApkName)
    assertNull(afterSuccessfulLaunch.candidateApkName)

    // If promotion persistence fails, the pre-launch candidate snapshot remains on disk/protected.
    assertEquals(candidate, beforeLaunch.candidateApkName)
  }

  @Test
  fun validPersistedUriIsRetainedForActivityResume() {
    class Store(var value: String?) : PendingInstallerStateStore {
      override fun getString(key: String): String? = value

      override fun remove(key: String): Boolean {
        value = null
        return true
      }
    }

    val directory = Files.createTempDirectory("installer-state").toFile()
    try {
      File(directory, apkName()).writeText("verified")
      val store = Store(uri())
      val result =
        UpdateInstallerStatePolicy.loadPendingUri(
          store,
          packageName,
          directory,
          onInvalid = { throw AssertionError("valid pending state must not be discarded") },
          onClearFailure = { throw AssertionError("no removal should be attempted") },
        )
      assertEquals(uri(), result)
      assertTrue(UpdateInstallerStatePolicy.shouldResumeInstaller(true, result))
      assertFalse(UpdateInstallerStatePolicy.shouldResumeInstaller(false, result))
      assertFalse(UpdateInstallerStatePolicy.shouldResumeInstaller(true, null))
    } finally {
      directory.deleteRecursively()
    }
  }
}

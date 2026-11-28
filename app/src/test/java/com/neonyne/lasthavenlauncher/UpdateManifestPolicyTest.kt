package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestPolicyTest {
  @Test
  fun acceptsValidNewerManifest() {
    UpdateManifestPolicy.validateApk(
      schemaVersion = 1,
      manifestVersion = "1.1.0",
      expectedReleaseVersion = "1.1.0",
      versionCode = 1_001_000,
      expectedVersionCode = 1_001_000,
      installedVersionCode = 1_000_000,
      apkSize = 100,
      releaseAssetSize = 100,
      maximumApkBytes = 500,
    )
  }

  @Test
  fun rejectsUnsupportedOrInconsistentManifestFields() {
    val invalidCases: List<() -> Unit> =
      listOf(
        { validate(schemaVersion = 2) },
        { validate(manifestVersion = "1.2.0") },
        { validate(versionCode = 1_000_000) },
        { validate(installedVersionCode = 1_001_000) },
        { validate(apkSize = 0) },
        { validate(apkSize = 501) },
        { validate(releaseAssetSize = 99) },
      )
    invalidCases.forEach { action ->
      try {
        action()
        throw AssertionError("Expected invalid manifest to be rejected")
      } catch (_: IllegalStateException) {
        // Expected.
      }
    }
  }

  @Test
  fun acceptsVersionedAndLegacyManifestNames() {
    for (name in listOf("LastHavenPlus-2.5.1-stable-arm64-v8a.apk", "lasthavenplus-arm64.apk")) {
      assertEquals(name, UpdateManifestPolicy.validatedApkAssetName(name, "2.5.1"))
    }
  }

  @Test
  fun rejectsUnsafeOrUnexpectedManifestNames() {
    val names =
      listOf(
        "../LastHavenPlus-2.5.1-stable-arm64-v8a.apk",
        "https://github.com/LastHavenPlus-2.5.1-stable-arm64-v8a.apk",
        "LastHavenPlus-2.5.0-stable-arm64-v8a.apk",
        "LastHavenPlus-2.5.1-beta-arm64-v8a.apk",
        "LastHavenPlus-2.5.1-stable-x86_64.apk",
      )
    for (name in names) {
      try {
        UpdateManifestPolicy.validatedApkAssetName(name, "2.5.1")
        throw AssertionError("Expected APK asset name to be rejected: $name")
      } catch (_: IllegalStateException) {
        // Expected.
      }
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsInvalidApkAssetVersion() {
    UpdateManifestPolicy.validatedApkAssetName("lasthavenplus-arm64.apk", "../latest")
  }

  @Test
  fun onlyUsesPatchForExactInstalledBaseVersionAndCode() {
    assertTrue(UpdateManifestPolicy.isPatchCompatible("1.0.0", 1_000_000, "1.0.0", 1_000_000))
    assertFalse(UpdateManifestPolicy.isPatchCompatible("1.0.0", 1_000_000, "0.9.0", 900_000))
    assertFalse(UpdateManifestPolicy.isPatchCompatible("1.0.0", 1_000_000, "1.0.0", 999_999))
  }

  private fun validate(
    schemaVersion: Int = 1,
    manifestVersion: String = "1.1.0",
    versionCode: Long = 1_001_000,
    installedVersionCode: Long = 1_000_000,
    apkSize: Long = 100,
    releaseAssetSize: Long = 100,
  ) {
    UpdateManifestPolicy.validateApk(
      schemaVersion = schemaVersion,
      manifestVersion = manifestVersion,
      expectedReleaseVersion = "1.1.0",
      versionCode = versionCode,
      expectedVersionCode = 1_001_000,
      installedVersionCode = installedVersionCode,
      apkSize = apkSize,
      releaseAssetSize = releaseAssetSize,
      maximumApkBytes = 500,
    )
  }
}

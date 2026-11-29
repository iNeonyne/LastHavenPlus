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
  fun prefersVersionedAssetWhileRetainingLegacyManifestName() {
    val versioned = "LastHavenPlus-2.5.1-stable-arm64-v8a.apk"
    val legacy = "lasthavenplus-arm64.apk"

    assertEquals(versioned, UpdateManifestPolicy.resolveApkAssetName(legacy, versioned, "2.5.1"))
    assertEquals(legacy, UpdateManifestPolicy.resolveApkAssetName(legacy, null, "2.5.1"))
    assertEquals(versioned, UpdateManifestPolicy.resolveApkAssetName(versioned, null, "2.5.1"))
  }

  @Test
  fun rejectsInconsistentDualNameManifest() {
    try {
      UpdateManifestPolicy.resolveApkAssetName(
        legacyName = "LastHavenPlus-2.5.1-stable-arm64-v8a.apk",
        versionedName = "LastHavenPlus-2.5.1-stable-arm64-v8a.apk",
        version = "2.5.1",
      )
      throw AssertionError("Expected inconsistent legacy manifest name to be rejected")
    } catch (_: IllegalStateException) {
      // Expected.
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

  @Test
  fun invalidPatchFallsBackWithRedactedReason() {
    val messages = mutableListOf<String>()
    val patch =
      UpdateManifestPolicy.optionalPatch<String>(messages::add) {
        error("Missing private-asset-name at https://example.invalid/?token=secret")
      }
    org.junit.Assert.assertNull(patch)
    assertEquals(
      listOf(
        "Differential patch metadata rejected (inconsistent release metadata). Using the full APK.",
      ),
      messages,
    )
  }

  @Test
  fun optionalPatchRedactsDifferentMalformedMetadataExceptionTypes() {
    val messages = mutableListOf<String>()
    UpdateManifestPolicy.optionalPatch<String>(messages::add) {
      throw IllegalArgumentException("private asset URL https://example.invalid/?token=secret")
    }
    UpdateManifestPolicy.optionalPatch<String>(messages::add) {
      throw java.io.IOException("private download path /tmp/secret")
    }

    assertEquals(
      listOf(
        "Differential patch metadata rejected (invalid field value). Using the full APK.",
        "Differential patch metadata rejected (unreadable field). Using the full APK.",
      ),
      messages,
    )
    assertTrue(messages.none { it.contains("secret") || it.contains("example.invalid") })
  }

  @Test
  fun optionalPatchPreservesValidAndAbsentResultsWithoutWarnings() {
    val onInvalid: (String) -> Unit = { throw AssertionError(it) }
    assertEquals("delta", UpdateManifestPolicy.optionalPatch(onInvalid) { "delta" })
    org.junit.Assert.assertNull(UpdateManifestPolicy.optionalPatch<String>(onInvalid) { null })
  }

  @Test
  fun selectsFullApkWhenPatchIsAtLeastAsLarge() {
    fun selectedDownload(patchSize: Long) =
      UpdateFallback.withFullFallback(
        preferDelta = UpdateManifestPolicy.isPatchSizeEligible(patchSize, 100, 500),
        deltaAttempt = { "patch" },
        fullAttempt = { "full" },
      )

    assertEquals("patch", selectedDownload(99))
    assertEquals("full", selectedDownload(100))
    assertEquals("full", selectedDownload(101))
    assertFalse(UpdateManifestPolicy.isPatchSizeEligible(501, 600, 500))
    assertFalse(UpdateManifestPolicy.isPatchSizeEligible(0, 100, 500))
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

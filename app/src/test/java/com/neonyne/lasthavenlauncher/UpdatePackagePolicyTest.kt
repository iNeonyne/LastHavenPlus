package com.neonyne.lasthavenlauncher

import org.junit.Assert.assertThrows
import org.junit.Test

class UpdatePackagePolicyTest {
  private val signer = "a".repeat(64)
  private val otherSigner = "b".repeat(64)

  private fun validate(
    packageName: String = "com.neonyne.lasthavenlauncher",
    versionCode: Long = 2_500_001,
    versionName: String? = "2.5.1",
    installedSigners: Set<String> = setOf(signer),
    updateSigners: Set<String> = setOf(signer),
  ) {
    UpdatePackagePolicy.validate(
      packageName = packageName,
      expectedPackageName = "com.neonyne.lasthavenlauncher",
      versionCode = versionCode,
      expectedVersionCode = 2_500_001,
      versionName = versionName,
      expectedVersionName = "2.5.1",
      installedSignerFingerprints = installedSigners,
      updateSignerFingerprints = updateSigners,
      releaseSignerFingerprint = signer,
    )
  }

  @Test
  fun acceptsOnlyMatchingPackageVersionAndReleaseSigner() {
    validate()
  }

  @Test
  fun rejectsPackageVersionAndSignerMismatches() {
    assertThrows(IllegalStateException::class.java) {
      validate(packageName = "com.example.other")
    }
    assertThrows(IllegalStateException::class.java) {
      validate(versionCode = 2_500_000)
    }
    assertThrows(IllegalStateException::class.java) {
      validate(versionName = "2.5.0")
    }
    assertThrows(IllegalStateException::class.java) {
      validate(installedSigners = emptySet())
    }
    assertThrows(IllegalStateException::class.java) {
      validate(installedSigners = setOf(otherSigner), updateSigners = setOf(otherSigner))
    }
    assertThrows(IllegalStateException::class.java) {
      validate(updateSigners = setOf(otherSigner))
    }
  }
}

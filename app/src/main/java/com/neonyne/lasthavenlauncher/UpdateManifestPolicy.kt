package com.neonyne.lasthavenlauncher

/** Validates the release manifest fields before any update is offered. */
internal object UpdateManifestPolicy {
  private const val LEGACY_APK_NAME = "lasthavenplus-arm64.apk"

  fun validatedApkAssetName(name: String, version: String): String {
    require(version.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+"""))) {
      "APK asset version must use MAJOR.MINOR.PATCH"
    }
    check(name == "LastHavenPlus-$version-stable-arm64-v8a.apk" || name == LEGACY_APK_NAME) {
      "Update manifest references an unexpected APK"
    }
    return name
  }

  fun validateApk(
    schemaVersion: Int,
    manifestVersion: String,
    expectedReleaseVersion: String,
    versionCode: Long,
    expectedVersionCode: Long,
    installedVersionCode: Long,
    apkSize: Long,
    releaseAssetSize: Long,
    maximumApkBytes: Long,
  ) {
    check(schemaVersion == 1) { "Unsupported update manifest version" }
    check(manifestVersion == expectedReleaseVersion) {
      "Update manifest version does not match the release tag"
    }
    check(versionCode == expectedVersionCode) {
      "Update manifest versionCode does not match the release tag"
    }
    check(versionCode > installedVersionCode) {
      "Update versionCode is not newer than the installed app"
    }
    check(apkSize in 1..maximumApkBytes) { "Update APK size is invalid" }
    check(releaseAssetSize == apkSize) {
      "GitHub APK asset size does not match the update manifest"
    }
  }

  fun isPatchCompatible(
    currentVersion: String,
    installedVersionCode: Long,
    baseVersion: String,
    baseVersionCode: Long,
  ): Boolean = currentVersion == baseVersion && installedVersionCode == baseVersionCode
}

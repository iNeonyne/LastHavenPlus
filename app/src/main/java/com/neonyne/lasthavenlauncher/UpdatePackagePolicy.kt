package com.neonyne.lasthavenlauncher

/** Pure acceptance policy for a reconstructed APK before Android installer handoff. */
internal object UpdatePackagePolicy {
  fun validate(
    packageName: String,
    expectedPackageName: String,
    versionCode: Long,
    expectedVersionCode: Long,
    versionName: String?,
    expectedVersionName: String,
    installedSignerFingerprints: Set<String>,
    updateSignerFingerprints: Set<String>,
    releaseSignerFingerprint: String,
  ) {
    check(packageName == expectedPackageName) {
      "Update package ID does not match this launcher"
    }
    check(versionCode == expectedVersionCode) {
      "Update APK versionCode does not match the release manifest"
    }
    check(versionName == expectedVersionName) {
      "Update APK version does not match the release tag"
    }
    check(installedSignerFingerprints.isNotEmpty() && updateSignerFingerprints.isNotEmpty()) {
      "Update APK has no signing certificate"
    }
    check(releaseSignerFingerprint in installedSignerFingerprints) {
      "Installed app does not use the configured LastHaven release key"
    }
    check(
      updateSignerFingerprints == installedSignerFingerprints &&
        releaseSignerFingerprint in updateSignerFingerprints,
    ) {
      "Update APK was not signed with the installed LastHaven release key"
    }
  }
}

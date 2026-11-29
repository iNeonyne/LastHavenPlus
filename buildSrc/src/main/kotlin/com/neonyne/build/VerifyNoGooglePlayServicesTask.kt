package com.neonyne.build

import org.gradle.api.DefaultTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Verification-only task with no outputs")
abstract class VerifyNoGooglePlayServicesTask : DefaultTask() {
  @get:Input
  abstract val resolvedModuleCoordinates: ListProperty<String>

  @TaskAction
  fun verifyDependencies() {
    val googleArtifacts =
      ReleaseVerificationChecks.forbiddenGooglePlayServices(resolvedModuleCoordinates.get())

    check(googleArtifacts.isEmpty()) {
      "Google Play services must not be present in releaseRuntimeClasspath: " +
        googleArtifacts.joinToString()
    }
  }
}

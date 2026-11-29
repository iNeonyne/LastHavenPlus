package com.neonyne.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Verification tasks do not produce build outputs.")
abstract class VerifyNoGooglePlayServicesTask : DefaultTask() {
  @get:Input abstract val resolvedComponents: ListProperty<String>

  @TaskAction
  fun verify() {
    val googleArtifacts = googlePlayServicesComponents(resolvedComponents.get())
    check(googleArtifacts.isEmpty()) {
      "Google Play services must not be present in releaseRuntimeClasspath: " +
        googleArtifacts.joinToString()
    }
  }
}

internal fun googlePlayServicesComponents(components: List<String>): List<String> =
  components.filter { it.startsWith("com.google.android.gms:") }.sorted()

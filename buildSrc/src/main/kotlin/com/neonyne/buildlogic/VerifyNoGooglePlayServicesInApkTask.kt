package com.neonyne.buildlogic

import java.util.Collections
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Verification tasks do not produce build outputs.")
abstract class VerifyNoGooglePlayServicesInApkTask : DefaultTask() {
  @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val apkFiles: ConfigurableFileCollection

  @TaskAction
  fun verify() {
    val apk =
      apkFiles.files
        .filter { it.isFile }
        .sortedBy { if (it.name.endsWith("-unsigned.apk")) 0 else 1 }
        .firstOrNull()
    check(apk != null) {
      "Release APK was not found for Google Play services verification."
    }

    ZipFile(apk).use { archive ->
      val dexEntries =
        Collections.list(archive.entries()).filter { it.name.matches(Regex("classes(\\d*)?\\.dex")) }
      val containsGooglePlayServices =
        dexEntries.any { entry ->
          archive.getInputStream(entry).use { input ->
            GooglePlayServicesDexScanner.containsGooglePlayServicesClass(input.readBytes())
          }
        }
      check(!containsGooglePlayServices) {
        "Google Play services class definitions were found in the release APK."
      }
    }
  }
}

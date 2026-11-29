package com.neonyne.buildlogic

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifyNoGooglePlayServicesTasksTest {
  @get:Rule val temporaryFolder = TemporaryFolder()

  @Test
  fun dependencyTaskAllowsNonGooglePlayServicesComponents() {
    val task =
      ProjectBuilder.builder().build().tasks.create(
        "verifyDependencies",
        VerifyNoGooglePlayServicesTask::class.java,
      )
    task.resolvedComponents.set(
      listOf("project :app", "org.mozilla.geckoview:geckoview:161.0", "androidx.core:core:1.0"),
    )

    task.verify()
  }

  @Test(expected = IllegalStateException::class)
  fun dependencyTaskRejectsGooglePlayServicesComponents() {
    val task =
      ProjectBuilder.builder().build().tasks.create(
        "verifyDependencies",
        VerifyNoGooglePlayServicesTask::class.java,
      )
    task.resolvedComponents.set(
      listOf("org.mozilla.geckoview:geckoview:161.0", "com.google.android.gms:play-services-base:18.5.0"),
    )

    task.verify()
  }

  @Test
  fun apkTaskAllowsDexWithoutGooglePlayServicesClasses() {
    val apk = createApk("Landroidx/core/view/ViewCompat;")
    val task =
      ProjectBuilder.builder().build().tasks.create(
        "verifyApk",
        VerifyNoGooglePlayServicesInApkTask::class.java,
      )
    task.apkFiles.from(apk)

    task.verify()
  }

  @Test(expected = IllegalStateException::class)
  fun apkTaskRejectsDexWithGooglePlayServicesClasses() {
    val apk =
      createApk("Lcom/google/android/gms/auth/api/signin/GoogleSignInAccount;")
    val task =
      ProjectBuilder.builder().build().tasks.create(
        "verifyApk",
        VerifyNoGooglePlayServicesInApkTask::class.java,
      )
    task.apkFiles.from(apk)

    task.verify()
  }

  @Test
  fun componentFilterMatchesExactGooglePlayServicesGroup() {
    assertEquals(
      listOf("com.google.android.gms:play-services-base:18.5.0"),
      googlePlayServicesComponents(
        listOf(
          "com.google.android.gms:play-services-base:18.5.0",
          "com.google.android.gms-extra:fake:1.0",
          "org.mozilla.geckoview:geckoview:161.0",
        ),
      ),
    )
  }

  private fun createApk(descriptor: String): File {
    val apk = temporaryFolder.newFile("test.apk")
    ZipOutputStream(apk.outputStream()).use { archive ->
      archive.putNextEntry(ZipEntry("classes.dex"))
      archive.write(dexWithClassDescriptor(descriptor))
      archive.closeEntry()
    }
    return apk
  }

  private fun dexWithClassDescriptor(descriptor: String): ByteArray {
    val descriptorBytes = descriptor.toByteArray(Charsets.UTF_8)
    val stringDataOffset = 152
    val dex = ByteArray(stringDataOffset + 1 + descriptorBytes.size + 1)
    writeUInt(dex, 56, 1)
    writeUInt(dex, 60, 112)
    writeUInt(dex, 64, 1)
    writeUInt(dex, 68, 116)
    writeUInt(dex, 96, 1)
    writeUInt(dex, 100, 120)
    writeUInt(dex, 112, stringDataOffset)
    writeUInt(dex, 116, 0)
    writeUInt(dex, 120, 0)
    dex[stringDataOffset] = descriptorBytes.size.toByte()
    descriptorBytes.copyInto(dex, stringDataOffset + 1)
    dex[stringDataOffset + 1 + descriptorBytes.size] = 0
    return dex
  }

  private fun writeUInt(bytes: ByteArray, offset: Int, value: Int) {
    for (index in 0 until 4) {
      bytes[offset + index] = (value ushr (index * 8)).toByte()
    }
  }
}

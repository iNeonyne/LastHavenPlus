package com.neonyne.build

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReleaseVerificationChecksTest {
  @Rule @JvmField val temporaryFolder = TemporaryFolder()

  @Test
  fun rejectsOnlyGooglePlayServicesGroup() {
    assertEquals(
      listOf("com.google.android.gms:play-services-base:1.2.3"),
      ReleaseVerificationChecks.forbiddenGooglePlayServices(
        listOf(
          "androidx.core:core:1.0.0",
          "com.google.android.gms:play-services-base:1.2.3",
          "com.google.android.gmsx:lookalike:1.0",
        ),
      ),
    )
  }

  @Test
  fun acceptsUnrelatedDependencies() {
    assertTrue(
      ReleaseVerificationChecks.forbiddenGooglePlayServices(
        listOf("androidx.core:core:1.0.0", "org.mozilla.geckoview:geckoview:161.0"),
      ).isEmpty(),
    )
  }

  @Test
  fun detectsGooglePlayServicesClassesInApk() {
    val apk = createApk("Lcom/google/android/gms/common/GoogleApiAvailability;")
    assertTrue(ReleaseVerificationChecks.apkContainsGooglePlayServicesClasses(apk))
  }

  @Test
  fun acceptsUnrelatedDexClassesInApk() {
    val apk = createApk("Lcom/neonyne/lasthavenlauncher/MainActivity;")
    assertFalse(ReleaseVerificationChecks.apkContainsGooglePlayServicesClasses(apk))
  }

  private fun createApk(descriptor: String): File {
    val apk = temporaryFolder.newFile("test.apk")
    ZipOutputStream(FileOutputStream(apk)).use { zip ->
      zip.putNextEntry(ZipEntry("classes.dex"))
      zip.write(createDex(descriptor))
      zip.closeEntry()
    }
    return apk
  }

  private fun createDex(descriptor: String): ByteArray {
    val descriptorBytes = descriptor.toByteArray(Charsets.UTF_8)
    val stringDataOffset = 156
    val dex = ByteArray(stringDataOffset + descriptorBytes.size + 2)

    fun writeUInt(offset: Int, value: Int) {
      repeat(4) { index -> dex[offset + index] = (value ushr (index * 8)).toByte() }
    }

    writeUInt(56, 1)
    writeUInt(60, 112)
    writeUInt(64, 1)
    writeUInt(68, 120)
    writeUInt(96, 1)
    writeUInt(100, 124)
    writeUInt(112, stringDataOffset)
    writeUInt(120, 0)
    writeUInt(124, 0)

    dex[stringDataOffset] = descriptorBytes.size.toByte()
    System.arraycopy(descriptorBytes, 0, dex, stringDataOffset + 1, descriptorBytes.size)
    dex[stringDataOffset + descriptorBytes.size + 1] = 0
    return dex
  }
}

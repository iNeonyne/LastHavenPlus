package com.neonyne.build

import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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

  @Test
  fun rejectsWhenNoReleaseApkExists() {
    val error =
      assertThrows(IllegalStateException::class.java) {
        ReleaseVerificationChecks.verifyReleaseApks(emptyList())
      }
    assertTrue(error.message!!.contains("Release APK was not found"))
  }

  @Test
  fun verifiesEveryAvailableReleaseApk() {
    val validUnsignedApk =
      createJniApk(
        listOf(
          "lib/arm64-v8a/libmozglue.so" to ZipEntry.DEFLATED,
          "lib/arm64-v8a/libxul.so" to ZipEntry.DEFLATED,
        ),
      )
    val invalidSignedApk =
      createJniApk(
        listOf(
          "lib/arm64-v8a/libmozglue.so" to ZipEntry.DEFLATED,
          "lib/arm64-v8a/libxul.so" to ZipEntry.STORED,
        ),
      )

    val error =
      assertThrows(IllegalStateException::class.java) {
        ReleaseVerificationChecks.verifyReleaseApks(listOf(validUnsignedApk, invalidSignedApk))
      }
    assertTrue(error.message!!.contains("lib/arm64-v8a/libxul.so"))
  }

  @Test
  fun acceptsDeflateCompressedArm64GeckoViewJniLibs() {
    val apk =
      createJniApk(
        listOf(
          "lib/arm64-v8a/libmozglue.so" to ZipEntry.DEFLATED,
          "lib/arm64-v8a/libxul.so" to ZipEntry.DEFLATED,
        ),
      )
    ReleaseVerificationChecks.verifyLegacyArm64JniPackaging(apk)
  }

  @Test
  fun rejectsUncompressedStoredJniLibsInReleaseApk() {
    val apk =
      createJniApk(
        listOf(
          "lib/arm64-v8a/libmozglue.so" to ZipEntry.DEFLATED,
          "lib/arm64-v8a/libxul.so" to ZipEntry.STORED,
        ),
      )
    val error =
      assertThrows(IllegalStateException::class.java) {
        ReleaseVerificationChecks.verifyLegacyArm64JniPackaging(apk)
      }
    assertTrue(error.message!!.contains("lib/arm64-v8a/libxul.so"))
  }

  @Test
  fun rejectsNonArm64OrMissingGeckoViewJniLibs() {
    val wrongAbiApk =
      createJniApk(
        listOf(
          "lib/arm64-v8a/libmozglue.so" to ZipEntry.DEFLATED,
          "lib/arm64-v8a/libxul.so" to ZipEntry.DEFLATED,
          "lib/x86_64/libmozglue.so" to ZipEntry.DEFLATED,
        ),
      )
    assertThrows(IllegalStateException::class.java) {
      ReleaseVerificationChecks.verifyLegacyArm64JniPackaging(wrongAbiApk)
    }

    val missingXulApk =
      createJniApk(
        listOf(
          "lib/arm64-v8a/libmozglue.so" to ZipEntry.DEFLATED,
        ),
      )
    assertThrows(IllegalStateException::class.java) {
      ReleaseVerificationChecks.verifyLegacyArm64JniPackaging(missingXulApk)
    }
  }

  private fun createJniApk(entries: List<Pair<String, Int>>): File {
    val apk = temporaryFolder.newFile("jni-${System.nanoTime()}.apk")
    val payload = ByteArray(64) { index -> index.toByte() }
    ZipOutputStream(FileOutputStream(apk)).use { zip ->
      for ((name, method) in entries) {
        val entry =
          ZipEntry(name).apply {
            this.method = method
            if (method == ZipEntry.STORED) {
              size = payload.size.toLong()
              compressedSize = payload.size.toLong()
              crc = CRC32().apply { update(payload) }.value
            }
          }
        zip.putNextEntry(entry)
        zip.write(payload)
        zip.closeEntry()
      }
    }
    return apk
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

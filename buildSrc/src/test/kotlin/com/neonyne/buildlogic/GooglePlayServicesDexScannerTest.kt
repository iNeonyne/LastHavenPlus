package com.neonyne.buildlogic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GooglePlayServicesDexScannerTest {
  @Test
  fun detectsGooglePlayServicesClassDescriptors() {
    val dex = dexWithClassDescriptor("Lcom/google/android/gms/auth/api/signin/GoogleSignInAccount;")

    assertTrue(GooglePlayServicesDexScanner.containsGooglePlayServicesClass(dex))
  }

  @Test
  fun ignoresNonGooglePlayServicesClassDescriptors() {
    val dex = dexWithClassDescriptor("Landroidx/core/view/ViewCompat;")

    assertFalse(GooglePlayServicesDexScanner.containsGooglePlayServicesClass(dex))
  }

  @Test(expected = IllegalStateException::class)
  fun rejectsTruncatedDexTables() {
    GooglePlayServicesDexScanner.containsGooglePlayServicesClass(ByteArray(32))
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

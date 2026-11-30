package com.neonyne.build

import java.io.File
import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Verification-only task with no outputs")
abstract class VerifyNoGooglePlayServicesInApkTask : DefaultTask() {
  @get:InputFiles
  @get:Optional
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val unsignedApk: RegularFileProperty

  @get:InputFiles
  @get:Optional
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val signedApk: RegularFileProperty

  @TaskAction
  fun verifyApk() {
    val apks =
      listOfNotNull(unsignedApk.orNull?.asFile, signedApk.orNull?.asFile)
        .filter(File::isFile)
        .distinctBy(File::getAbsolutePath)

    ReleaseVerificationChecks.verifyReleaseApks(apks)
  }
}

/** Pure verification helpers shared by the task actions and unit tests. */
internal object ReleaseVerificationChecks {
  private val requiredGeckoViewNativeLibs =
    setOf("lib/arm64-v8a/libmozglue.so", "lib/arm64-v8a/libxul.so")

  fun forbiddenGooglePlayServices(coordinates: Iterable<String>): List<String> =
    coordinates.filter { it.substringBefore(':') == "com.google.android.gms" }.sorted()

  fun verifyReleaseApks(apks: List<File>) {
    check(apks.isNotEmpty()) {
      "Release APK was not found for Google Play services verification."
    }

    for (apk in apks) {
      check(!apkContainsGooglePlayServicesClasses(apk)) {
        "Google Play services class definitions were found in release APK: ${apk.name}."
      }
      verifyLegacyArm64JniPackaging(apk)
    }
  }

  fun verifyLegacyArm64JniPackaging(apk: File) {
    ZipFile(apk).use { archive ->
      val nativeEntries =
        archive
          .entries()
          .asSequence()
          .filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
          .toList()

      check(nativeEntries.isNotEmpty()) { "Release APK does not contain any JNI libraries." }

      val abis = nativeEntries.map { it.name.removePrefix("lib/").substringBefore('/') }.toSet()
      check(abis == setOf("arm64-v8a")) {
        "Release APK must package arm64-v8a JNI libraries only, found: ${abis.sorted()}."
      }

      val entryNames = nativeEntries.map { it.name }.toSet()
      val missingRequired = requiredGeckoViewNativeLibs - entryNames
      check(missingRequired.isEmpty()) {
        "Release APK is missing required GeckoView JNI libraries: ${missingRequired.sorted()}."
      }

      val uncompressed =
        nativeEntries.filter { it.method != java.util.zip.ZipEntry.DEFLATED }.map { it.name }
      check(uncompressed.isEmpty()) {
        "Release APK JNI libraries must use legacy Deflate compression: ${uncompressed.sorted()}."
      }
    }
  }

  fun apkContainsGooglePlayServicesClasses(apk: File): Boolean =
    ZipFile(apk).use { archive ->
      archive.entries().asSequence()
        .filter { it.name.matches(Regex("classes(\\d*)?\\.dex")) }
        .any { entry ->
          archive.getInputStream(entry).use { input ->
            dexContainsGooglePlayServicesClass(input.readBytes())
          }
        }
    }

  internal fun dexContainsGooglePlayServicesClass(dex: ByteArray): Boolean {
    fun readUInt(offset: Int): Int {
      check(offset >= 0 && offset + 4 <= dex.size) { "Invalid DEX table offset." }
      return (dex[offset].toInt() and 0xff) or
        ((dex[offset + 1].toInt() and 0xff) shl 8) or
        ((dex[offset + 2].toInt() and 0xff) shl 16) or
        ((dex[offset + 3].toInt() and 0xff) shl 24)
    }

    fun checkTable(offset: Int, size: Int, entrySize: Int) {
      check(offset >= 0 && size >= 0 && offset.toLong() + size.toLong() * entrySize <= dex.size) {
        "Invalid DEX table bounds."
      }
    }

    fun skipUleb128(start: Int): Int {
      var cursor = start
      var shift = 0
      while (true) {
        check(cursor >= 0 && cursor < dex.size) { "Invalid DEX string data." }
        val value = dex[cursor++].toInt() and 0xff
        if ((value and 0x80) == 0) return cursor
        shift += 7
        check(shift <= 28) { "Invalid DEX string length." }
      }
    }

    val stringIdsSize = readUInt(56)
    val stringIdsOffset = readUInt(60)
    val typeIdsSize = readUInt(64)
    val typeIdsOffset = readUInt(68)
    val classDefsSize = readUInt(96)
    val classDefsOffset = readUInt(100)

    checkTable(stringIdsOffset, stringIdsSize, 4)
    checkTable(typeIdsOffset, typeIdsSize, 4)
    checkTable(classDefsOffset, classDefsSize, 32)

    for (index in 0 until classDefsSize) {
      val classIndex = readUInt(classDefsOffset + index * 32)
      check(classIndex in 0 until typeIdsSize) { "Invalid DEX class type index." }

      val descriptorIndex = readUInt(typeIdsOffset + classIndex * 4)
      check(descriptorIndex in 0 until stringIdsSize) { "Invalid DEX descriptor index." }

      val stringOffset = readUInt(stringIdsOffset + descriptorIndex * 4)
      check(stringOffset >= 0) { "Invalid DEX string offset." }
      val cursor = skipUleb128(stringOffset)
      var end = cursor
      while (end < dex.size && dex[end].toInt() != 0) end++
      check(end < dex.size) { "Unterminated DEX string." }

      val descriptor = String(dex, cursor, end - cursor, Charsets.UTF_8)
      if (descriptor.startsWith("Lcom/google/android/gms/")) return true
    }

    return false
  }
}

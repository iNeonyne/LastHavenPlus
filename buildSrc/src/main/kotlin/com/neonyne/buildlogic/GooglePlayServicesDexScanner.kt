package com.neonyne.buildlogic

internal object GooglePlayServicesDexScanner {
  private const val GOOGLE_PLAY_SERVICES_PREFIX = "Lcom/google/android/gms/"

  fun containsGooglePlayServicesClass(dex: ByteArray): Boolean {
    fun readUInt(offset: Int): Int {
      check(offset >= 0 && offset <= dex.size - 4) { "Invalid DEX table offset." }
      return (dex[offset].toInt() and 0xff) or
        ((dex[offset + 1].toInt() and 0xff) shl 8) or
        ((dex[offset + 2].toInt() and 0xff) shl 16) or
        ((dex[offset + 3].toInt() and 0xff) shl 24)
    }

    val stringIdsSize = readUInt(56)
    val stringIdsOffset = readUInt(60)
    val typeIdsSize = readUInt(64)
    val typeIdsOffset = readUInt(68)
    val classDefsSize = readUInt(96)
    val classDefsOffset = readUInt(100)

    for (index in 0 until classDefsSize) {
      val classDefOffset = classDefsOffset.toLong() + index.toLong() * 32L
      check(classDefOffset <= Int.MAX_VALUE) { "Invalid DEX class definition offset." }
      val classIndex = readUInt(classDefOffset.toInt())
      check(classIndex in 0 until typeIdsSize) { "Invalid DEX type index." }
      val descriptorIndex = readUInt(typeIdsOffset + classIndex * 4)
      check(descriptorIndex in 0 until stringIdsSize) { "Invalid DEX string index." }
      var cursor = readUInt(stringIdsOffset + descriptorIndex * 4)
      cursor = skipUleb128(dex, cursor)
      val start = cursor
      while (cursor < dex.size && dex[cursor].toInt() != 0) cursor++
      check(cursor < dex.size) { "Unterminated DEX string data." }
      val descriptor = String(dex, start, cursor - start, Charsets.UTF_8)
      if (descriptor.startsWith(GOOGLE_PLAY_SERVICES_PREFIX)) return true
    }
    return false
  }

  private fun skipUleb128(dex: ByteArray, offset: Int): Int {
    var cursor = offset
    repeat(5) {
      check(cursor < dex.size) { "Invalid DEX string length." }
      val value = dex[cursor].toInt() and 0xff
      cursor++
      if (value and 0x80 == 0) return cursor
    }
    error("Invalid DEX string length.")
  }
}

package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin AIFF / AIFC (IFF FORM) metadata reader & writer using the standard `ID3 ` chunk.
 */
object AiffTagCodec {

  fun read(fileBytes: ByteArray, extractArt: Boolean = true): AudioTagData? {
    if (fileBytes.size < 12) return null
    val form = String(fileBytes, 0, 4, StandardCharsets.ISO_8859_1)
    val type = String(fileBytes, 8, 4, StandardCharsets.ISO_8859_1)
    if (form != "FORM" || (type != "AIFF" && type != "AIFC")) return null

    var offset = 12
    while (offset + 8 <= fileBytes.size) {
      val chunkId = String(fileBytes, offset, 4, StandardCharsets.ISO_8859_1)
      val chunkSize = readIntBE(fileBytes, offset + 4).toLong() and 0xFFFFFFFFL
      val dataStart = offset + 8
      val dataEnd = (dataStart + chunkSize).coerceAtMost(fileBytes.size.toLong()).toInt()
      if (chunkId.equals("ID3 ", ignoreCase = true) && dataEnd > dataStart) {
        return Id3TagCodec.readFromByteArray(
          fileBytes.copyOfRange(dataStart, dataEnd),
          extractArt = extractArt,
        )?.copy(tagFormat = "AIFF ID3v2")
      }
      val next = dataStart + chunkSize + (chunkSize and 1L)
      if (next <= offset || next > fileBytes.size) break
      offset = next.toInt()
    }
    return AudioTagData(tagFormat = "AIFF")
  }

  fun write(fileBytes: ByteArray, tags: AudioTagData): ByteArray {
    if (fileBytes.size < 12) throw IllegalArgumentException("Invalid AIFF file")
    val form = String(fileBytes, 0, 4, StandardCharsets.ISO_8859_1)
    val type = String(fileBytes, 8, 4, StandardCharsets.ISO_8859_1)
    if (form != "FORM" || (type != "AIFF" && type != "AIFC")) {
      throw IllegalArgumentException("Not a FORM AIFF/AIFC container")
    }

    val bodyOut = ByteArrayOutputStream(fileBytes.size + 4096)
    bodyOut.write(type.toByteArray(StandardCharsets.ISO_8859_1))

    var offset = 12
    while (offset + 8 <= fileBytes.size) {
      val chunkId = String(fileBytes, offset, 4, StandardCharsets.ISO_8859_1)
      val chunkSize = readIntBE(fileBytes, offset + 4).toLong() and 0xFFFFFFFFL
      val dataStart = offset + 8
      val dataEnd = (dataStart + chunkSize).coerceAtMost(fileBytes.size.toLong()).toInt()

      if (!chunkId.equals("ID3 ", ignoreCase = true)) {
        val idBytes = chunkId.toByteArray(StandardCharsets.ISO_8859_1)
        val payloadLen = (dataEnd - dataStart).coerceAtLeast(0)
        bodyOut.write(idBytes, 0, 4)
        bodyOut.write(intToBytesBE(payloadLen))
        bodyOut.write(fileBytes, dataStart, payloadLen)
        if ((payloadLen and 1) != 0) bodyOut.write(0)
      }
      val next = dataStart + chunkSize + (chunkSize and 1L)
      if (next <= offset || next > fileBytes.size) break
      offset = next.toInt()
    }

    val id3Bytes = Id3TagCodec.buildId3v23TagBytes(tags, paddingBytes = 64)
    bodyOut.write("ID3 ".toByteArray(StandardCharsets.ISO_8859_1))
    bodyOut.write(intToBytesBE(id3Bytes.size))
    bodyOut.write(id3Bytes)
    if ((id3Bytes.size and 1) != 0) bodyOut.write(0)

    val bodyBytes = bodyOut.toByteArray()
    val result = ByteArrayOutputStream(8 + bodyBytes.size)
    result.write("FORM".toByteArray(StandardCharsets.ISO_8859_1))
    result.write(intToBytesBE(bodyBytes.size))
    result.write(bodyBytes)
    return result.toByteArray()
  }

  private fun readIntBE(bytes: ByteArray, offset: Int): Int =
    ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int

  private fun intToBytesBE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
}

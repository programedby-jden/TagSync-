package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin WAV (RIFF/WAVE) metadata reader & writer.
 * Reads and writes BOTH standard RIFF `LIST INFO` chunks AND an embedded `id3 ` (ID3v2.3)
 * chunk so full Unicode tags, album artist, disc#, ISRC, MusicBrainz IDs, and cover art
 * work across desktop, DAW, and mobile players.
 */
object WavTagCodec {

  fun read(fileBytes: ByteArray, extractArt: Boolean = true): AudioTagData? {
    if (fileBytes.size < 12) return null
    val riff = String(fileBytes, 0, 4, StandardCharsets.ISO_8859_1)
    val wave = String(fileBytes, 8, 4, StandardCharsets.ISO_8859_1)
    if ((riff != "RIFF" && riff != "RF64") || wave != "WAVE") return null

    var id3Tags: AudioTagData? = null
    val infoMap = mutableMapOf<String, String>()

    var offset = 12
    while (offset + 8 <= fileBytes.size) {
      val chunkId = String(fileBytes, offset, 4, StandardCharsets.ISO_8859_1)
      val chunkSize = readIntLE(fileBytes, offset + 4).toLong() and 0xFFFFFFFFL
      val dataStart = offset + 8
      val dataEnd = (dataStart + chunkSize).coerceAtMost(fileBytes.size.toLong()).toInt()

      when {
        chunkId.equals("id3 ", ignoreCase = true) || chunkId == "ID3 " -> {
          if (dataEnd > dataStart) {
            id3Tags =
              Id3TagCodec.readFromByteArray(
                fileBytes.copyOfRange(dataStart, dataEnd),
                extractArt = extractArt,
              )
          }
        }
        chunkId == "LIST" && dataEnd - dataStart >= 4 -> {
          val listType = String(fileBytes, dataStart, 4, StandardCharsets.ISO_8859_1)
          if (listType == "INFO") {
            parseInfoSubchunks(fileBytes, dataStart + 4, dataEnd, infoMap)
          }
        }
      }

      val paddedSize = chunkSize + (chunkSize and 1L)
      val next = dataStart + paddedSize
      if (next <= offset || next > fileBytes.size) break
      offset = next.toInt()
    }

    val formatLabel =
      when {
        id3Tags != null && infoMap.isNotEmpty() -> "RIFF INFO + ID3v2"
        id3Tags != null -> "WAV ID3v2"
        infoMap.isNotEmpty() -> "RIFF INFO"
        else -> "WAV"
      }

    fun pick(id3Val: String?, infoKey: String): String =
      id3Val?.takeIf { it.isNotBlank() } ?: infoMap[infoKey].orEmpty().trim()

    return AudioTagData(
      title = pick(id3Tags?.title, "INAM"),
      artist = pick(id3Tags?.artist, "IART"),
      album = pick(id3Tags?.album, "IPRD"),
      albumArtist = id3Tags?.albumArtist.orEmpty(),
      year = pick(id3Tags?.year, "ICRD"),
      trackNumber = pick(id3Tags?.trackNumber, "ITRK"),
      totalTracks = id3Tags?.totalTracks.orEmpty(),
      discNumber = id3Tags?.discNumber.orEmpty(),
      totalDiscs = id3Tags?.totalDiscs.orEmpty(),
      genre = pick(id3Tags?.genre, "IGNR"),
      composer = pick(id3Tags?.composer, "IENG"),
      publisher = pick(id3Tags?.publisher, "ICOP"),
      isrc = id3Tags?.isrc.orEmpty(),
      comment = pick(id3Tags?.comment, "ICMT"),
      musicBrainzRecordingId = id3Tags?.musicBrainzRecordingId.orEmpty(),
      musicBrainzReleaseId = id3Tags?.musicBrainzReleaseId.orEmpty(),
      embeddedArtBytes = id3Tags?.embeddedArtBytes,
      embeddedArtMimeType = id3Tags?.embeddedArtMimeType,
      hasEmbeddedArt = id3Tags?.hasEmbeddedArt == true,
      tagFormat = formatLabel,
    )
  }

  fun write(fileBytes: ByteArray, tags: AudioTagData): ByteArray {
    if (fileBytes.size < 12) throw IllegalArgumentException("Invalid WAV file")
    val riff = String(fileBytes, 0, 4, StandardCharsets.ISO_8859_1)
    val wave = String(fileBytes, 8, 4, StandardCharsets.ISO_8859_1)
    if ((riff != "RIFF" && riff != "RF64") || wave != "WAVE") {
      throw IllegalArgumentException("Not a RIFF/WAVE container")
    }

    val bodyOut = ByteArrayOutputStream(fileBytes.size + 4096)
    bodyOut.write("WAVE".toByteArray(StandardCharsets.ISO_8859_1))

    // Copy all existing chunks except old `id3 ` and `LIST INFO`
    var offset = 12
    while (offset + 8 <= fileBytes.size) {
      val chunkId = String(fileBytes, offset, 4, StandardCharsets.ISO_8859_1)
      val chunkSize = readIntLE(fileBytes, offset + 4).toLong() and 0xFFFFFFFFL
      val dataStart = offset + 8
      val dataEnd = (dataStart + chunkSize).coerceAtMost(fileBytes.size.toLong()).toInt()

      val isOldId3 = chunkId.equals("id3 ", ignoreCase = true)
      val isOldInfo =
        chunkId == "LIST" &&
          dataEnd - dataStart >= 4 &&
          String(fileBytes, dataStart, 4, StandardCharsets.ISO_8859_1) == "INFO"

      if (!isOldId3 && !isOldInfo) {
        val rawDataLen = (dataEnd - dataStart).coerceAtLeast(0)
        writeChunk(bodyOut, chunkId, fileBytes.copyOfRange(dataStart, dataStart + rawDataLen))
      }

      val paddedSize = chunkSize + (chunkSize and 1L)
      val next = dataStart + paddedSize
      if (next <= offset || next > fileBytes.size) break
      offset = next.toInt()
    }

    // Append updated LIST INFO chunk
    val infoPayload = buildInfoListChunk(tags)
    if (infoPayload.size > 4) {
      writeChunk(bodyOut, "LIST", infoPayload)
    }

    // Append updated ID3v2.3 chunk (supports full UTF-16 Unicode, Persian text, cover art, ISRC, MBID)
    val id3Bytes = Id3TagCodec.buildId3v23TagBytes(tags, paddingBytes = 64)
    writeChunk(bodyOut, "id3 ", id3Bytes)

    val bodyBytes = bodyOut.toByteArray()
    val result = ByteArrayOutputStream(8 + bodyBytes.size)
    result.write(riff.toByteArray(StandardCharsets.ISO_8859_1))
    result.write(intToBytesLE(bodyBytes.size))
    result.write(bodyBytes)
    return result.toByteArray()
  }

  private fun parseInfoSubchunks(
    bytes: ByteArray,
    start: Int,
    end: Int,
    out: MutableMap<String, String>,
  ) {
    var offset = start
    while (offset + 8 <= end) {
      val id = String(bytes, offset, 4, StandardCharsets.ISO_8859_1)
      val size = readIntLE(bytes, offset + 4).toLong() and 0xFFFFFFFFL
      val dataStart = offset + 8
      val dataEnd = (dataStart + size).coerceAtMost(end.toLong()).toInt()
      if (dataEnd > dataStart) {
        val value =
          String(bytes, dataStart, dataEnd - dataStart, StandardCharsets.UTF_8)
            .replace("\u0000", "")
            .trim()
        if (value.isNotBlank()) out[id] = value
      }
      val next = dataStart + size + (size and 1L)
      if (next <= offset || next > end) break
      offset = next.toInt()
    }
  }

  private fun buildInfoListChunk(tags: AudioTagData): ByteArray {
    val out = ByteArrayOutputStream()
    out.write("INFO".toByteArray(StandardCharsets.ISO_8859_1))
    fun add(id: String, value: String) {
      val trimmed = value.trim()
      if (trimmed.isNotBlank()) {
        val raw = (trimmed + "\u0000").toByteArray(StandardCharsets.UTF_8)
        writeChunk(out, id, raw)
      }
    }
    add("INAM", tags.title)
    add("IART", tags.artist)
    add("IPRD", tags.album)
    add("ICRD", tags.year)
    add("IGNR", tags.genre)
    add("ITRK", tags.trackNumber)
    add("IENG", tags.composer)
    add("ICOP", tags.publisher)
    add("ICMT", tags.comment)
    return out.toByteArray()
  }

  private fun writeChunk(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
    val idBytes = id.toByteArray(StandardCharsets.ISO_8859_1)
    out.write(idBytes, 0, minOf(4, idBytes.size))
    out.write(intToBytesLE(payload.size))
    out.write(payload)
    if ((payload.size and 1) != 0) out.write(0) // RIFF even-byte padding
  }

  private fun readIntLE(bytes: ByteArray, offset: Int): Int =
    ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int

  private fun intToBytesLE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
}

package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin codec handling:
 * - **ID3v1 / ID3v1.1** trailer reading (last 128 bytes)
 * - **APEv2** tag reading & writing (APE, WavPack, Musepack, Tak, and generic fallback containers)
 * - **DSF (DSD)** ID3v2 pointer-chunk reading & writing
 */
object ApeAndGenericTagCodec {

  private val APE_PREAMBLE = "APETAGEX".toByteArray(StandardCharsets.ISO_8859_1)
  private const val APE_FOOTER_SIZE = 32
  private const val APE_VERSION = 2000

  fun readId3v1Trailer(fileBytes: ByteArray): AudioTagData? {
    if (fileBytes.size < 128) return null
    val start = fileBytes.size - 128
    if (fileBytes[start] != 'T'.code.toByte() ||
      fileBytes[start + 1] != 'A'.code.toByte() ||
      fileBytes[start + 2] != 'G'.code.toByte()
    ) {
      return null
    }
    fun slice(off: Int, len: Int) =
      String(fileBytes, start + off, len, StandardCharsets.ISO_8859_1)
        .replace("\u0000", "")
        .trim()

    val hasTrack = fileBytes[start + 125].toInt() == 0 && fileBytes[start + 126].toInt() != 0
    val trackNum = if (hasTrack) (fileBytes[start + 126].toInt() and 0xFF).toString() else ""
    val comment = if (hasTrack) slice(97, 28) else slice(97, 30)
    val genreId = fileBytes[start + 127].toInt() and 0xFF
    val genre = Id3TagCodec.genreNameForId(genreId)

    return AudioTagData(
      title = slice(3, 30),
      artist = slice(33, 30),
      album = slice(63, 30),
      year = slice(93, 4),
      trackNumber = trackNum,
      genre = genre,
      comment = comment,
      tagFormat = if (hasTrack) "ID3v1.1" else "ID3v1",
    )
  }

  fun readApeV2(fileBytes: ByteArray, extractArt: Boolean = true): AudioTagData? {
    val footerOffset = locateApeFooter(fileBytes) ?: return null
    val buf = ByteBuffer.wrap(fileBytes, footerOffset + 8, 24).order(ByteOrder.LITTLE_ENDIAN)
    val version = buf.int
    val tagSize = buf.int // includes footer, excludes header
    val itemCount = buf.int
    if (version < 1000 || tagSize <= APE_FOOTER_SIZE || itemCount <= 0) return null

    val itemsStart = footerOffset + APE_FOOTER_SIZE - tagSize
    if (itemsStart < 0 || itemsStart >= footerOffset) return null

    val map = mutableMapOf<String, String>()
    var artBytes: ByteArray? = null
    var artMime: String? = null
    var hasArt = false

    var pos = itemsStart
    for (i in 0 until itemCount) {
      if (pos + 8 > footerOffset) break
      val valLen = ByteBuffer.wrap(fileBytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
      val flags = ByteBuffer.wrap(fileBytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
      pos += 8
      val keyEnd = fileBytes.indexOfZero(pos, footerOffset)
      if (keyEnd < 0 || keyEnd + 1 + valLen > footerOffset) break
      val key = String(fileBytes, pos, keyEnd - pos, StandardCharsets.ISO_8859_1).uppercase()
      val valStart = keyEnd + 1
      val isBinary = ((flags ushr 1) and 0x03) == 1
      if (isBinary && key.contains("COVER ART")) {
        hasArt = true
        if (extractArt && artBytes == null) {
          val imgNameEnd = fileBytes.indexOfZero(valStart, valStart + valLen)
          val imgStart = if (imgNameEnd >= 0) imgNameEnd + 1 else valStart
          if (imgStart < valStart + valLen) {
            val fileName =
              if (imgNameEnd > valStart)
                String(fileBytes, valStart, imgNameEnd - valStart, StandardCharsets.ISO_8859_1)
              else ""
            artMime = if (fileName.endsWith(".png", true)) "image/png" else "image/jpeg"
            artBytes = fileBytes.copyOfRange(imgStart, valStart + valLen)
          }
        }
      } else {
        val value = String(fileBytes, valStart, valLen, StandardCharsets.UTF_8).trim()
        map[key] = value
      }
      pos = valStart + valLen
    }

    val trackPair = parseSlash(map["TRACK"].orEmpty())
    val discPair = parseSlash(map["DISC"].orEmpty())

    return AudioTagData(
      title = map["TITLE"].orEmpty(),
      artist = map["ARTIST"].orEmpty(),
      album = map["ALBUM"].orEmpty(),
      albumArtist = (map["ALBUM ARTIST"] ?: map["ALBUMARTIST"]).orEmpty(),
      year = (map["YEAR"] ?: map["DATE"]).orEmpty(),
      trackNumber = trackPair.first,
      totalTracks = trackPair.second,
      discNumber = discPair.first,
      totalDiscs = discPair.second,
      genre = map["GENRE"].orEmpty(),
      composer = map["COMPOSER"].orEmpty(),
      publisher = (map["LABEL"] ?: map["PUBLISHER"]).orEmpty(),
      isrc = map["ISRC"].orEmpty(),
      comment = map["COMMENT"].orEmpty(),
      musicBrainzRecordingId = map["MUSICBRAINZ_TRACKID"].orEmpty(),
      musicBrainzReleaseId = map["MUSICBRAINZ_ALBUMID"].orEmpty(),
      embeddedArtBytes = artBytes,
      embeddedArtMimeType = artMime,
      hasEmbeddedArt = hasArt,
      tagFormat = "APEv2",
    )
  }

  fun writeApeV2(fileBytes: ByteArray, tags: AudioTagData): ByteArray {
    // Strip existing APEv2 tag (header + items + footer) if present
    val audioEnd = computeAudioEndWithoutApe(fileBytes)
    val items = mutableListOf<Pair<String, ByteArray>>()
    val binaryItems = mutableListOf<Pair<String, ByteArray>>()

    fun addText(key: String, value: String) {
      if (value.isNotBlank()) items += key to value.trim().toByteArray(StandardCharsets.UTF_8)
    }
    addText("Title", tags.title)
    addText("Artist", tags.artist)
    addText("Album", tags.album)
    addText("Album Artist", tags.albumArtist)
    addText("Year", tags.year)
    if (tags.trackNumber.isNotBlank()) {
      val trk =
        if (tags.totalTracks.isNotBlank()) "${tags.trackNumber}/${tags.totalTracks}"
        else tags.trackNumber
      addText("Track", trk)
    }
    if (tags.discNumber.isNotBlank()) {
      val dsc =
        if (tags.totalDiscs.isNotBlank()) "${tags.discNumber}/${tags.totalDiscs}"
        else tags.discNumber
      addText("Disc", dsc)
    }
    addText("Genre", tags.genre)
    addText("Composer", tags.composer)
    addText("Label", tags.publisher)
    addText("ISRC", tags.isrc)
    addText("Comment", tags.comment)
    addText("MUSICBRAINZ_TRACKID", tags.musicBrainzRecordingId)
    addText("MUSICBRAINZ_ALBUMID", tags.musicBrainzReleaseId)

    val art = tags.embeddedArtBytes
    if (art != null && art.isNotEmpty()) {
      val ext = if (tags.embeddedArtMimeType?.contains("png", true) == true) "png" else "jpg"
      val picPayload = ByteArrayOutputStream().apply {
        write("Cover Art (Front).$ext\u0000".toByteArray(StandardCharsets.ISO_8859_1))
        write(art)
      }.toByteArray()
      binaryItems += "Cover Art (Front)" to picPayload
    }

    val itemsOut = ByteArrayOutputStream()
    items.forEach { (k, v) ->
      itemsOut.write(intToBytesLE(v.size))
      itemsOut.write(intToBytesLE(0)) // UTF-8 text item
      itemsOut.write(k.toByteArray(StandardCharsets.ISO_8859_1))
      itemsOut.write(0)
      itemsOut.write(v)
    }
    binaryItems.forEach { (k, v) ->
      itemsOut.write(intToBytesLE(v.size))
      itemsOut.write(intToBytesLE(2)) // Binary item (bit 1 set)
      itemsOut.write(k.toByteArray(StandardCharsets.ISO_8859_1))
      itemsOut.write(0)
      itemsOut.write(v)
    }

    val itemsBytes = itemsOut.toByteArray()
    val totalItemsCount = items.size + binaryItems.size
    val tagSizeWithFooter = itemsBytes.size + APE_FOOTER_SIZE

    val header = buildApeHeaderFooter(tagSizeWithFooter, totalItemsCount, isHeader = true)
    val footer = buildApeHeaderFooter(tagSizeWithFooter, totalItemsCount, isHeader = false)

    val out = ByteArrayOutputStream(audioEnd + header.size + itemsBytes.size + footer.size)
    out.write(fileBytes, 0, audioEnd)
    out.write(header)
    out.write(itemsBytes)
    out.write(footer)
    return out.toByteArray()
  }

  fun readDsf(fileBytes: ByteArray, extractArt: Boolean = true): AudioTagData? {
    if (fileBytes.size < 28) return null
    if (String(fileBytes, 0, 4, StandardCharsets.ISO_8859_1) != "DSD ") return null
    val metaPointer = ByteBuffer.wrap(fileBytes, 20, 8).order(ByteOrder.LITTLE_ENDIAN).long
    if (metaPointer <= 0 || metaPointer >= fileBytes.size) return AudioTagData(tagFormat = "DSF")
    return Id3TagCodec.readFromByteArray(
      fileBytes.copyOfRange(metaPointer.toInt(), fileBytes.size),
      extractArt = extractArt,
    )?.copy(tagFormat = "DSF ID3v2")
  }

  fun writeDsf(fileBytes: ByteArray, tags: AudioTagData): ByteArray {
    if (fileBytes.size < 28 || String(fileBytes, 0, 4, StandardCharsets.ISO_8859_1) != "DSD ") {
      throw IllegalArgumentException("Invalid DSF file")
    }
    val existingMetaPtr = ByteBuffer.wrap(fileBytes, 20, 8).order(ByteOrder.LITTLE_ENDIAN).long
    val audioEnd =
      if (existingMetaPtr in 28 until fileBytes.size.toLong()) existingMetaPtr.toInt()
      else fileBytes.size
    val id3Bytes = Id3TagCodec.buildId3v23TagBytes(tags, paddingBytes = 64)
    val newTotalSize = audioEnd.toLong() + id3Bytes.size.toLong()

    val out = fileBytes.copyOfRange(0, audioEnd)
    ByteBuffer.wrap(out, 12, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(newTotalSize)
    ByteBuffer.wrap(out, 20, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(audioEnd.toLong())

    val result = ByteArrayOutputStream(newTotalSize.toInt())
    result.write(out)
    result.write(id3Bytes)
    return result.toByteArray()
  }

  private fun locateApeFooter(bytes: ByteArray): Int? {
    val candidates = listOf(bytes.size - APE_FOOTER_SIZE, bytes.size - 128 - APE_FOOTER_SIZE)
    for (pos in candidates) {
      if (pos >= 0 && pos + APE_FOOTER_SIZE <= bytes.size && matchesPreamble(bytes, pos)) {
        return pos
      }
    }
    return null
  }

  private fun computeAudioEndWithoutApe(bytes: ByteArray): Int {
    val footerPos = locateApeFooter(bytes) ?: return bytes.size
    val buf = ByteBuffer.wrap(bytes, footerPos + 12, 4).order(ByteOrder.LITTLE_ENDIAN)
    val tagSize = buf.int
    val itemsStart = footerPos + APE_FOOTER_SIZE - tagSize
    if (itemsStart < 0) return bytes.size
    val hasHeader =
      itemsStart >= APE_FOOTER_SIZE && matchesPreamble(bytes, itemsStart - APE_FOOTER_SIZE)
    return if (hasHeader) itemsStart - APE_FOOTER_SIZE else itemsStart
  }

  private fun matchesPreamble(bytes: ByteArray, offset: Int): Boolean {
    for (i in APE_PREAMBLE.indices) {
      if (bytes[offset + i] != APE_PREAMBLE[i]) return false
    }
    return true
  }

  private fun buildApeHeaderFooter(tagSizeWithFooter: Int, itemCount: Int, isHeader: Boolean): ByteArray {
    val flags = if (isHeader) (1 shl 31) or (1 shl 29) else (1 shl 31)
    val buf = ByteBuffer.allocate(APE_FOOTER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
    buf.put(APE_PREAMBLE)
    buf.putInt(APE_VERSION)
    buf.putInt(tagSizeWithFooter)
    buf.putInt(itemCount)
    buf.putInt(flags)
    buf.putLong(0L)
    return buf.array()
  }

  private fun ByteArray.indexOfZero(start: Int, end: Int): Int {
    for (i in start until minOf(end, size)) {
      if (this[i].toInt() == 0) return i
    }
    return -1
  }

  private fun parseSlash(value: String): Pair<String, String> {
    val parts = value.split('/')
    return (parts.getOrNull(0)?.trim().orEmpty()) to (parts.getOrNull(1)?.trim().orEmpty())
  }

  private fun intToBytesLE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
}

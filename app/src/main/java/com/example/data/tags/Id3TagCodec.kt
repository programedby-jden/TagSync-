package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin ID3v2.2 / ID3v2.3 / ID3v2.4 reader and ID3v2.3 writer.
 * Reads header-only tag bytes without buffering the entire audio payload into memory.
 */
object Id3TagCodec {

  private val ID3_V1_GENRES =
    arrayOf(
      "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
      "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock",
      "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack",
      "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
      "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
      "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
      "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
      "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
      "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret",
      "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal",
      "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
      "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebop", "Latin",
      "Revival", "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock", "Progressive Rock",
      "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus", "Easy Listening",
      "Acoustic", "Humour", "Speech", "Chanson", "Opera", "Chamber Music", "Sonata",
      "Symphony", "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam", "Club",
      "Tango", "Samba", "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul", "Freestyle",
      "Duet", "Punk Rock", "Drum Solo", "A capella", "Euro-House", "Dance Hall", "Goa",
      "Drum & Bass", "Club-House", "Hardcore", "Terror", "Indie", "BritPop", "Negerpunk",
      "Polsk Punk", "Beat", "Christian Gangsta Rap", "Heavy Metal", "Black Metal",
      "Crossover", "Contemporary Christian", "Christian Rock", "Merengue", "Salsa",
      "Thrash Metal", "Anime", "JPop", "Synthpop",
    )

  fun read(inputStream: InputStream, extractArt: Boolean = true): AudioTagData? {
    val header = ByteArray(10)
    val headerRead = readFully(inputStream, header)
    if (headerRead < 10) return null
    if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
      return null
    }

    val majorVersion = header[3].toInt() and 0xFF
    val flags = header[5].toInt() and 0xFF
    val tagSize = decodeSynchsafe(header, 6)
    if (tagSize <= 0 || tagSize > 32 * 1024 * 1024) return null

    val tagBytes = ByteArray(tagSize)
    val bodyRead = readFully(inputStream, tagBytes)
    if (bodyRead <= 0) return null

    var offset = 0
    // Skip extended header if present in v2.3 / v2.4
    if ((flags and 0x40) != 0 && bodyRead >= 4) {
      val extSize =
        if (majorVersion >= 4) decodeSynchsafe(tagBytes, 0)
        else ByteBuffer.wrap(tagBytes, 0, 4).int + 4
      if (extSize in 4..bodyRead) {
        offset = extSize
      }
    }

    var title = ""
    var artist = ""
    var album = ""
    var albumArtist = ""
    var year = ""
    var trackNumber = ""
    var totalTracks = ""
    var discNumber = ""
    var totalDiscs = ""
    var genre = ""
    var composer = ""
    var publisher = ""
    var isrc = ""
    var comment = ""
    var mbRecordingId = ""
    var mbReleaseId = ""
    var artBytes: ByteArray? = null
    var artMime: String? = null
    var hasArt = false

    while (offset < bodyRead) {
      if (tagBytes[offset].toInt() == 0) break // Padding reached

      if (majorVersion == 2) {
        if (offset + 6 > bodyRead) break
        val frameId = String(tagBytes, offset, 3, StandardCharsets.ISO_8859_1)
        val frameSize =
          ((tagBytes[offset + 3].toInt() and 0xFF) shl 16) or
            ((tagBytes[offset + 4].toInt() and 0xFF) shl 8) or
            (tagBytes[offset + 5].toInt() and 0xFF)
        offset += 6
        if (frameSize <= 0 || offset + frameSize > bodyRead) break
        val payload = tagBytes.copyOfRange(offset, offset + frameSize)
        offset += frameSize

        when (frameId) {
          "TT2" -> title = decodeTextFrame(payload)
          "TP1" -> artist = decodeTextFrame(payload)
          "TAL" -> album = decodeTextFrame(payload)
          "TP2" -> albumArtist = decodeTextFrame(payload)
          "TYE" -> year = decodeTextFrame(payload)
          "TCM" -> composer = decodeTextFrame(payload)
          "TCO" -> genre = normalizeGenre(decodeTextFrame(payload))
          "TRK" -> {
            val parts = parseSlashPair(decodeTextFrame(payload))
            trackNumber = parts.first
            totalTracks = parts.second
          }
          "TPA" -> {
            val parts = parseSlashPair(decodeTextFrame(payload))
            discNumber = parts.first
            totalDiscs = parts.second
          }
          "PIC" -> {
            hasArt = true
            if (extractArt && artBytes == null) {
              parsePicV2(payload)?.let { (mime, bytes) ->
                artMime = mime
                artBytes = bytes
              }
            }
          }
        }
      } else {
        if (offset + 10 > bodyRead) break
        val frameId = String(tagBytes, offset, 4, StandardCharsets.ISO_8859_1)
        if (!frameId.all { it.isLetterOrDigit() }) break

        val frameSize =
          if (majorVersion >= 4) decodeSynchsafe(tagBytes, offset + 4)
          else ByteBuffer.wrap(tagBytes, offset + 4, 4).int
        val frameFlags =
          ((tagBytes[offset + 8].toInt() and 0xFF) shl 8) or (tagBytes[offset + 9].toInt() and 0xFF)
        offset += 10
        if (frameSize <= 0 || offset + frameSize > bodyRead) break

        val rawPayload = tagBytes.copyOfRange(offset, offset + frameSize)
        offset += frameSize

        val payload =
          if (majorVersion >= 4 && (frameFlags and 0x0002) != 0) {
            removeUnsynchronization(rawPayload)
          } else {
            rawPayload
          }

        when (frameId) {
          "TIT2" -> title = decodeTextFrame(payload)
          "TPE1" -> artist = decodeTextFrame(payload)
          "TALB" -> album = decodeTextFrame(payload)
          "TPE2" -> albumArtist = decodeTextFrame(payload)
          "TYER" -> if (year.isBlank()) year = decodeTextFrame(payload).take(4)
          "TDRC" -> {
            val raw = decodeTextFrame(payload)
            if (raw.isNotBlank()) year = raw
          }
          "TCON" -> genre = normalizeGenre(decodeTextFrame(payload))
          "TCOM" -> composer = decodeTextFrame(payload)
          "TPUB" -> publisher = decodeTextFrame(payload)
          "TSRC" -> isrc = decodeTextFrame(payload)
          "TRCK" -> {
            val parts = parseSlashPair(decodeTextFrame(payload))
            trackNumber = parts.first
            totalTracks = parts.second
          }
          "TPOS" -> {
            val parts = parseSlashPair(decodeTextFrame(payload))
            discNumber = parts.first
            totalDiscs = parts.second
          }
          "COMM" -> {
            val decoded = decodeCommentFrame(payload)
            if (decoded.isNotBlank() && comment.isBlank()) comment = decoded
          }
          "TXXX" -> {
            val (desc, value) = decodeUserTextFrame(payload)
            when {
              desc.equals("MusicBrainz Track Id", ignoreCase = true) ||
                desc.equals("MusicBrainz Recording Id", ignoreCase = true) -> mbRecordingId = value
              desc.equals("MusicBrainz Album Id", ignoreCase = true) ||
                desc.equals("MusicBrainz Release Id", ignoreCase = true) -> mbReleaseId = value
            }
          }
          "APIC" -> {
            hasArt = true
            if (extractArt && artBytes == null) {
              parseApic(payload)?.let { (mime, bytes) ->
                artMime = mime
                artBytes = bytes
              }
            }
          }
        }
      }
    }

    return AudioTagData(
      title = title.trim(),
      artist = artist.trim(),
      album = album.trim(),
      albumArtist = albumArtist.trim(),
      year = year.trim(),
      trackNumber = trackNumber.trim(),
      totalTracks = totalTracks.trim(),
      discNumber = discNumber.trim(),
      totalDiscs = totalDiscs.trim(),
      genre = genre.trim(),
      composer = composer.trim(),
      publisher = publisher.trim(),
      isrc = isrc.trim(),
      comment = comment.trim(),
      musicBrainzRecordingId = mbRecordingId.trim(),
      musicBrainzReleaseId = mbReleaseId.trim(),
      embeddedArtBytes = artBytes,
      embeddedArtMimeType = artMime,
      hasEmbeddedArt = hasArt,
      tagFormat = "ID3v2.$majorVersion",
    )
  }

  fun genreNameForId(id: Int): String =
    if (id in ID3_V1_GENRES.indices) ID3_V1_GENRES[id] else ""

  fun readFromByteArray(bytes: ByteArray, extractArt: Boolean = true): AudioTagData? =
    read(bytes.inputStream(), extractArt = extractArt)

  /**
   * Builds a complete ID3v2.3 tag block (10-byte header + all frames + optional padding).
   */
  fun buildId3v23TagBytes(tags: AudioTagData, paddingBytes: Int = 512): ByteArray {
    val framesOut = ByteArrayOutputStream()
    if (tags.title.isNotBlank()) framesOut.write(encodeTextFrame("TIT2", tags.title))
    if (tags.artist.isNotBlank()) framesOut.write(encodeTextFrame("TPE1", tags.artist))
    if (tags.album.isNotBlank()) framesOut.write(encodeTextFrame("TALB", tags.album))
    if (tags.albumArtist.isNotBlank()) framesOut.write(encodeTextFrame("TPE2", tags.albumArtist))

    val trackSpec = formatSlashPair(tags.trackNumber, tags.totalTracks)
    if (trackSpec.isNotBlank()) framesOut.write(encodeTextFrame("TRCK", trackSpec))

    val discSpec = formatSlashPair(tags.discNumber, tags.totalDiscs)
    if (discSpec.isNotBlank()) framesOut.write(encodeTextFrame("TPOS", discSpec))

    val yearFour = tags.year.take(4)
    if (yearFour.isNotBlank()) framesOut.write(encodeTextFrame("TYER", yearFour))
    if (tags.year.length >= 10 && tags.year[4] == '-' && tags.year[7] == '-') {
      val dayMonth = "${tags.year.substring(8, 10)}${tags.year.substring(5, 7)}"
      framesOut.write(encodeTextFrame("TDAT", dayMonth))
    }

    if (tags.genre.isNotBlank()) framesOut.write(encodeTextFrame("TCON", tags.genre))
    if (tags.composer.isNotBlank()) framesOut.write(encodeTextFrame("TCOM", tags.composer))
    if (tags.publisher.isNotBlank()) framesOut.write(encodeTextFrame("TPUB", tags.publisher))
    if (tags.isrc.isNotBlank()) framesOut.write(encodeTextFrame("TSRC", tags.isrc))
    if (tags.comment.isNotBlank()) framesOut.write(encodeCommentFrame("COMM", tags.comment))
    if (tags.musicBrainzRecordingId.isNotBlank()) {
      framesOut.write(encodeUserTextFrame("MusicBrainz Track Id", tags.musicBrainzRecordingId))
    }
    if (tags.musicBrainzReleaseId.isNotBlank()) {
      framesOut.write(encodeUserTextFrame("MusicBrainz Album Id", tags.musicBrainzReleaseId))
    }

    val artBytes = tags.embeddedArtBytes
    if (artBytes != null && artBytes.isNotEmpty()) {
      val mime = tags.embeddedArtMimeType?.ifBlank { "image/jpeg" } ?: "image/jpeg"
      framesOut.write(encodeApicFrame(mime, artBytes))
    }

    if (paddingBytes > 0) {
      framesOut.write(ByteArray(paddingBytes))
    }

    val framesBytes = framesOut.toByteArray()
    val newHeader = ByteArray(10)
    newHeader[0] = 'I'.code.toByte()
    newHeader[1] = 'D'.code.toByte()
    newHeader[2] = '3'.code.toByte()
    newHeader[3] = 3 // ID3v2.3
    newHeader[4] = 0
    newHeader[5] = 0
    encodeSynchsafe(framesBytes.size, newHeader, 6)

    val out = ByteArrayOutputStream(10 + framesBytes.size)
    out.write(newHeader)
    out.write(framesBytes)
    return out.toByteArray()
  }

  /**
   * Writes an updated ID3v2.3 header + all tag frames + copies audio stream from [sourceStream]
   * into [destStream] safely.
   */
  fun writeMp3WithId3v23(
    sourceStream: InputStream,
    destStream: OutputStream,
    tags: AudioTagData,
  ) {
    val header = ByteArray(10)
    val readCount = readFully(sourceStream, header)
    var existingTagBytesToSkip = 0L

    val hasExistingId3 =
      readCount == 10 &&
        header[0] == 'I'.code.toByte() &&
        header[1] == 'D'.code.toByte() &&
        header[2] == '3'.code.toByte()

    if (hasExistingId3) {
      val existingSize = decodeSynchsafe(header, 6)
      if (existingSize > 0) {
        existingTagBytesToSkip = existingSize.toLong()
      }
    }

    destStream.write(buildId3v23TagBytes(tags, paddingBytes = 512))

    if (hasExistingId3) {
      skipExact(sourceStream, existingTagBytesToSkip)
    } else if (readCount > 0) {
      destStream.write(header, 0, readCount)
    }

    val buffer = ByteArray(32 * 1024)
    while (true) {
      val n = sourceStream.read(buffer)
      if (n <= 0) break
      destStream.write(buffer, 0, n)
    }
    destStream.flush()
  }

  private fun encodeTextFrame(frameId: String, text: String): ByteArray {
    // Encoding 0x01 = UTF-16 with BOM (UTF-16LE + FF FE) for broadest player compatibility
    val textBytes = text.toByteArray(Charset.forName("UTF-16LE"))
    val payloadSize = 1 + 2 + textBytes.size
    val out = ByteArrayOutputStream(10 + payloadSize)
    out.write(frameId.toByteArray(StandardCharsets.ISO_8859_1))
    out.write(intToBytesBE(payloadSize))
    out.write(0)
    out.write(0)
    out.write(0x01)
    out.write(0xFF)
    out.write(0xFE)
    out.write(textBytes)
    return out.toByteArray()
  }

  private fun encodeCommentFrame(frameId: String, comment: String): ByteArray {
    val textBytes = comment.toByteArray(Charset.forName("UTF-16LE"))
    // encoding (1) + lang "eng" (3) + empty desc BOM+null (4) + BOM (2) + text
    val payloadSize = 1 + 3 + 4 + 2 + textBytes.size
    val out = ByteArrayOutputStream(10 + payloadSize)
    out.write(frameId.toByteArray(StandardCharsets.ISO_8859_1))
    out.write(intToBytesBE(payloadSize))
    out.write(0)
    out.write(0)
    out.write(0x01)
    out.write("eng".toByteArray(StandardCharsets.ISO_8859_1))
    out.write(0xFF)
    out.write(0xFE)
    out.write(0x00)
    out.write(0x00)
    out.write(0xFF)
    out.write(0xFE)
    out.write(textBytes)
    return out.toByteArray()
  }

  private fun encodeUserTextFrame(description: String, value: String): ByteArray {
    val descBytes = description.toByteArray(Charset.forName("UTF-16LE"))
    val valBytes = value.toByteArray(Charset.forName("UTF-16LE"))
    val payloadSize = 1 + 2 + descBytes.size + 2 + 2 + valBytes.size
    val out = ByteArrayOutputStream(10 + payloadSize)
    out.write("TXXX".toByteArray(StandardCharsets.ISO_8859_1))
    out.write(intToBytesBE(payloadSize))
    out.write(0)
    out.write(0)
    out.write(0x01)
    out.write(0xFF)
    out.write(0xFE)
    out.write(descBytes)
    out.write(0x00)
    out.write(0x00)
    out.write(0xFF)
    out.write(0xFE)
    out.write(valBytes)
    return out.toByteArray()
  }

  private fun encodeApicFrame(mimeType: String, imageBytes: ByteArray): ByteArray {
    val mimeBytes = mimeType.toByteArray(StandardCharsets.ISO_8859_1)
    // encoding (0x00 ISO-8859-1) + mime + \0 + pictureType (0x03 Front Cover) + empty desc (\0) + image
    val payloadSize = 1 + mimeBytes.size + 1 + 1 + 1 + imageBytes.size
    val out = ByteArrayOutputStream(10 + payloadSize)
    out.write("APIC".toByteArray(StandardCharsets.ISO_8859_1))
    out.write(intToBytesBE(payloadSize))
    out.write(0)
    out.write(0)
    out.write(0x00)
    out.write(mimeBytes)
    out.write(0x00)
    out.write(0x03)
    out.write(0x00)
    out.write(imageBytes)
    return out.toByteArray()
  }

  private fun decodeTextFrame(payload: ByteArray): String {
    if (payload.isEmpty()) return ""
    val encoding = payload[0].toInt() and 0xFF
    val textBytes = payload.copyOfRange(1, payload.size)
    return decodeEncodedBytes(encoding, textBytes).replace("\u0000", "").trim()
  }

  private fun decodeUserTextFrame(payload: ByteArray): Pair<String, String> {
    if (payload.size < 2) return "" to ""
    val encoding = payload[0].toInt() and 0xFF
    val isUtf16 = encoding == 1 || encoding == 2
    val sepIndex = findNullTerminator(payload, 1, isUtf16)
    val descBytes = payload.copyOfRange(1, sepIndex)
    val valStart = if (isUtf16) minOf(sepIndex + 2, payload.size) else minOf(sepIndex + 1, payload.size)
    val valBytes = payload.copyOfRange(valStart, payload.size)
    return decodeEncodedBytes(encoding, descBytes).replace("\u0000", "").trim() to
      decodeEncodedBytes(encoding, valBytes).replace("\u0000", "").trim()
  }

  private fun decodeCommentFrame(payload: ByteArray): String {
    if (payload.size < 5) return ""
    val encoding = payload[0].toInt() and 0xFF
    val isUtf16 = encoding == 1 || encoding == 2
    val sepIndex = findNullTerminator(payload, 4, isUtf16)
    val start = if (isUtf16) minOf(sepIndex + 2, payload.size) else minOf(sepIndex + 1, payload.size)
    if (start >= payload.size) return ""
    return decodeEncodedBytes(encoding, payload.copyOfRange(start, payload.size))
      .replace("\u0000", "")
      .trim()
  }

  private fun parseApic(payload: ByteArray): Pair<String, ByteArray>? {
    if (payload.size < 4) return null
    val encoding = payload[0].toInt() and 0xFF
    val mimeEnd = findNullTerminator(payload, 1, isUtf16 = false)
    val mime = String(payload, 1, mimeEnd - 1, StandardCharsets.ISO_8859_1).ifBlank { "image/jpeg" }
    val descStart = mimeEnd + 2 // skip \0 + pictureType
    if (descStart >= payload.size) return null
    val isUtf16 = encoding == 1 || encoding == 2
    val descEnd = findNullTerminator(payload, descStart, isUtf16)
    val imgStart = if (isUtf16) minOf(descEnd + 2, payload.size) else minOf(descEnd + 1, payload.size)
    if (imgStart >= payload.size) return null
    return mime to payload.copyOfRange(imgStart, payload.size)
  }

  private fun parsePicV2(payload: ByteArray): Pair<String, ByteArray>? {
    if (payload.size < 6) return null
    val encoding = payload[0].toInt() and 0xFF
    val fmt = String(payload, 1, 3, StandardCharsets.ISO_8859_1).uppercase()
    val mime = if (fmt == "PNG") "image/png" else "image/jpeg"
    val isUtf16 = encoding == 1 || encoding == 2
    val descEnd = findNullTerminator(payload, 5, isUtf16)
    val imgStart = if (isUtf16) minOf(descEnd + 2, payload.size) else minOf(descEnd + 1, payload.size)
    if (imgStart >= payload.size) return null
    return mime to payload.copyOfRange(imgStart, payload.size)
  }

  private fun decodeEncodedBytes(encoding: Int, bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    return when (encoding) {
      0 -> String(bytes, StandardCharsets.ISO_8859_1)
      1 -> String(bytes, StandardCharsets.UTF_16)
      2 -> String(bytes, StandardCharsets.UTF_16BE)
      3 -> String(bytes, StandardCharsets.UTF_8)
      else -> String(bytes, StandardCharsets.UTF_8)
    }
  }

  private fun findNullTerminator(bytes: ByteArray, start: Int, isUtf16: Boolean): Int {
    var i = start
    if (isUtf16) {
      while (i + 1 < bytes.size) {
        if (bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0) return i
        i += 2
      }
    } else {
      while (i < bytes.size) {
        if (bytes[i].toInt() == 0) return i
        i++
      }
    }
    return bytes.size
  }

  private fun normalizeGenre(raw: String): String {
    val trimmed = raw.trim()
    val parenRegex = Regex("""^\((\d+)\)(.*)$""")
    val match = parenRegex.matchEntire(trimmed)
    if (match != null) {
      val idx = match.groupValues[1].toIntOrNull()
      val suffix = match.groupValues[2].trim()
      if (suffix.isNotEmpty()) return suffix
      if (idx != null && idx in ID3_V1_GENRES.indices) return ID3_V1_GENRES[idx]
    }
    val numericOnly = trimmed.toIntOrNull()
    if (numericOnly != null && numericOnly in ID3_V1_GENRES.indices) {
      return ID3_V1_GENRES[numericOnly]
    }
    return trimmed
  }

  private fun parseSlashPair(value: String): Pair<String, String> {
    val parts = value.split('/')
    val first = parts.getOrNull(0)?.trim()?.trimStart('0')?.ifEmpty { "0" } ?: ""
    val second = parts.getOrNull(1)?.trim()?.trimStart('0')?.ifEmpty { "0" } ?: ""
    return (if (first == "0") "" else first) to (if (second == "0") "" else second)
  }

  private fun formatSlashPair(first: String, second: String): String {
    val a = first.trim()
    val b = second.trim()
    return when {
      a.isNotBlank() && b.isNotBlank() -> "$a/$b"
      a.isNotBlank() -> a
      else -> ""
    }
  }

  private fun decodeSynchsafe(bytes: ByteArray, offset: Int): Int {
    return ((bytes[offset].toInt() and 0x7F) shl 21) or
      ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
      ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
      (bytes[offset + 3].toInt() and 0x7F)
  }

  private fun encodeSynchsafe(value: Int, target: ByteArray, offset: Int) {
    target[offset] = ((value ushr 21) and 0x7F).toByte()
    target[offset + 1] = ((value ushr 14) and 0x7F).toByte()
    target[offset + 2] = ((value ushr 7) and 0x7F).toByte()
    target[offset + 3] = (value and 0x7F).toByte()
  }

  private fun intToBytesBE(value: Int): ByteArray =
    byteArrayOf(
      ((value ushr 24) and 0xFF).toByte(),
      ((value ushr 16) and 0xFF).toByte(),
      ((value ushr 8) and 0xFF).toByte(),
      (value and 0xFF).toByte(),
    )

  private fun removeUnsynchronization(bytes: ByteArray): ByteArray {
    val out = ByteArrayOutputStream(bytes.size)
    var i = 0
    while (i < bytes.size) {
      out.write(bytes[i].toInt())
      if ((bytes[i].toInt() and 0xFF) == 0xFF && i + 1 < bytes.size && bytes[i + 1].toInt() == 0x00) {
        i += 2
      } else {
        i++
      }
    }
    return out.toByteArray()
  }

  private fun readFully(input: InputStream, buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
      val read = input.read(buffer, total, buffer.size - total)
      if (read <= 0) break
      total += read
    }
    return total
  }

  private fun skipExact(input: InputStream, bytesToSkip: Long) {
    var remaining = bytesToSkip
    val scratch = ByteArray(8192)
    while (remaining > 0) {
      val skipped = input.skip(remaining)
      if (skipped > 0) {
        remaining -= skipped
      } else {
        val toRead = minOf(remaining, scratch.size.toLong()).toInt()
        val read = input.read(scratch, 0, toRead)
        if (read <= 0) break
        remaining -= read
      }
    }
  }
}

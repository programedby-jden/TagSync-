package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin Ogg container metadata reader & writer supporting Vorbis, Opus (`OpusTags`),
 * and Speex (`VorbisComment`), including `METADATA_BLOCK_PICTURE` base64 artwork and
 * full Ogg page re-segmentation with CRC32 (`0x04C11DB7`) recomputation.
 */
object OggTagCodec {

  private val CRC_TABLE: IntArray =
    IntArray(256).also { table ->
      for (i in 0 until 256) {
        var r = i shl 24
        for (j in 0 until 8) {
          r = if ((r and Int.MIN_VALUE) != 0) (r shl 1) xor 0x04C11DB7 else r shl 1
        }
        table[i] = r
      }
    }

  private data class OggPage(
    val version: Byte,
    val headerType: Byte,
    val granulePosition: Long,
    val serialNumber: Int,
    val pageSequence: Int,
    val body: ByteArray,
    val rawStart: Int,
    val rawEnd: Int,
  ) {
    val isContinuation: Boolean get() = (headerType.toInt() and 0x01) != 0
  }

  private enum class OggKind(val label: String) {
    VORBIS("Vorbis Comment"),
    OPUS("OpusTags"),
    SPEEX("Speex Comment"),
  }

  fun read(fileBytes: ByteArray, extractArt: Boolean = true): AudioTagData? {
    val pages = parsePages(fileBytes, maxPages = 16)
    if (pages.isEmpty()) return null
    val firstBody = pages.first().body
    val kind = detectKind(firstBody)
    val commentPacket = extractSecondPacket(pages) ?: return AudioTagData(tagFormat = kind.label)
    val (prefixLen, valid) = locateCommentStart(commentPacket, kind)
    if (!valid) return AudioTagData(tagFormat = kind.label)

    val comments = mutableMapOf<String, String>()
    parseVorbisComments(commentPacket, prefixLen, comments)

    var artBytes: ByteArray? = null
    var artMime: String? = null
    var hasArt = false
    val picB64 = comments["METADATA_BLOCK_PICTURE"]
    if (!picB64.isNullOrBlank()) {
      hasArt = true
      if (extractArt) {
        runCatching {
          val decoded = base64Decode(picB64)
          parsePictureBlock(decoded)?.let { (m, b) ->
            artMime = m
            artBytes = b
          }
        }
      }
    }

    val trackPair = parseSlash(comments["TRACKNUMBER"].orEmpty())
    val discPair = parseSlash(comments["DISCNUMBER"].orEmpty())

    return AudioTagData(
      title = comments["TITLE"].orEmpty().trim(),
      artist = comments["ARTIST"].orEmpty().trim(),
      album = comments["ALBUM"].orEmpty().trim(),
      albumArtist = (comments["ALBUMARTIST"] ?: comments["ALBUM ARTIST"]).orEmpty().trim(),
      year = (comments["DATE"] ?: comments["YEAR"]).orEmpty().trim(),
      trackNumber = trackPair.first,
      totalTracks = (comments["TOTALTRACKS"] ?: comments["TRACKTOTAL"] ?: trackPair.second).trim(),
      discNumber = discPair.first,
      totalDiscs = (comments["TOTALDISCS"] ?: comments["DISCTOTAL"] ?: discPair.second).trim(),
      genre = comments["GENRE"].orEmpty().trim(),
      composer = comments["COMPOSER"].orEmpty().trim(),
      publisher = (comments["ORGANIZATION"] ?: comments["LABEL"] ?: comments["PUBLISHER"]).orEmpty().trim(),
      isrc = comments["ISRC"].orEmpty().trim(),
      comment = (comments["COMMENT"] ?: comments["DESCRIPTION"]).orEmpty().trim(),
      musicBrainzRecordingId = comments["MUSICBRAINZ_TRACKID"].orEmpty().trim(),
      musicBrainzReleaseId = comments["MUSICBRAINZ_ALBUMID"].orEmpty().trim(),
      embeddedArtBytes = artBytes,
      embeddedArtMimeType = artMime,
      hasEmbeddedArt = hasArt,
      tagFormat = kind.label,
    )
  }

  fun write(fileBytes: ByteArray, tags: AudioTagData): ByteArray {
    val pages = parsePages(fileBytes, maxPages = Int.MAX_VALUE)
    if (pages.size < 2) throw IllegalArgumentException("Invalid Ogg stream")
    val kind = detectKind(pages.first().body)
    val serial = pages.first().serialNumber

    // Identify all pages spanning the second packet (comment header)
    val firstPage = pages[0]
    val commentStartIdx = 1
    var commentEndIdx = commentStartIdx
    while (commentEndIdx < pages.size - 1 && pages[commentEndIdx + 1].isContinuation) {
      commentEndIdx++
    }

    val newPacket = buildCommentPacket(kind, tags)
    val rebuiltCommentPages =
      segmentPacketIntoPages(
        packet = newPacket,
        serialNumber = serial,
        startSequence = 1,
        headerTypeBase = 0,
      )

    val out = ByteArrayOutputStream(fileBytes.size + newPacket.size + 1024)
    // Write identification page unchanged
    out.write(fileBytes, firstPage.rawStart, firstPage.rawEnd - firstPage.rawStart)
    // Write new comment header pages
    rebuiltCommentPages.forEach { out.write(it) }

    // Write all subsequent audio pages with updated sequence numbers and recalculated CRC32
    var nextSeq = 1 + rebuiltCommentPages.size
    for (i in (commentEndIdx + 1) until pages.size) {
      val page = pages[i]
      val raw = fileBytes.copyOfRange(page.rawStart, page.rawEnd)
      // Update page sequence (bytes 18..21 LE) and recompute CRC (bytes 22..25 LE)
      ByteBuffer.wrap(raw, 18, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(nextSeq++)
      raw[22] = 0
      raw[23] = 0
      raw[24] = 0
      raw[25] = 0
      val crc = computeOggCrc(raw)
      ByteBuffer.wrap(raw, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
      out.write(raw)
    }

    return out.toByteArray()
  }

  private fun detectKind(firstBody: ByteArray): OggKind {
    val ascii = String(firstBody, 0, minOf(firstBody.size, 16), StandardCharsets.ISO_8859_1)
    return when {
      ascii.startsWith("OpusHead") -> OggKind.OPUS
      ascii.startsWith("Speex") -> OggKind.SPEEX
      else -> OggKind.VORBIS
    }
  }

  private fun locateCommentStart(packet: ByteArray, kind: OggKind): Pair<Int, Boolean> =
    when (kind) {
      OggKind.OPUS -> {
        val ok =
          packet.size >= 16 &&
            String(packet, 0, 8, StandardCharsets.ISO_8859_1) == "OpusTags"
        8 to ok
      }
      OggKind.VORBIS -> {
        val ok =
          packet.size >= 15 &&
            packet[0].toInt() == 3 &&
            String(packet, 1, 6, StandardCharsets.ISO_8859_1) == "vorbis"
        7 to ok
      }
      OggKind.SPEEX -> 0 to (packet.size >= 8)
    }

  private fun buildCommentPacket(kind: OggKind, tags: AudioTagData): ByteArray {
    val entries = mutableListOf<String>()
    fun add(k: String, v: String) {
      if (v.isNotBlank()) entries += "$k=${v.trim()}"
    }
    add("TITLE", tags.title)
    add("ARTIST", tags.artist)
    add("ALBUM", tags.album)
    add("ALBUMARTIST", tags.albumArtist)
    add("DATE", tags.year)
    add("TRACKNUMBER", tags.trackNumber)
    add("TOTALTRACKS", tags.totalTracks)
    add("DISCNUMBER", tags.discNumber)
    add("TOTALDISCS", tags.totalDiscs)
    add("GENRE", tags.genre)
    add("COMPOSER", tags.composer)
    add("ORGANIZATION", tags.publisher)
    add("ISRC", tags.isrc)
    add("COMMENT", tags.comment)
    add("MUSICBRAINZ_TRACKID", tags.musicBrainzRecordingId)
    add("MUSICBRAINZ_ALBUMID", tags.musicBrainzReleaseId)

    val art = tags.embeddedArtBytes
    if (art != null && art.isNotEmpty()) {
      val mime = tags.embeddedArtMimeType?.ifBlank { "image/jpeg" } ?: "image/jpeg"
      val picBlock = buildPictureBlock(mime, art)
      val b64 = base64Encode(picBlock)
      entries += "METADATA_BLOCK_PICTURE=$b64"
    }

    val out = ByteArrayOutputStream()
    when (kind) {
      OggKind.OPUS -> out.write("OpusTags".toByteArray(StandardCharsets.ISO_8859_1))
      OggKind.VORBIS -> {
        out.write(3)
        out.write("vorbis".toByteArray(StandardCharsets.ISO_8859_1))
      }
      OggKind.SPEEX -> Unit
    }

    val vendor = "TagSync Android".toByteArray(StandardCharsets.UTF_8)
    out.write(intToBytesLE(vendor.size))
    out.write(vendor)
    out.write(intToBytesLE(entries.size))
    entries.forEach { e ->
      val b = e.toByteArray(StandardCharsets.UTF_8)
      out.write(intToBytesLE(b.size))
      out.write(b)
    }
    if (kind == OggKind.VORBIS) {
      out.write(1) // framing bit
    }
    return out.toByteArray()
  }

  private fun segmentPacketIntoPages(
    packet: ByteArray,
    serialNumber: Int,
    startSequence: Int,
    headerTypeBase: Int,
  ): List<ByteArray> {
    val pages = mutableListOf<ByteArray>()
    val maxBodyPerPage = 255 * 255
    var offset = 0
    var seq = startSequence
    var isFirst = true

    while (offset < packet.size || isFirst) {
      val chunkLen = minOf(packet.size - offset, maxBodyPerPage)
      val isLast = offset + chunkLen >= packet.size
      val lacing = ByteArrayOutputStream()
      var rem = chunkLen
      while (rem >= 255) {
        lacing.write(255)
        rem -= 255
      }
      if (isLast) {
        lacing.write(rem)
      } else if (rem > 0) {
        lacing.write(rem)
      }
      val laceBytes = lacing.toByteArray()
      val headerType = if (isFirst) headerTypeBase else (headerTypeBase or 0x01)
      val pageSize = 27 + laceBytes.size + chunkLen
      val raw = ByteArray(pageSize)
      val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
      buf.put("OggS".toByteArray(StandardCharsets.ISO_8859_1))
      buf.put(0) // version
      buf.put(headerType.toByte())
      buf.putLong(0L) // granule position for header page
      buf.putInt(serialNumber)
      buf.putInt(seq++)
      buf.putInt(0) // CRC placeholder
      buf.put(laceBytes.size.toByte())
      buf.put(laceBytes)
      if (chunkLen > 0) buf.put(packet, offset, chunkLen)

      val crc = computeOggCrc(raw)
      ByteBuffer.wrap(raw, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
      pages += raw

      offset += chunkLen
      isFirst = false
    }
    return pages
  }

  private fun parsePages(bytes: ByteArray, maxPages: Int): List<OggPage> {
    val pages = mutableListOf<OggPage>()
    var offset = 0
    while (offset + 27 <= bytes.size && pages.size < maxPages) {
      if (bytes[offset] != 'O'.code.toByte() ||
        bytes[offset + 1] != 'g'.code.toByte() ||
        bytes[offset + 2] != 'g'.code.toByte() ||
        bytes[offset + 3] != 'S'.code.toByte()
      ) {
        break
      }
      val version = bytes[offset + 4]
      val headerType = bytes[offset + 5]
      val buf = ByteBuffer.wrap(bytes, offset + 6, 16).order(ByteOrder.LITTLE_ENDIAN)
      val granule = buf.long
      val serial = buf.int
      val seq = buf.int
      val segCount = bytes[offset + 26].toInt() and 0xFF
      val segStart = offset + 27
      if (segStart + segCount > bytes.size) break
      var bodyLen = 0
      for (i in 0 until segCount) bodyLen += bytes[segStart + i].toInt() and 0xFF
      val bodyStart = segStart + segCount
      val bodyEnd = bodyStart + bodyLen
      if (bodyEnd > bytes.size) break
      pages +=
        OggPage(
          version = version,
          headerType = headerType,
          granulePosition = granule,
          serialNumber = serial,
          pageSequence = seq,
          body = bytes.copyOfRange(bodyStart, bodyEnd),
          rawStart = offset,
          rawEnd = bodyEnd,
        )
      offset = bodyEnd
    }
    return pages
  }

  private fun extractSecondPacket(pages: List<OggPage>): ByteArray? {
    if (pages.size < 2) return null
    val out = ByteArrayOutputStream()
    var idx = 1
    while (idx < pages.size) {
      val page = pages[idx]
      if (idx > 1 && !page.isContinuation) break
      out.write(page.body)
      idx++
    }
    return out.toByteArray()
  }

  private fun parseVorbisComments(data: ByteArray, start: Int, out: MutableMap<String, String>) {
    if (start + 8 > data.size) return
    val buf = ByteBuffer.wrap(data, start, data.size - start).order(ByteOrder.LITTLE_ENDIAN)
    val vendorLen = buf.int
    if (vendorLen < 0 || vendorLen > buf.remaining()) return
    buf.position(buf.position() + vendorLen)
    if (buf.remaining() < 4) return
    val count = buf.int
    for (i in 0 until count) {
      if (buf.remaining() < 4) break
      val len = buf.int
      if (len < 0 || len > buf.remaining()) break
      val strBytes = ByteArray(len)
      buf.get(strBytes)
      val entry = String(strBytes, StandardCharsets.UTF_8)
      val eq = entry.indexOf('=')
      if (eq > 0) {
        val key = entry.substring(0, eq).uppercase()
        val value = entry.substring(eq + 1)
        out[key] = value
      }
    }
  }

  private fun parsePictureBlock(data: ByteArray): Pair<String, ByteArray>? {
    if (data.size < 32) return null
    val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
    buf.int
    val mimeLen = buf.int
    if (mimeLen < 0 || mimeLen > buf.remaining()) return null
    val mimeBytes = ByteArray(mimeLen)
    buf.get(mimeBytes)
    val mime = String(mimeBytes, StandardCharsets.US_ASCII).ifBlank { "image/jpeg" }
    if (buf.remaining() < 4) return null
    val descLen = buf.int
    if (descLen < 0 || descLen > buf.remaining()) return null
    buf.position(buf.position() + descLen)
    if (buf.remaining() < 20) return null
    buf.int; buf.int; buf.int; buf.int
    val imgLen = buf.int
    if (imgLen <= 0 || imgLen > buf.remaining()) return null
    val imgBytes = ByteArray(imgLen)
    buf.get(imgBytes)
    return mime to imgBytes
  }

  private fun buildPictureBlock(mimeType: String, imgBytes: ByteArray): ByteArray {
    val mimeBytes = mimeType.toByteArray(StandardCharsets.US_ASCII)
    val out = ByteArrayOutputStream(32 + mimeBytes.size + imgBytes.size)
    out.write(intToBytesBE(3))
    out.write(intToBytesBE(mimeBytes.size))
    out.write(mimeBytes)
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(imgBytes.size))
    out.write(imgBytes)
    return out.toByteArray()
  }

  private fun computeOggCrc(data: ByteArray): Int {
    var crc = 0
    for (b in data) {
      val idx = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
      crc = (crc shl 8) xor CRC_TABLE[idx]
    }
    return crc
  }

  private fun parseSlash(value: String): Pair<String, String> {
    val parts = value.split('/')
    return (parts.getOrNull(0)?.trim().orEmpty()) to (parts.getOrNull(1)?.trim().orEmpty())
  }

  private fun intToBytesLE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

  private fun intToBytesBE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

  private val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

  private fun base64Encode(input: ByteArray): String {
    val sb = StringBuilder(((input.size + 2) / 3) * 4)
    var i = 0
    while (i < input.size) {
      val b0 = input[i++].toInt() and 0xFF
      val hasB1 = i < input.size
      val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
      val hasB2 = i < input.size
      val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0
      val triple = (b0 shl 16) or (b1 shl 8) or b2
      sb.append(B64_CHARS[(triple ushr 18) and 0x3F])
      sb.append(B64_CHARS[(triple ushr 12) and 0x3F])
      sb.append(if (hasB1) B64_CHARS[(triple ushr 6) and 0x3F] else '=')
      sb.append(if (hasB2) B64_CHARS[triple and 0x3F] else '=')
    }
    return sb.toString()
  }

  private fun base64Decode(input: String): ByteArray {
    val out = ByteArrayOutputStream((input.length * 3) / 4)
    var acc = 0
    var bits = 0
    for (ch in input) {
      if (ch == '=') break
      val v = B64_CHARS.indexOf(ch)
      if (v < 0) continue
      acc = (acc shl 6) or v
      bits += 6
      if (bits >= 8) {
        bits -= 8
        out.write((acc ushr bits) and 0xFF)
      }
    }
    return out.toByteArray()
  }
}

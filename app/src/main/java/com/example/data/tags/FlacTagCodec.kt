package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin FLAC metadata reader and writer supporting VORBIS_COMMENT and PICTURE blocks.
 */
object FlacTagCodec {

  private const val BLOCK_STREAMINFO = 0
  private const val BLOCK_PADDING = 1
  private const val BLOCK_VORBIS_COMMENT = 4
  private const val BLOCK_PICTURE = 6

  fun read(inputStream: InputStream, extractArt: Boolean = true): AudioTagData? {
    val magic = ByteArray(4)
    if (readFully(inputStream, magic) < 4) return null
    if (String(magic, StandardCharsets.ISO_8859_1) != "fLaC") return null

    val comments = mutableMapOf<String, String>()
    var artBytes: ByteArray? = null
    var artMime: String? = null
    var hasArt = false

    while (true) {
      val blockHeader = ByteArray(4)
      if (readFully(inputStream, blockHeader) < 4) break
      val isLast = (blockHeader[0].toInt() and 0x80) != 0
      val blockType = blockHeader[0].toInt() and 0x7F
      val blockLength =
        ((blockHeader[1].toInt() and 0xFF) shl 16) or
          ((blockHeader[2].toInt() and 0xFF) shl 8) or
          (blockHeader[3].toInt() and 0xFF)

      if (blockLength < 0 || blockLength > 32 * 1024 * 1024) break

      when (blockType) {
        BLOCK_VORBIS_COMMENT -> {
          val data = ByteArray(blockLength)
          if (readFully(inputStream, data) == blockLength) {
            parseVorbisComments(data, comments)
          }
        }
        BLOCK_PICTURE -> {
          hasArt = true
          if (extractArt && artBytes == null) {
            val data = ByteArray(blockLength)
            if (readFully(inputStream, data) == blockLength) {
              parsePictureBlock(data)?.let { (mime, bytes) ->
                artMime = mime
                artBytes = bytes
              }
            }
          } else {
            skipExact(inputStream, blockLength.toLong())
          }
        }
        else -> skipExact(inputStream, blockLength.toLong())
      }

      if (isLast) break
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
      tagFormat = "FLAC Vorbis",
    )
  }

  fun writeFlac(
    sourceStream: InputStream,
    destStream: OutputStream,
    tags: AudioTagData,
  ) {
    val magic = ByteArray(4)
    if (readFully(sourceStream, magic) < 4 || String(magic, StandardCharsets.ISO_8859_1) != "fLaC") {
      throw IllegalArgumentException("Not a valid FLAC stream")
    }

    val preservedBlocks = mutableListOf<Pair<Int, ByteArray>>()
    while (true) {
      val blockHeader = ByteArray(4)
      if (readFully(sourceStream, blockHeader) < 4) break
      val isLast = (blockHeader[0].toInt() and 0x80) != 0
      val blockType = blockHeader[0].toInt() and 0x7F
      val blockLength =
        ((blockHeader[1].toInt() and 0xFF) shl 16) or
          ((blockHeader[2].toInt() and 0xFF) shl 8) or
          (blockHeader[3].toInt() and 0xFF)

      val shouldSkip =
        blockType == BLOCK_VORBIS_COMMENT ||
          blockType == BLOCK_PADDING ||
          (blockType == BLOCK_PICTURE && tags.embeddedArtBytes != null)

      if (shouldSkip) {
        skipExact(sourceStream, blockLength.toLong())
      } else {
        val data = ByteArray(blockLength)
        val read = readFully(sourceStream, data)
        if (read == blockLength) {
          preservedBlocks += (blockType to data)
        }
      }
      if (isLast) break
    }

    val allBlocks = mutableListOf<Pair<Int, ByteArray>>()
    // STREAMINFO must remain first
    val streamInfo = preservedBlocks.firstOrNull { it.first == BLOCK_STREAMINFO }
    if (streamInfo != null) allBlocks += streamInfo
    preservedBlocks.filter { it.first != BLOCK_STREAMINFO }.forEach { allBlocks += it }

    allBlocks += (BLOCK_VORBIS_COMMENT to buildVorbisCommentBlock(tags))
    val artBytes = tags.embeddedArtBytes
    if (artBytes != null && artBytes.isNotEmpty()) {
      val mime = tags.embeddedArtMimeType?.ifBlank { "image/jpeg" } ?: "image/jpeg"
      allBlocks += (BLOCK_PICTURE to buildPictureBlock(mime, artBytes))
    }
    allBlocks += (BLOCK_PADDING to ByteArray(1024))

    destStream.write(magic)
    allBlocks.forEachIndexed { index, (type, data) ->
      val isLast = index == allBlocks.lastIndex
      val header = ByteArray(4)
      header[0] = ((if (isLast) 0x80 else 0x00) or (type and 0x7F)).toByte()
      header[1] = ((data.size ushr 16) and 0xFF).toByte()
      header[2] = ((data.size ushr 8) and 0xFF).toByte()
      header[3] = (data.size and 0xFF).toByte()
      destStream.write(header)
      destStream.write(data)
    }

    // Copy remaining FLAC audio frames
    val buffer = ByteArray(32 * 1024)
    while (true) {
      val n = sourceStream.read(buffer)
      if (n <= 0) break
      destStream.write(buffer, 0, n)
    }
    destStream.flush()
  }

  private fun parseVorbisComments(data: ByteArray, out: MutableMap<String, String>) {
    if (data.size < 8) return
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    val vendorLen = buf.int
    if (vendorLen < 0 || vendorLen > data.size - 8) return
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
        out[key] = if (out.containsKey(key) && out[key]!!.isNotBlank()) "${out[key]}; $value" else value
      }
    }
  }

  private fun buildVorbisCommentBlock(tags: AudioTagData): ByteArray {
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

    val vendor = "TagSync Android".toByteArray(StandardCharsets.UTF_8)
    val out = ByteArrayOutputStream()
    out.write(intToBytesLE(vendor.size))
    out.write(vendor)
    out.write(intToBytesLE(entries.size))
    entries.forEach { entry ->
      val bytes = entry.toByteArray(StandardCharsets.UTF_8)
      out.write(intToBytesLE(bytes.size))
      out.write(bytes)
    }
    return out.toByteArray()
  }

  private fun parsePictureBlock(data: ByteArray): Pair<String, ByteArray>? {
    if (data.size < 32) return null
    val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
    buf.int // picture type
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
    buf.int // width
    buf.int // height
    buf.int // depth
    buf.int // colors
    val imgLen = buf.int
    if (imgLen <= 0 || imgLen > buf.remaining()) return null
    val imgBytes = ByteArray(imgLen)
    buf.get(imgBytes)
    return mime to imgBytes
  }

  private fun buildPictureBlock(mimeType: String, imgBytes: ByteArray): ByteArray {
    val mimeBytes = mimeType.toByteArray(StandardCharsets.US_ASCII)
    val out = ByteArrayOutputStream(32 + mimeBytes.size + imgBytes.size)
    out.write(intToBytesBE(3)) // Front Cover
    out.write(intToBytesBE(mimeBytes.size))
    out.write(mimeBytes)
    out.write(intToBytesBE(0)) // Empty description
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(0))
    out.write(intToBytesBE(imgBytes.size))
    out.write(imgBytes)
    return out.toByteArray()
  }

  private fun parseSlash(value: String): Pair<String, String> {
    val parts = value.split('/')
    return (parts.getOrNull(0)?.trim().orEmpty()) to (parts.getOrNull(1)?.trim().orEmpty())
  }

  private fun intToBytesLE(v: Int): ByteArray =
    byteArrayOf(
      (v and 0xFF).toByte(),
      ((v ushr 8) and 0xFF).toByte(),
      ((v ushr 16) and 0xFF).toByte(),
      ((v ushr 24) and 0xFF).toByte(),
    )

  private fun intToBytesBE(v: Int): ByteArray =
    byteArrayOf(
      ((v ushr 24) and 0xFF).toByte(),
      ((v ushr 16) and 0xFF).toByte(),
      ((v ushr 8) and 0xFF).toByte(),
      (v and 0xFF).toByte(),
    )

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

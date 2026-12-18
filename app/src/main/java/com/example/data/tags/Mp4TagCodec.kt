package com.example.data.tags

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin MP4 / M4A / M4B / ALAC iTunes metadata atom reader & writer.
 * Reads and writes `moov/udta/meta/ilst` atoms and safely adjusts `stco` / `co64`
 * chunk offsets whenever the `moov` box precedes `mdat`.
 */
object Mp4TagCodec {

  private val CONTAINER_TYPES = setOf("moov", "udta", "trak", "mdia", "minf", "stbl", "edts", "dinf")

  private data class Atom(
    val type: String,
    val start: Int,
    val headerSize: Int,
    val size: Long,
  ) {
    val payloadStart: Int get() = start + headerSize
    val end: Int get() = (start + size).toInt()
  }

  fun read(fileBytes: ByteArray, extractArt: Boolean = true): AudioTagData? {
    val topAtoms = parseAtoms(fileBytes, 0, fileBytes.size)
    val moov = topAtoms.firstOrNull { it.type == "moov" } ?: return null
    val udta = findChild(fileBytes, moov, "udta") ?: return AudioTagData(tagFormat = "MP4 iTunes")
    val meta = findChild(fileBytes, udta, "meta") ?: return AudioTagData(tagFormat = "MP4 iTunes")
    val metaChildrenStart = meta.payloadStart + 4 // skip 4-byte version/flags
    if (metaChildrenStart > meta.end) return AudioTagData(tagFormat = "MP4 iTunes")
    val ilst = parseAtoms(fileBytes, metaChildrenStart, meta.end).firstOrNull { it.type == "ilst" }
      ?: return AudioTagData(tagFormat = "MP4 iTunes")

    var title = ""
    var artist = ""
    var album = ""
    var albumArtist = ""
    var year = ""
    var trackNum = ""
    var totalTracks = ""
    var discNum = ""
    var totalDiscs = ""
    var genre = ""
    var composer = ""
    var publisher = ""
    var isrc = ""
    var comment = ""
    var mbRecId = ""
    var mbRelId = ""
    var artBytes: ByteArray? = null
    var artMime: String? = null
    var hasArt = false

    val items = parseAtoms(fileBytes, ilst.payloadStart, ilst.end)
    for (item in items) {
      val children = parseAtoms(fileBytes, item.payloadStart, item.end)
      when (item.type) {
        "\u00A9nam" -> title = readDataString(fileBytes, children)
        "\u00A9ART" -> artist = readDataString(fileBytes, children)
        "\u00A9alb" -> album = readDataString(fileBytes, children)
        "aART" -> albumArtist = readDataString(fileBytes, children)
        "\u00A9day" -> year = readDataString(fileBytes, children)
        "\u00A9gen" -> genre = readDataString(fileBytes, children)
        "gnre" -> if (genre.isBlank()) genre = readStandardGenre(fileBytes, children)
        "\u00A9wrt" -> composer = readDataString(fileBytes, children)
        "\u00A9cmt" -> comment = readDataString(fileBytes, children)
        "cprt" -> if (publisher.isBlank()) publisher = readDataString(fileBytes, children)
        "trkn" -> {
          val (num, tot) = readTrackOrDiscPair(fileBytes, children)
          trackNum = num
          totalTracks = tot
        }
        "disk" -> {
          val (num, tot) = readTrackOrDiscPair(fileBytes, children)
          discNum = num
          totalDiscs = tot
        }
        "covr" -> {
          val dataAtom = children.firstOrNull { it.type == "data" }
          if (dataAtom != null && dataAtom.end - dataAtom.payloadStart > 8) {
            hasArt = true
            if (extractArt && artBytes == null) {
              val flag = readIntBE(fileBytes, dataAtom.payloadStart)
              artMime = if (flag == 14) "image/png" else "image/jpeg"
              artBytes = fileBytes.copyOfRange(dataAtom.payloadStart + 8, dataAtom.end)
            }
          }
        }
        "----" -> {
          val nameAtom = children.firstOrNull { it.type == "name" }
          val dataAtom = children.firstOrNull { it.type == "data" }
          if (nameAtom != null && dataAtom != null &&
            nameAtom.end - nameAtom.payloadStart > 4 &&
            dataAtom.end - dataAtom.payloadStart > 8
          ) {
            val name =
              String(fileBytes, nameAtom.payloadStart + 4, nameAtom.end - nameAtom.payloadStart - 4, StandardCharsets.UTF_8)
                .trim()
            val value =
              String(fileBytes, dataAtom.payloadStart + 8, dataAtom.end - dataAtom.payloadStart - 8, StandardCharsets.UTF_8)
                .trim()
            when {
              name.equals("ISRC", true) -> isrc = value
              name.equals("MusicBrainz Track Id", true) ||
                name.equals("MusicBrainz Recording Id", true) -> mbRecId = value
              name.equals("MusicBrainz Album Id", true) ||
                name.equals("MusicBrainz Release Id", true) -> mbRelId = value
              name.equals("LABEL", true) || name.equals("PUBLISHER", true) -> publisher = value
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
      trackNumber = trackNum,
      totalTracks = totalTracks,
      discNumber = discNum,
      totalDiscs = totalDiscs,
      genre = genre.trim(),
      composer = composer.trim(),
      publisher = publisher.trim(),
      isrc = isrc.trim(),
      comment = comment.trim(),
      musicBrainzRecordingId = mbRecId.trim(),
      musicBrainzReleaseId = mbRelId.trim(),
      embeddedArtBytes = artBytes,
      embeddedArtMimeType = artMime,
      hasEmbeddedArt = hasArt,
      tagFormat = "MP4 iTunes",
    )
  }

  fun write(fileBytes: ByteArray, tags: AudioTagData): ByteArray {
    val topAtoms = parseAtoms(fileBytes, 0, fileBytes.size)
    val moov = topAtoms.firstOrNull { it.type == "moov" }
      ?: throw IllegalArgumentException("Invalid MP4 container: missing moov atom")

    val newIlst = buildIlstAtom(tags)
    val newMeta = buildMetaAtom(newIlst)

    val moovChildren = parseAtoms(fileBytes, moov.payloadStart, moov.end)
    val existingUdta = moovChildren.firstOrNull { it.type == "udta" }
    val newUdtaBytes =
      if (existingUdta != null) {
        val udtaOther =
          parseAtoms(fileBytes, existingUdta.payloadStart, existingUdta.end)
            .filter { it.type != "meta" }
        val udtaOut = ByteArrayOutputStream()
        udtaOther.forEach { udtaOut.write(fileBytes, it.start, it.end - it.start) }
        udtaOut.write(newMeta)
        wrapAtom("udta", udtaOut.toByteArray())
      } else {
        wrapAtom("udta", newMeta)
      }

    val newMoovPayload = ByteArrayOutputStream()
    moovChildren
      .filter { it.type != "udta" }
      .forEach { newMoovPayload.write(fileBytes, it.start, it.end - it.start) }
    newMoovPayload.write(newUdtaBytes)
    var newMoovBytes = wrapAtom("moov", newMoovPayload.toByteArray())

    val sizeDelta = newMoovBytes.size - (moov.end - moov.start)
    val mdat = topAtoms.firstOrNull { it.type == "mdat" }
    val moovPrecedesMdat = mdat != null && moov.start < mdat.start

    // If moov sits before mdat, patch stco/co64 chunk offsets so playback stays valid
    if (moovPrecedesMdat && sizeDelta != 0) {
      newMoovBytes = patchChunkOffsets(newMoovBytes, sizeDelta.toLong())
    }

    val result = ByteArrayOutputStream(fileBytes.size + maxOf(sizeDelta, 0))
    result.write(fileBytes, 0, moov.start)
    result.write(newMoovBytes)
    result.write(fileBytes, moov.end, fileBytes.size - moov.end)
    return result.toByteArray()
  }

  private fun buildIlstAtom(tags: AudioTagData): ByteArray {
    val out = ByteArrayOutputStream()
    fun addUtf8(type: String, value: String) {
      if (value.isNotBlank()) {
        val data = buildDataAtom(dataType = 1, payload = value.trim().toByteArray(StandardCharsets.UTF_8))
        out.write(wrapAtom(type, data))
      }
    }
    fun addFreeform(name: String, value: String) {
      if (value.isNotBlank()) {
        val meanPayload = ByteArrayOutputStream().apply {
          write(ByteArray(4))
          write("com.apple.iTunes".toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()
        val namePayload = ByteArrayOutputStream().apply {
          write(ByteArray(4))
          write(name.toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()
        val itemPayload = ByteArrayOutputStream().apply {
          write(wrapAtom("mean", meanPayload))
          write(wrapAtom("name", namePayload))
          write(buildDataAtom(dataType = 1, payload = value.trim().toByteArray(StandardCharsets.UTF_8)))
        }.toByteArray()
        out.write(wrapAtom("----", itemPayload))
      }
    }

    addUtf8("\u00A9nam", tags.title)
    addUtf8("\u00A9ART", tags.artist)
    addUtf8("\u00A9alb", tags.album)
    addUtf8("aART", tags.albumArtist)
    addUtf8("\u00A9day", tags.year)
    addUtf8("\u00A9gen", tags.genre)
    addUtf8("\u00A9wrt", tags.composer)
    addUtf8("\u00A9cmt", tags.comment)
    addUtf8("cprt", tags.publisher)

    val trkNum = tags.trackNumber.toIntOrNull() ?: 0
    val trkTot = tags.totalTracks.toIntOrNull() ?: 0
    if (trkNum > 0 || trkTot > 0) {
      val buf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
      buf.putShort(0)
      buf.putShort(trkNum.toShort())
      buf.putShort(trkTot.toShort())
      buf.putShort(0)
      out.write(wrapAtom("trkn", buildDataAtom(dataType = 0, payload = buf.array())))
    }

    val dscNum = tags.discNumber.toIntOrNull() ?: 0
    val dscTot = tags.totalDiscs.toIntOrNull() ?: 0
    if (dscNum > 0 || dscTot > 0) {
      val buf = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN)
      buf.putShort(0)
      buf.putShort(dscNum.toShort())
      buf.putShort(dscTot.toShort())
      out.write(wrapAtom("disk", buildDataAtom(dataType = 0, payload = buf.array())))
    }

    addFreeform("ISRC", tags.isrc)
    addFreeform("LABEL", tags.publisher)
    addFreeform("MusicBrainz Track Id", tags.musicBrainzRecordingId)
    addFreeform("MusicBrainz Album Id", tags.musicBrainzReleaseId)

    val art = tags.embeddedArtBytes
    if (art != null && art.isNotEmpty()) {
      val dataType =
        if (tags.embeddedArtMimeType?.contains("png", true) == true) 14 else 13
      out.write(wrapAtom("covr", buildDataAtom(dataType = dataType, payload = art)))
    }

    return wrapAtom("ilst", out.toByteArray())
  }

  private fun buildMetaAtom(ilstBytes: ByteArray): ByteArray {
    val hdlrPayload = ByteArrayOutputStream().apply {
      write(ByteArray(4)) // version & flags
      write(ByteArray(4)) // pre_defined
      write("mdir".toByteArray(StandardCharsets.ISO_8859_1))
      write("appl".toByteArray(StandardCharsets.ISO_8859_1))
      write(ByteArray(8)) // reserved
      write(0) // empty name null terminator
    }.toByteArray()

    val metaPayload = ByteArrayOutputStream().apply {
      write(ByteArray(4)) // version & flags
      write(wrapAtom("hdlr", hdlrPayload))
      write(ilstBytes)
    }.toByteArray()
    return wrapAtom("meta", metaPayload)
  }

  private fun buildDataAtom(dataType: Int, payload: ByteArray): ByteArray {
    val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
    buf.putInt(dataType)
    buf.putInt(0) // locale
    buf.put(payload)
    return wrapAtom("data", buf.array())
  }

  private fun wrapAtom(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    val buf = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
    buf.putInt(8 + payload.size)
    val typeBytes = type.toByteArray(StandardCharsets.ISO_8859_1)
    buf.put(typeBytes, 0, minOf(4, typeBytes.size))
    buf.put(payload)
    return out
  }

  private fun patchChunkOffsets(moovBytes: ByteArray, delta: Long): ByteArray {
    val patched = moovBytes.copyOf()
    fun walk(start: Int, end: Int) {
      val atoms = parseAtoms(patched, start, end)
      for (atom in atoms) {
        when (atom.type) {
          "stco" -> {
            if (atom.payloadStart + 8 <= atom.end) {
              val count = readIntBE(patched, atom.payloadStart + 4)
              var pos = atom.payloadStart + 8
              for (i in 0 until count) {
                if (pos + 4 > atom.end) break
                val oldVal = readIntBE(patched, pos).toLong() and 0xFFFFFFFFL
                val newVal = (oldVal + delta).coerceAtLeast(0L)
                writeIntBE(patched, pos, newVal.toInt())
                pos += 4
              }
            }
          }
          "co64" -> {
            if (atom.payloadStart + 8 <= atom.end) {
              val count = readIntBE(patched, atom.payloadStart + 4)
              var pos = atom.payloadStart + 8
              for (i in 0 until count) {
                if (pos + 8 > atom.end) break
                val oldVal = ByteBuffer.wrap(patched, pos, 8).order(ByteOrder.BIG_ENDIAN).long
                val newVal = (oldVal + delta).coerceAtLeast(0L)
                ByteBuffer.wrap(patched, pos, 8).order(ByteOrder.BIG_ENDIAN).putLong(newVal)
                pos += 8
              }
            }
          }
          in CONTAINER_TYPES -> walk(atom.payloadStart, atom.end)
        }
      }
    }
    walk(0, patched.size)
    return patched
  }

  private fun findChild(bytes: ByteArray, parent: Atom, childType: String): Atom? =
    parseAtoms(bytes, parent.payloadStart, parent.end).firstOrNull { it.type == childType }

  private fun parseAtoms(bytes: ByteArray, start: Int, end: Int): List<Atom> {
    val list = mutableListOf<Atom>()
    var offset = start
    while (offset + 8 <= end && offset + 8 <= bytes.size) {
      val size32 = readIntBE(bytes, offset).toLong() and 0xFFFFFFFFL
      val type = String(bytes, offset + 4, 4, StandardCharsets.ISO_8859_1)
      var headerSize = 8
      val actualSize =
        when (size32) {
          0L -> (end - offset).toLong()
          1L -> {
            if (offset + 16 > end) break
            headerSize = 16
            ByteBuffer.wrap(bytes, offset + 8, 8).order(ByteOrder.BIG_ENDIAN).long
          }
          else -> size32
        }
      if (actualSize < headerSize || offset + actualSize > end || offset + actualSize > bytes.size) {
        break
      }
      list += Atom(type = type, start = offset, headerSize = headerSize, size = actualSize)
      offset += actualSize.toInt()
    }
    return list
  }

  private fun readDataString(bytes: ByteArray, children: List<Atom>): String {
    val data = children.firstOrNull { it.type == "data" } ?: return ""
    if (data.end - data.payloadStart <= 8) return ""
    return String(bytes, data.payloadStart + 8, data.end - data.payloadStart - 8, StandardCharsets.UTF_8)
      .replace("\u0000", "")
      .trim()
  }

  private fun readTrackOrDiscPair(bytes: ByteArray, children: List<Atom>): Pair<String, String> {
    val data = children.firstOrNull { it.type == "data" } ?: return "" to ""
    val p = data.payloadStart + 8
    if (p + 6 > data.end) return "" to ""
    val buf = ByteBuffer.wrap(bytes, p, 6).order(ByteOrder.BIG_ENDIAN)
    buf.short
    val num = buf.short.toInt() and 0xFFFF
    val tot = buf.short.toInt() and 0xFFFF
    return (if (num > 0) num.toString() else "") to (if (tot > 0) tot.toString() else "")
  }

  private fun readStandardGenre(bytes: ByteArray, children: List<Atom>): String {
    val data = children.firstOrNull { it.type == "data" } ?: return ""
    val p = data.payloadStart + 8
    if (p + 2 > data.end) return ""
    val code = ByteBuffer.wrap(bytes, p, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF
    return if (code in 1..148) Id3TagCodec.genreNameForId(code - 1) else ""
  }

  private fun readIntBE(bytes: ByteArray, offset: Int): Int =
    ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int

  private fun writeIntBE(bytes: ByteArray, offset: Int, value: Int) {
    ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).putInt(value)
  }
}

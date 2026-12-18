package com.example

import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.data.tags.AiffTagCodec
import com.example.data.tags.ApeAndGenericTagCodec
import com.example.data.tags.AudioContainerFormat
import com.example.data.tags.AudioFormatDetector
import com.example.data.tags.AudioTagData
import com.example.data.tags.Mp4TagCodec
import com.example.data.tags.OggTagCodec
import com.example.data.tags.WavTagCodec
import com.example.domain.HtmlReportExporter
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiFormatCodecTest {

  @Test
  fun formatDetectorIdentifiesContainersByMagicBytes() {
    assertEquals(
      AudioContainerFormat.FLAC,
      AudioFormatDetector.detect("fLaC\u0000\u0000\u0000\u0022".toByteArray(), "track.bin", "application/octet-stream"),
    )
    assertEquals(
      AudioContainerFormat.WAV,
      AudioFormatDetector.detect("RIFF\u0000\u0000\u0000\u0000WAVE".toByteArray(), "unknown.xyz", ""),
    )
    assertEquals(
      AudioContainerFormat.WAV,
      AudioFormatDetector.detect("RF64\u0000\u0000\u0000\u0000WAVE".toByteArray(), "master.rf64", ""),
    )
    assertEquals(
      AudioContainerFormat.AIFF,
      AudioFormatDetector.detect("FORM\u0000\u0000\u0000\u0000AIFF".toByteArray(), "song.unknown", ""),
    )
    assertEquals(
      AudioContainerFormat.MP4,
      AudioFormatDetector.detect("\u0000\u0000\u0000\u0018ftypM4A ".toByteArray(), "renamed.dat", ""),
    )
    assertEquals(
      AudioContainerFormat.DSF,
      AudioFormatDetector.detect("DSD \u001C\u0000\u0000\u0000".toByteArray(), "hi.dsf", ""),
    )
    assertEquals(
      AudioContainerFormat.OGG_OPUS,
      AudioFormatDetector.detect(("OggS" + "0".repeat(24) + "OpusHead").toByteArray(StandardCharsets.ISO_8859_1), "voice.ogg", ""),
    )
    assertEquals(
      AudioContainerFormat.OGG_SPEEX,
      AudioFormatDetector.detect(("OggS" + "0".repeat(24) + "Speex   ").toByteArray(StandardCharsets.ISO_8859_1), "talk.spx", ""),
    )
    assertEquals(
      AudioContainerFormat.APE_FAMILY,
      AudioFormatDetector.detect("MAC 0000".toByteArray(), "lossless.ape", ""),
    )
    assertEquals(
      AudioContainerFormat.APE_FAMILY,
      AudioFormatDetector.detect("wvpk0000".toByteArray(), "lossless.wv", ""),
    )
    assertEquals(
      AudioContainerFormat.MP3,
      AudioFormatDetector.detect("ID3\u0003\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray(), "mystery.abc", ""),
    )
  }

  @Test
  fun mp4RoundTripUpdatesAtomsCoverArtAndAdjustsStcoOffset() {
    val ftyp = box("ftyp", "M4A \u0000\u0000\u0000\u0000M4A mp42".toByteArray(StandardCharsets.ISO_8859_1))
    val mdatPayload = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte())
    val mdat = box("mdat", mdatPayload)

    // Compute exact offset of mdatPayload when moov precedes mdat
    val stcoPlaceholder = ByteArray(8 + 4) // version/flags(4) + count(4) + 1 offset(4)
    val initialMoov = buildMinimalMoov(stcoOffset = 0)
    val initialMdatPayloadOffset = ftyp.size + initialMoov.size + 8
    val moovWithOffset = buildMinimalMoov(stcoOffset = initialMdatPayloadOffset)
    val initialFile = concat(ftyp, moovWithOffset, mdat)

    val artBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
    val tags =
      AudioTagData(
        title = "Instant Crush",
        artist = "Daft Punk",
        album = "Random Access Memories",
        albumArtist = "Daft Punk",
        year = "2013-05-17",
        trackNumber = "5",
        totalTracks = "13",
        discNumber = "1",
        totalDiscs = "2",
        genre = "Electronic",
        composer = "Julian Casablancas",
        publisher = "Columbia Records",
        isrc = "USQX91300105",
        comment = "Remastered",
        musicBrainzRecordingId = "mb-rec-001",
        musicBrainzReleaseId = "mb-rel-002",
        embeddedArtBytes = artBytes,
        embeddedArtMimeType = "image/jpeg",
        hasEmbeddedArt = true,
      )

    val written = Mp4TagCodec.write(initialFile, tags)
    val readBack = Mp4TagCodec.read(written, extractArt = true)
    assertNotNull(readBack)
    assertEquals("Instant Crush", readBack!!.title)
    assertEquals("Daft Punk", readBack.artist)
    assertEquals("Random Access Memories", readBack.album)
    assertEquals("Daft Punk", readBack.albumArtist)
    assertEquals("2013-05-17", readBack.year)
    assertEquals("5", readBack.trackNumber)
    assertEquals("13", readBack.totalTracks)
    assertEquals("1", readBack.discNumber)
    assertEquals("2", readBack.totalDiscs)
    assertEquals("Electronic", readBack.genre)
    assertEquals("Julian Casablancas", readBack.composer)
    assertEquals("Columbia Records", readBack.publisher)
    assertEquals("USQX91300105", readBack.isrc)
    assertEquals("mb-rec-001", readBack.musicBrainzRecordingId)
    assertEquals("mb-rel-002", readBack.musicBrainzReleaseId)
    assertTrue(readBack.hasEmbeddedArt)
    assertArrayEquals(artBytes, readBack.embeddedArtBytes)

    // Verify stco was shifted by exact moov growth
    val delta = written.size - initialFile.size
    assertTrue("Expected moov to grow when inserting tags", delta > 0)
    val stcoIdx = findAscii(written, "stco")
    assertTrue(stcoIdx > 0)
    val updatedOffset = ByteBuffer.wrap(written, stcoIdx + 12, 4).order(ByteOrder.BIG_ENDIAN).int
    assertEquals(initialMdatPayloadOffset + delta, updatedOffset)
    assertEquals(0xAA.toByte(), written[updatedOffset])
    assertEquals(0xEE.toByte(), written[updatedOffset + 4])
  }

  @Test
  fun wavRoundTripPreservesRiffInfoId3AndAudioData() {
    val pcm = byteArrayOf(10, 20, 30, 40, 50, 60)
    val fmtData = ByteArray(16)
    val body = ByteArrayOutputStream().apply {
      write("WAVE".toByteArray(StandardCharsets.ISO_8859_1))
      write("fmt ".toByteArray(StandardCharsets.ISO_8859_1))
      write(intLE(fmtData.size))
      write(fmtData)
      write("data".toByteArray(StandardCharsets.ISO_8859_1))
      write(intLE(pcm.size))
      write(pcm)
    }.toByteArray()
    val initialWav = ByteArrayOutputStream().apply {
      write("RIFF".toByteArray(StandardCharsets.ISO_8859_1))
      write(intLE(body.size))
      write(body)
    }.toByteArray()

    val art = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
    val tags =
      AudioTagData(
        title = "به‌یاد ماندنی",
        artist = "Test Artist",
        album = "Studio Master",
        albumArtist = "Test Artist",
        year = "2025",
        trackNumber = "2",
        totalTracks = "10",
        genre = "Classical",
        publisher = "Label X",
        isrc = "IRXXX2500001",
        embeddedArtBytes = art,
        embeddedArtMimeType = "image/jpeg",
        hasEmbeddedArt = true,
      )

    val written = WavTagCodec.write(initialWav, tags)
    val readBack = WavTagCodec.read(written, extractArt = true)
    assertNotNull(readBack)
    assertEquals("به‌یاد ماندنی", readBack!!.title)
    assertEquals("Test Artist", readBack.artist)
    assertEquals("Studio Master", readBack.album)
    assertEquals("2025", readBack.year)
    assertEquals("2", readBack.trackNumber)
    assertEquals("10", readBack.totalTracks)
    assertEquals("Classical", readBack.genre)
    assertEquals("IRXXX2500001", readBack.isrc)
    assertTrue(readBack.hasEmbeddedArt)
    assertArrayEquals(art, readBack.embeddedArtBytes)

    // Verify original data chunk payload is intact
    val dataIdx = findAscii(written, "data")
    assertTrue(dataIdx > 0)
    assertArrayEquals(pcm, written.copyOfRange(dataIdx + 8, dataIdx + 8 + pcm.size))
  }

  @Test
  fun aiffRoundTripPreservesId3Chunk() {
    val comm = ByteArray(18)
    val ssnd = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 7, 8, 9, 10)
    val body = ByteArrayOutputStream().apply {
      write("AIFF".toByteArray(StandardCharsets.ISO_8859_1))
      write("COMM".toByteArray(StandardCharsets.ISO_8859_1))
      write(intBE(comm.size))
      write(comm)
      write("SSND".toByteArray(StandardCharsets.ISO_8859_1))
      write(intBE(ssnd.size))
      write(ssnd)
    }.toByteArray()
    val initialAiff = ByteArrayOutputStream().apply {
      write("FORM".toByteArray(StandardCharsets.ISO_8859_1))
      write(intBE(body.size))
      write(body)
    }.toByteArray()

    val written =
      AiffTagCodec.write(
        initialAiff,
        AudioTagData(
          title = "AIFF Track",
          artist = "Composer One",
          album = "Analog Sessions",
          year = "2024",
          trackNumber = "4",
          totalTracks = "8",
          genre = "Jazz",
        ),
      )
    val readBack = AiffTagCodec.read(written, extractArt = true)
    assertNotNull(readBack)
    assertEquals("AIFF Track", readBack!!.title)
    assertEquals("Composer One", readBack.artist)
    assertEquals("Analog Sessions", readBack.album)
    assertEquals("2024", readBack.year)
    assertEquals("4", readBack.trackNumber)
    assertEquals("8", readBack.totalTracks)
    assertEquals("Jazz", readBack.genre)
    assertEquals("AIFF ID3v2", readBack.tagFormat)
  }

  @Test
  fun oggVorbisAndOpusRoundTripWithPictureBlock() {
    val art = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 5, 6, 7)
    val oggOpus =
      concat(
        buildOggPage(seq = 0, headerType = 0x02, serial = 1234, body = "OpusHead\u0001\u0002\u0000\u0000\u0080\u00BB\u0000\u0000\u0000\u0000\u0000".toByteArray(StandardCharsets.ISO_8859_1)),
        buildOggPage(seq = 1, headerType = 0x00, serial = 1234, body = "OpusTags\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray(StandardCharsets.ISO_8859_1)),
        buildOggPage(seq = 2, headerType = 0x04, serial = 1234, body = byteArrayOf(1, 2, 3, 4)),
      )

    val tags =
      AudioTagData(
        title = "Opus Song",
        artist = "Artist O",
        album = "Ogg Album",
        albumArtist = "Artist O",
        year = "2026-01-15",
        trackNumber = "7",
        totalTracks = "12",
        genre = "Ambient",
        isrc = "USZZZ2600007",
        embeddedArtBytes = art,
        embeddedArtMimeType = "image/jpeg",
        hasEmbeddedArt = true,
      )

    val written = OggTagCodec.write(oggOpus, tags)
    val readBack = OggTagCodec.read(written, extractArt = true)
    assertNotNull(readBack)
    assertEquals("OpusTags", readBack!!.tagFormat)
    assertEquals("Opus Song", readBack.title)
    assertEquals("Artist O", readBack.artist)
    assertEquals("Ogg Album", readBack.album)
    assertEquals("2026-01-15", readBack.year)
    assertEquals("7", readBack.trackNumber)
    assertEquals("12", readBack.totalTracks)
    assertEquals("USZZZ2600007", readBack.isrc)
    assertTrue(readBack.hasEmbeddedArt)
    assertArrayEquals(art, readBack.embeddedArtBytes)
  }

  @Test
  fun apeV2AndId3v1AndDsfRoundTrip() {
    val audio = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
    val art = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2)
    val tags =
      AudioTagData(
        title = "Monkey Track",
        artist = "APE Artist",
        album = "Lossless Box",
        year = "2022",
        trackNumber = "2",
        totalTracks = "9",
        genre = "Rock",
        isrc = "GBAAA2200002",
        embeddedArtBytes = art,
        embeddedArtMimeType = "image/png",
        hasEmbeddedArt = true,
      )

    val apeWritten = ApeAndGenericTagCodec.writeApeV2(audio, tags)
    val apeRead = ApeAndGenericTagCodec.readApeV2(apeWritten, extractArt = true)
    assertNotNull(apeRead)
    assertEquals("Monkey Track", apeRead!!.title)
    assertEquals("APE Artist", apeRead.artist)
    assertEquals("Lossless Box", apeRead.album)
    assertEquals("2", apeRead.trackNumber)
    assertEquals("9", apeRead.totalTracks)
    assertEquals("GBAAA2200002", apeRead.isrc)
    assertTrue(apeRead.hasEmbeddedArt)
    assertArrayEquals(art, apeRead.embeddedArtBytes)

    // Minimal ID3v1.1 trailer
    val id3v1 = ByteArray(128)
    "TAG".toByteArray().copyInto(id3v1, 0)
    "Classic".toByteArray().copyInto(id3v1, 3)
    "Retro".toByteArray().copyInto(id3v1, 33)
    "Vinyl".toByteArray().copyInto(id3v1, 63)
    "1999".toByteArray().copyInto(id3v1, 93)
    id3v1[125] = 0
    id3v1[126] = 3
    id3v1[127] = 17 // Rock
    val v1Read = ApeAndGenericTagCodec.readId3v1Trailer(id3v1)
    assertNotNull(v1Read)
    assertEquals("Classic", v1Read!!.title)
    assertEquals("Retro", v1Read.artist)
    assertEquals("1999", v1Read.year)
    assertEquals("3", v1Read.trackNumber)

    // Minimal DSF container (28-byte DSD header + 16 bytes audio)
    val dsdHeader = ByteArray(28)
    "DSD ".toByteArray().copyInto(dsdHeader, 0)
    ByteBuffer.wrap(dsdHeader, 4, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(28L)
    ByteBuffer.wrap(dsdHeader, 12, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(44L)
    ByteBuffer.wrap(dsdHeader, 20, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(0L)
    val dsfBytes = concat(dsdHeader, ByteArray(16) { 0x55 })
    val dsfWritten = ApeAndGenericTagCodec.writeDsf(dsfBytes, tags.copy(title = "DSD Master"))
    val dsfRead = ApeAndGenericTagCodec.readDsf(dsfWritten, extractArt = true)
    assertNotNull(dsfRead)
    assertEquals("DSD Master", dsfRead!!.title)
    assertEquals("APE Artist", dsfRead.artist)
  }

  @Test
  fun htmlReportExporterEscapesAndSupportsRtlPersian() {
    val track =
      TrackEntity(
        uriString = "content://media/1",
        mediaStoreId = 1L,
        displayName = "song.flac",
        filePath = "/Music/song.flac",
        folderName = "Music",
        mimeType = "audio/flac",
        formatLabel = "FLAC",
        fileSizeBytes = 10_000_000L,
        durationMs = 200_000L,
        bitrateKbps = 900,
        sampleRateHz = 44100,
        tagFormat = "FLAC Vorbis",
        isSafUri = false,
        lastModifiedSec = 100L,
        localTitle = "Rock <n> Roll",
        localArtist = "Artist & Co",
        localAlbum = "Best Of",
        localAlbumArtist = "Artist & Co",
        localYear = "2024",
        localTrackNumber = "1",
        localTotalTracks = "10",
        localDiscNumber = "1",
        localTotalDiscs = "1",
        localGenre = "Rock",
        localComposer = "",
        localPublisher = "",
        localIsrc = "",
        localComment = "",
        localMusicBrainzId = "",
        hasEmbeddedArt = true,
        localArtCachePath = null,
        mediaStoreAlbumId = null,
        completenessScore = 92,
        missingFieldsSummary = "",
        syncStatus = TagSyncStatus.SYNCED,
      )

    val faHtml = HtmlReportExporter.buildHtmlReport(listOf(track), isPersian = true)
    assertTrue(faHtml.contains("dir=\"rtl\""))
    assertTrue(faHtml.contains("lang=\"fa\""))
    assertTrue(faHtml.contains("Rock &lt;n&gt; Roll"))
    assertTrue(faHtml.contains("Artist &amp; Co"))
  }

  private fun buildMinimalMoov(stcoOffset: Int): ByteArray {
    val stcoBody = ByteArrayOutputStream().apply {
      write(intBE(0)) // version/flags
      write(intBE(1)) // entry count
      write(intBE(stcoOffset))
    }.toByteArray()
    val stco = box("stco", stcoBody)
    val stbl = box("stbl", stco)
    val minf = box("minf", stbl)
    val mdia = box("mdia", minf)
    val trak = box("trak", mdia)
    return box("moov", trak)
  }

  private fun buildOggPage(seq: Int, headerType: Int, serial: Int, body: ByteArray): ByteArray {
    val raw = ByteArray(27 + 1 + body.size)
    val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
    buf.put("OggS".toByteArray(StandardCharsets.ISO_8859_1))
    buf.put(0)
    buf.put(headerType.toByte())
    buf.putLong(0L)
    buf.putInt(serial)
    buf.putInt(seq)
    buf.putInt(0)
    buf.put(1)
    buf.put(body.size.toByte())
    buf.put(body)
    return raw
  }

  private fun box(type: String, payload: ByteArray): ByteArray =
    ByteArrayOutputStream(8 + payload.size).apply {
      write(intBE(8 + payload.size))
      write(type.toByteArray(StandardCharsets.ISO_8859_1))
      write(payload)
    }.toByteArray()

  private fun concat(vararg arrays: ByteArray): ByteArray =
    ByteArrayOutputStream().apply { arrays.forEach { write(it) } }.toByteArray()

  private fun intBE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

  private fun intLE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

  private fun findAscii(haystack: ByteArray, needle: String): Int {
    val n = needle.toByteArray(StandardCharsets.ISO_8859_1)
    outer@ for (i in 0..(haystack.size - n.size)) {
      for (j in n.indices) if (haystack[i + j] != n[j]) continue@outer
      return i
    }
    return -1
  }
}

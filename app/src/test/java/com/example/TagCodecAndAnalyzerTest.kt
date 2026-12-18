package com.example

import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.data.remote.ServerMetadataCandidate
import com.example.data.tags.AudioTagData
import com.example.data.tags.FlacTagCodec
import com.example.data.tags.Id3TagCodec
import com.example.domain.DiffReason
import com.example.domain.TagField
import com.example.domain.TagSpecAnalyzer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagCodecAndAnalyzerTest {

  @Test
  fun id3v23RoundTripPreservesAllFieldsAndAudioPayload() {
    val fakeMp3Frames = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64, 1, 2, 3, 4)
    val artBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 8, 7)

    val tags =
      AudioTagData(
        title = "Instant Crush",
        artist = "Daft Punk feat. Julian Casablancas",
        album = "Random Access Memories",
        albumArtist = "Daft Punk",
        year = "2013-05-17",
        trackNumber = "5",
        totalTracks = "13",
        discNumber = "1",
        totalDiscs = "1",
        genre = "Electronic",
        composer = "Thomas Bangalter",
        publisher = "Columbia Records",
        isrc = "USQX91300105",
        musicBrainzRecordingId = "mb-rec-123",
        musicBrainzReleaseId = "mb-rel-456",
        embeddedArtBytes = artBytes,
        embeddedArtMimeType = "image/jpeg",
        hasEmbeddedArt = true,
      )

    val out = ByteArrayOutputStream()
    Id3TagCodec.writeMp3WithId3v23(ByteArrayInputStream(fakeMp3Frames), out, tags)
    val written = out.toByteArray()

    // Read back tags
    val readBack = Id3TagCodec.read(ByteArrayInputStream(written), extractArt = true)
    assertNotNull(readBack)
    assertEquals("Instant Crush", readBack!!.title)
    assertEquals("Daft Punk feat. Julian Casablancas", readBack.artist)
    assertEquals("Random Access Memories", readBack.album)
    assertEquals("Daft Punk", readBack.albumArtist)
    assertEquals("2013", readBack.year)
    assertEquals("5", readBack.trackNumber)
    assertEquals("13", readBack.totalTracks)
    assertEquals("1", readBack.discNumber)
    assertEquals("1", readBack.totalDiscs)
    assertEquals("Electronic", readBack.genre)
    assertEquals("Thomas Bangalter", readBack.composer)
    assertEquals("Columbia Records", readBack.publisher)
    assertEquals("USQX91300105", readBack.isrc)
    assertEquals("mb-rec-123", readBack.musicBrainzRecordingId)
    assertEquals("mb-rel-456", readBack.musicBrainzReleaseId)
    assertTrue(readBack.hasEmbeddedArt)
    assertArrayEquals(artBytes, readBack.embeddedArtBytes)

    // Verify fake MP3 audio payload at the end is untouched
    val tail = written.copyOfRange(written.size - fakeMp3Frames.size, written.size)
    assertArrayEquals(fakeMp3Frames, tail)
  }

  @Test
  fun flacRoundTripPreservesVorbisCommentsAndPicture() {
    // Minimal fLaC stream: magic + STREAMINFO (last block) + 4 bytes audio frame
    val streamInfo = ByteArray(34) { 0x10 }
    val initialFlac = ByteArrayOutputStream().apply {
      write("fLaC".toByteArray())
      write(0x80) // isLast=1, type=0 (STREAMINFO)
      write(0x00)
      write(0x00)
      write(34)
      write(streamInfo)
      write(byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x11, 0x22))
    }.toByteArray()

    val artBytes = byteArrayOf(1, 2, 3, 4, 5)
    val tags =
      AudioTagData(
        title = "Giorgio by Moroder",
        artist = "Daft Punk",
        album = "Random Access Memories",
        albumArtist = "Daft Punk",
        year = "2013-05-17",
        trackNumber = "3",
        totalTracks = "13",
        genre = "Electronic",
        publisher = "Columbia",
        isrc = "USQX91300103",
        embeddedArtBytes = artBytes,
        embeddedArtMimeType = "image/jpeg",
        hasEmbeddedArt = true,
      )

    val writtenOut = ByteArrayOutputStream()
    FlacTagCodec.writeFlac(ByteArrayInputStream(initialFlac), writtenOut, tags)
    val written = writtenOut.toByteArray()

    val readBack = FlacTagCodec.read(ByteArrayInputStream(written), extractArt = true)
    assertNotNull(readBack)
    assertEquals("Giorgio by Moroder", readBack!!.title)
    assertEquals("Daft Punk", readBack.artist)
    assertEquals("3", readBack.trackNumber)
    assertEquals("13", readBack.totalTracks)
    assertEquals("2013-05-17", readBack.year)
    assertEquals("Columbia", readBack.publisher)
    assertEquals("USQX91300103", readBack.isrc)
    assertTrue(readBack.hasEmbeddedArt)
    assertArrayEquals(artBytes, readBack.embeddedArtBytes)
  }

  @Test
  fun analyzerDetectsLessDetailedAndMissingServerUpgrades() {
    val incompleteTrack =
      TrackEntity(
        uriString = "content://media/external/audio/media/42",
        mediaStoreId = 42L,
        displayName = "03_giorgio.mp3",
        filePath = "/storage/emulated/0/Music/03_giorgio.mp3",
        folderName = "Music",
        mimeType = "audio/mpeg",
        formatLabel = "MP3",
        fileSizeBytes = 8_000_000L,
        durationMs = 544_000L,
        bitrateKbps = 320,
        sampleRateHz = 44100,
        tagFormat = "ID3v2.3",
        isSafUri = false,
        lastModifiedSec = 1000L,
        localTitle = "giorgio by moroder",
        localArtist = "daft punk",
        localAlbum = "Random Access Memories",
        localAlbumArtist = "",
        localYear = "2013",
        localTrackNumber = "3",
        localTotalTracks = "",
        localDiscNumber = "",
        localTotalDiscs = "",
        localGenre = "Other",
        localComposer = "",
        localPublisher = "",
        localIsrc = "",
        localComment = "",
        localMusicBrainzId = "",
        hasEmbeddedArt = false,
        localArtCachePath = null,
        mediaStoreAlbumId = null,
        completenessScore = 45,
        missingFieldsSummary = "Missing: Album Artist, Genre, Art",
        syncStatus = TagSyncStatus.UNSCANNED,
      )

    val candidate =
      ServerMetadataCandidate(
        source = "MusicBrainz",
        confidence = 97,
        recordingMbid = "rec-1",
        releaseMbid = "rel-1",
        title = "Giorgio by Moroder",
        artist = "Daft Punk",
        album = "Random Access Memories",
        albumArtist = "Daft Punk",
        year = "2013-05-17",
        trackNumber = "3",
        totalTracks = "13",
        discNumber = "1",
        totalDiscs = "1",
        genre = "Electronic",
        publisher = "Columbia",
        isrc = "USQX91300103",
        coverArtUrl = "https://coverartarchive.org/release/rel-1/front-500.jpg",
      )

    val updated = TagSpecAnalyzer.applyCandidateToEntity(incompleteTrack, candidate)
    assertEquals(TagSyncStatus.INCOMPLETE, updated.syncStatus)
    assertTrue(updated.pendingUpgradeCount >= 8)

    val diffs = TagSpecAnalyzer.computeDiffs(updated)
    val yearDiff = diffs.first { it.field == TagField.YEAR }
    assertEquals(DiffReason.LESS_DETAILED, yearDiff.reason)
    assertTrue(yearDiff.selectedForSync)

    val artDiff = diffs.first { it.field == TagField.COVER_ART }
    assertEquals(DiffReason.MISSING, artDiff.reason)
    assertTrue(artDiff.selectedForSync)
  }
}

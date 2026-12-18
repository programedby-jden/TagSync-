package com.example.domain

import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.data.remote.ServerMetadataCandidate
import com.example.data.tags.AudioTagData

enum class TagField(val label: String) {
  TITLE("Title"),
  ARTIST("Artist"),
  ALBUM("Album"),
  ALBUM_ARTIST("Album Artist"),
  YEAR("Release Date"),
  TRACK_NUMBER("Track #"),
  TOTAL_TRACKS("Total Tracks"),
  DISC_NUMBER("Disc #"),
  TOTAL_DISCS("Total Discs"),
  GENRE("Genre"),
  COMPOSER("Composer"),
  PUBLISHER("Record Label"),
  ISRC("ISRC"),
  COVER_ART("Cover Art"),
}

enum class DiffReason {
  MISSING,
  LESS_DETAILED,
  DIFFERENT,
  MATCHES,
}

data class TagFieldDiff(
  val field: TagField,
  val localValue: String,
  val serverValue: String,
  val reason: DiffReason,
  val selectedForSync: Boolean,
)

data class CompletenessReport(
  val score: Int,
  val missingSummary: String,
)

object TagSpecAnalyzer {

  fun evaluateLocalCompleteness(tags: AudioTagData): CompletenessReport {
    val checks =
      listOf(
        "Title" to (tags.title.isNotBlank() && !isFilenameLike(tags.title)),
        "Artist" to isMeaningful(tags.artist),
        "Album" to isMeaningful(tags.album),
        "Album Artist" to isMeaningful(tags.albumArtist),
        "Year" to (tags.year.length >= 4),
        "Track #" to tags.trackNumber.isNotBlank(),
        "Total Tracks" to tags.totalTracks.isNotBlank(),
        "Disc #" to tags.discNumber.isNotBlank(),
        "Genre" to isMeaningful(tags.genre),
        "Label" to tags.publisher.isNotBlank(),
        "ISRC" to tags.isrc.isNotBlank(),
        "Cover Art" to tags.hasEmbeddedArt,
      )

    val weights = listOf(14, 14, 12, 8, 8, 8, 6, 4, 8, 4, 4, 10) // Sum = 100
    var earned = 0
    val missing = mutableListOf<String>()

    checks.forEachIndexed { idx, (label, ok) ->
      if (ok) earned += weights[idx] else missing += label
    }

    val summary =
      when {
        missing.isEmpty() -> "All specification tags present"
        missing.size <= 3 -> "Missing: ${missing.joinToString(", ")}"
        else -> "Missing: ${missing.take(3).joinToString(", ")} +${missing.size - 3} more"
      }

    return CompletenessReport(score = earned.coerceIn(0, 100), missingSummary = summary)
  }

  fun computeDiffs(track: TrackEntity): List<TagFieldDiff> {
    val diffs = mutableListOf<TagFieldDiff>()

    fun addTextDiff(field: TagField, local: String, server: String?) {
      val s = server?.trim().orEmpty()
      val l = local.trim()
      if (s.isBlank() && l.isBlank()) return

      val reason =
        when {
          s.isBlank() -> DiffReason.MATCHES
          !isMeaningful(l) || isFilenameLike(l) -> DiffReason.MISSING
          l.equals(s, ignoreCase = false) -> DiffReason.MATCHES
          isLessDetailed(field, l, s) -> DiffReason.LESS_DETAILED
          else -> DiffReason.DIFFERENT
        }

      diffs +=
        TagFieldDiff(
          field = field,
          localValue = l,
          serverValue = s,
          reason = reason,
          selectedForSync = reason == DiffReason.MISSING || reason == DiffReason.LESS_DETAILED,
        )
    }

    addTextDiff(TagField.TITLE, track.localTitle, track.serverTitle)
    addTextDiff(TagField.ARTIST, track.localArtist, track.serverArtist)
    addTextDiff(TagField.ALBUM, track.localAlbum, track.serverAlbum)
    addTextDiff(TagField.ALBUM_ARTIST, track.localAlbumArtist, track.serverAlbumArtist)
    addTextDiff(TagField.YEAR, track.localYear, track.serverYear)
    addTextDiff(TagField.TRACK_NUMBER, track.localTrackNumber, track.serverTrackNumber)
    addTextDiff(TagField.TOTAL_TRACKS, track.localTotalTracks, track.serverTotalTracks)
    addTextDiff(TagField.DISC_NUMBER, track.localDiscNumber, track.serverDiscNumber)
    addTextDiff(TagField.TOTAL_DISCS, track.localTotalDiscs, track.serverTotalDiscs)
    addTextDiff(TagField.GENRE, track.localGenre, track.serverGenre)
    addTextDiff(TagField.COMPOSER, track.localComposer, track.serverComposer)
    addTextDiff(TagField.PUBLISHER, track.localPublisher, track.serverPublisher)
    addTextDiff(TagField.ISRC, track.localIsrc, track.serverIsrc)

    if (!track.serverCoverArtUrl.isNullOrBlank() || track.hasEmbeddedArt) {
      val artReason =
        when {
          !track.hasEmbeddedArt && !track.serverCoverArtUrl.isNullOrBlank() -> DiffReason.MISSING
          else -> DiffReason.MATCHES
        }
      diffs +=
        TagFieldDiff(
          field = TagField.COVER_ART,
          localValue = if (track.hasEmbeddedArt) "Embedded Cover" else "None",
          serverValue = if (!track.serverCoverArtUrl.isNullOrBlank()) "Server Artwork Ready" else "",
          reason = artReason,
          selectedForSync = artReason == DiffReason.MISSING,
        )
    }

    return diffs
  }

  fun applyCandidateToEntity(
    track: TrackEntity,
    candidate: ServerMetadataCandidate,
  ): TrackEntity {
    val updated =
      track.copy(
        serverMatchSource = candidate.source,
        serverConfidence = candidate.confidence,
        serverRecordingMbid = candidate.recordingMbid.ifBlank { null },
        serverReleaseMbid = candidate.releaseMbid.ifBlank { null },
        serverTitle = candidate.title.ifBlank { null },
        serverArtist = candidate.artist.ifBlank { null },
        serverAlbum = candidate.album.ifBlank { null },
        serverAlbumArtist = candidate.albumArtist.ifBlank { null },
        serverYear = candidate.year.ifBlank { null },
        serverTrackNumber = candidate.trackNumber.ifBlank { null },
        serverTotalTracks = candidate.totalTracks.ifBlank { null },
        serverDiscNumber = candidate.discNumber.ifBlank { null },
        serverTotalDiscs = candidate.totalDiscs.ifBlank { null },
        serverGenre = candidate.genre.ifBlank { null },
        serverComposer = candidate.composer.ifBlank { null },
        serverPublisher = candidate.publisher.ifBlank { null },
        serverIsrc = candidate.isrc.ifBlank { null },
        serverCoverArtUrl = candidate.coverArtUrl,
        lastAuditedAt = System.currentTimeMillis(),
      )

    val diffs = computeDiffs(updated)
    val upgradeCount =
      diffs.count { it.reason == DiffReason.MISSING || it.reason == DiffReason.LESS_DETAILED }

    val status =
      if (upgradeCount > 0) TagSyncStatus.INCOMPLETE
      else TagSyncStatus.SYNCED

    return updated.copy(
      pendingUpgradeCount = upgradeCount,
      syncStatus = status,
      statusMessage =
        if (upgradeCount > 0) "$upgradeCount tag upgrades available from ${candidate.source}"
        else "Matches ${candidate.source} specification",
    )
  }

  fun buildMergedTags(
    track: TrackEntity,
    selectedFields: Set<TagField>,
    customOverrides: Map<TagField, String> = emptyMap(),
  ): AudioTagData {
    fun pick(field: TagField, local: String, server: String?): String {
      customOverrides[field]?.let { return it.trim() }
      val s = server?.trim().orEmpty()
      return if (field in selectedFields && s.isNotBlank()) s else local.trim()
    }

    return AudioTagData(
      title = pick(TagField.TITLE, track.localTitle, track.serverTitle),
      artist = pick(TagField.ARTIST, track.localArtist, track.serverArtist),
      album = pick(TagField.ALBUM, track.localAlbum, track.serverAlbum),
      albumArtist = pick(TagField.ALBUM_ARTIST, track.localAlbumArtist, track.serverAlbumArtist),
      year = pick(TagField.YEAR, track.localYear, track.serverYear),
      trackNumber = pick(TagField.TRACK_NUMBER, track.localTrackNumber, track.serverTrackNumber),
      totalTracks = pick(TagField.TOTAL_TRACKS, track.localTotalTracks, track.serverTotalTracks),
      discNumber = pick(TagField.DISC_NUMBER, track.localDiscNumber, track.serverDiscNumber),
      totalDiscs = pick(TagField.TOTAL_DISCS, track.localTotalDiscs, track.serverTotalDiscs),
      genre = pick(TagField.GENRE, track.localGenre, track.serverGenre),
      composer = pick(TagField.COMPOSER, track.localComposer, track.serverComposer),
      publisher = pick(TagField.PUBLISHER, track.localPublisher, track.serverPublisher),
      isrc = pick(TagField.ISRC, track.localIsrc, track.serverIsrc),
      comment = track.localComment,
      musicBrainzRecordingId =
        track.serverRecordingMbid ?: track.localMusicBrainzId,
      musicBrainzReleaseId = track.serverReleaseMbid.orEmpty(),
      hasEmbeddedArt = track.hasEmbeddedArt || TagField.COVER_ART in selectedFields,
      tagFormat = track.tagFormat,
    )
  }

  private fun isLessDetailed(field: TagField, local: String, server: String): Boolean {
    if (local.equals(server, ignoreCase = true) && local != server) {
      // e.g., all lowercase "daft punk" vs "Daft Punk"
      return local == local.lowercase() || local == local.uppercase()
    }
    return when (field) {
      TagField.YEAR -> server.length > local.length && server.startsWith(local.take(4))
      TagField.TITLE, TagField.ALBUM, TagField.ARTIST, TagField.ALBUM_ARTIST -> {
        (server.length > local.length + 2 && server.contains(local, ignoreCase = true)) ||
          local.contains("_")
      }
      TagField.GENRE -> {
        local.equals("Other", ignoreCase = true) ||
          local.equals("Music", ignoreCase = true) ||
          (server.length > local.length && server.contains(local, ignoreCase = true))
      }
      else -> false
    }
  }

  private fun isMeaningful(value: String): Boolean {
    val v = value.trim()
    return v.isNotBlank() &&
      !v.equals("<unknown>", ignoreCase = true) &&
      !v.equals("unknown", ignoreCase = true) &&
      !v.equals("unknown artist", ignoreCase = true) &&
      !v.equals("unknown album", ignoreCase = true) &&
      !v.equals("null", ignoreCase = true)
  }

  private fun isFilenameLike(value: String): Boolean {
    val v = value.trim()
    return v.endsWith(".mp3", ignoreCase = true) ||
      v.endsWith(".flac", ignoreCase = true) ||
      v.endsWith(".m4a", ignoreCase = true) ||
      v.contains("_") && !v.contains(" ") ||
      Regex("""^\d{1,2}\s*[-_.]\s*.+""").matches(v)
  }
}

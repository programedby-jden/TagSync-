package com.example.domain

import android.net.Uri
import com.example.data.local.TagSyncPreferences
import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackDao
import com.example.data.local.TrackEntity
import com.example.data.remote.MetadataServerRepository
import com.example.data.remote.ServerMetadataCandidate
import com.example.data.tags.AudioFileTagManager
import com.example.data.tags.AudioTagData
import com.example.data.tags.TagWriteResult
import kotlinx.coroutines.flow.Flow

class TagSyncRepository(
  private val trackDao: TrackDao,
  private val scanner: DeviceMusicScanner,
  private val serverRepo: MetadataServerRepository,
  private val tagManager: AudioFileTagManager,
  private val preferences: TagSyncPreferences,
) {

  val tracksFlow: Flow<List<TrackEntity>> = trackDao.observeAllTracks()

  fun observeTrack(uriString: String): Flow<TrackEntity?> = trackDao.observeTrack(uriString)

  suspend fun scanDeviceLibrary(
    hasMediaPermission: Boolean,
    safFolderUris: Set<String>,
    onProgress: (Int, Int) -> Unit = { _, _ -> },
  ): Int {
    val existing = trackDao.getAllTracksSnapshot().associateBy { it.uriString }
    val scanned = scanner.scanDeviceLibrary(hasMediaPermission, safFolderUris, existing, onProgress)
    if (scanned.isNotEmpty()) {
      trackDao.upsertTracks(scanned)
      trackDao.deleteTracksNotIn(scanned.map { it.uriString })
    } else if (hasMediaPermission || safFolderUris.isNotEmpty()) {
      trackDao.clearAll()
    }
    preferences.setLastScanAt(System.currentTimeMillis())
    return scanned.size
  }

  suspend fun auditTrackAgainstServers(track: TrackEntity): TrackEntity {
    val searchResult = serverRepo.searchCandidates(track)
    val candidates = searchResult.getOrNull()
    if (candidates == null) {
      val failed =
        track.copy(
          syncStatus = TagSyncStatus.ERROR,
          statusMessage = searchResult.exceptionOrNull()?.message ?: "Metadata server unreachable",
          lastAuditedAt = System.currentTimeMillis(),
        )
      trackDao.updateTrack(failed)
      return failed
    }

    val best = candidates.firstOrNull { it.confidence >= 45 }
    if (best == null) {
      val unmatched =
        track.copy(
          syncStatus = TagSyncStatus.NO_MATCH,
          statusMessage = "No confident match found — try manual server search",
          lastAuditedAt = System.currentTimeMillis(),
        )
      trackDao.updateTrack(unmatched)
      return unmatched
    }

    val enriched = serverRepo.enrichCandidate(best)
    val updated = TagSpecAnalyzer.applyCandidateToEntity(track, enriched)
    trackDao.updateTrack(updated)
    return updated
  }

  suspend fun searchServerCandidates(
    track: TrackEntity,
    customQuery: String? = null,
  ): Result<List<ServerMetadataCandidate>> = serverRepo.searchCandidates(track, customQuery)

  suspend fun selectCandidateForTrack(
    track: TrackEntity,
    candidate: ServerMetadataCandidate,
  ): TrackEntity {
    val enriched = serverRepo.enrichCandidate(candidate)
    val updated = TagSpecAnalyzer.applyCandidateToEntity(track, enriched)
    trackDao.updateTrack(updated)
    return updated
  }

  suspend fun writeAndSyncTags(
    track: TrackEntity,
    mergedTags: AudioTagData,
    coverArtUrlToDownload: String?,
  ): Pair<TagWriteResult, TrackEntity> {
    val artBytes =
      if (!coverArtUrlToDownload.isNullOrBlank()) {
        serverRepo.downloadCoverArt(coverArtUrlToDownload)
      } else {
        null
      }

    val tagsWithArt =
      if (artBytes != null && artBytes.isNotEmpty()) {
        mergedTags.copy(
          embeddedArtBytes = artBytes,
          embeddedArtMimeType = "image/jpeg",
          hasEmbeddedArt = true,
        )
      } else {
        mergedTags
      }

    val writeResult =
      tagManager.writeTagsToUri(
        uri = Uri.parse(track.uriString),
        fileName = track.displayName,
        mimeType = track.mimeType,
        filePath = track.filePath,
        tags = tagsWithArt,
      )

    if (writeResult is TagWriteResult.Success) {
      val cachedPath =
        if (artBytes != null && artBytes.isNotEmpty()) {
          tagManager.saveArtToCache(track.uriString, artBytes)
        } else {
          track.localArtCachePath
        }

      val refreshedEntity =
        track.copy(
          tagFormat = writeResult.updatedFormat,
          localTitle = tagsWithArt.title,
          localArtist = tagsWithArt.artist,
          localAlbum = tagsWithArt.album,
          localAlbumArtist = tagsWithArt.albumArtist,
          localYear = tagsWithArt.year,
          localTrackNumber = tagsWithArt.trackNumber,
          localTotalTracks = tagsWithArt.totalTracks,
          localDiscNumber = tagsWithArt.discNumber,
          localTotalDiscs = tagsWithArt.totalDiscs,
          localGenre = tagsWithArt.genre,
          localComposer = tagsWithArt.composer,
          localPublisher = tagsWithArt.publisher,
          localIsrc = tagsWithArt.isrc,
          localComment = tagsWithArt.comment,
          localMusicBrainzId = tagsWithArt.musicBrainzRecordingId,
          hasEmbeddedArt = tagsWithArt.hasEmbeddedArt,
          localArtCachePath = cachedPath,
          lastModifiedSec = System.currentTimeMillis() / 1000L,
          lastSyncedAt = System.currentTimeMillis(),
        )

      val report = TagSpecAnalyzer.evaluateLocalCompleteness(tagsWithArt)
      val remainingDiffs =
        TagSpecAnalyzer.computeDiffs(refreshedEntity)
          .count { it.reason == DiffReason.MISSING || it.reason == DiffReason.LESS_DETAILED }

      val finalEntity =
        refreshedEntity.copy(
          completenessScore = report.score,
          missingFieldsSummary = report.missingSummary,
          pendingUpgradeCount = remainingDiffs,
          syncStatus = if (remainingDiffs == 0) TagSyncStatus.SYNCED else TagSyncStatus.INCOMPLETE,
          statusMessage =
            if (writeResult.wroteFileBytes) "Synchronized ${writeResult.updatedFormat} tags to file"
            else "Updated MediaStore library record",
        )
      trackDao.updateTrack(finalEntity)
      return writeResult to finalEntity
    }

    if (writeResult is TagWriteResult.Failure) {
      val errored =
        track.copy(
          syncStatus = TagSyncStatus.ERROR,
          statusMessage = writeResult.reason,
        )
      trackDao.updateTrack(errored)
      return writeResult to errored
    }

    return writeResult to track
  }
}

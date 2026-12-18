package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TagSyncStatus {
  UNSCANNED,
  INCOMPLETE,
  SYNCED,
  NO_MATCH,
  ERROR,
}

@Entity(tableName = "tracks")
data class TrackEntity(
  @PrimaryKey val uriString: String,
  val mediaStoreId: Long?,
  val displayName: String,
  val filePath: String,
  val folderName: String,
  val mimeType: String,
  val formatLabel: String,
  val fileSizeBytes: Long,
  val durationMs: Long,
  val bitrateKbps: Int,
  val sampleRateHz: Int,
  val tagFormat: String,
  val isSafUri: Boolean,
  val lastModifiedSec: Long,

  // Local tags currently stored on file / MediaStore
  val localTitle: String,
  val localArtist: String,
  val localAlbum: String,
  val localAlbumArtist: String,
  val localYear: String,
  val localTrackNumber: String,
  val localTotalTracks: String,
  val localDiscNumber: String,
  val localTotalDiscs: String,
  val localGenre: String,
  val localComposer: String,
  val localPublisher: String,
  val localIsrc: String,
  val localComment: String,
  val localMusicBrainzId: String,
  val hasEmbeddedArt: Boolean,
  val localArtCachePath: String?,
  val mediaStoreAlbumId: Long?,

  // Completeness & audit metrics
  val completenessScore: Int,
  val missingFieldsSummary: String,
  val syncStatus: TagSyncStatus,
  val statusMessage: String? = null,

  // Matched Server Specification (JSON or structured fields)
  val serverMatchSource: String? = null,
  val serverConfidence: Int = 0,
  val serverRecordingMbid: String? = null,
  val serverReleaseMbid: String? = null,
  val serverTitle: String? = null,
  val serverArtist: String? = null,
  val serverAlbum: String? = null,
  val serverAlbumArtist: String? = null,
  val serverYear: String? = null,
  val serverTrackNumber: String? = null,
  val serverTotalTracks: String? = null,
  val serverDiscNumber: String? = null,
  val serverTotalDiscs: String? = null,
  val serverGenre: String? = null,
  val serverComposer: String? = null,
  val serverPublisher: String? = null,
  val serverIsrc: String? = null,
  val serverCoverArtUrl: String? = null,
  val pendingUpgradeCount: Int = 0,
  val lastAuditedAt: Long = 0L,
  val lastSyncedAt: Long = 0L,
)

package com.example.domain

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.data.local.TagSyncStatus
import com.example.data.local.TrackEntity
import com.example.data.tags.AudioFileTagManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DeviceMusicScanner(
  private val context: Context,
  private val tagManager: AudioFileTagManager,
) {

  data class DiscoveredAudio(
    val uri: Uri,
    val mediaStoreId: Long?,
    val displayName: String,
    val filePath: String,
    val folderName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val lastModifiedSec: Long,
    val isSafUri: Boolean,
    val mediaStoreAlbumId: Long?,
    val msTitle: String,
    val msArtist: String,
    val msAlbum: String,
    val msAlbumArtist: String,
    val msYear: String,
    val msTrack: String,
    val msGenre: String,
    val msComposer: String,
  )

  suspend fun scanDeviceLibrary(
    hasMediaPermission: Boolean,
    safFolderUris: Set<String>,
    existingTracks: Map<String, TrackEntity>,
    onProgress: (scanned: Int, total: Int) -> Unit = { _, _ -> },
  ): List<TrackEntity> =
    withContext(Dispatchers.IO) {
      val discovered = mutableListOf<DiscoveredAudio>()
      val seenKeys = mutableSetOf<String>()

      if (hasMediaPermission) {
        queryMediaStoreAudio().forEach { item ->
          val dedupeKey = "${item.displayName.lowercase()}_${item.fileSizeBytes}"
          if (seenKeys.add(dedupeKey)) {
            discovered += item
          }
        }
      }

      safFolderUris.forEach { treeUriStr ->
        runCatching {
          val treeUri = Uri.parse(treeUriStr)
          querySafTreeAudio(treeUri).forEach { item ->
            val dedupeKey = "${item.displayName.lowercase()}_${item.fileSizeBytes}"
            if (seenKeys.add(dedupeKey)) {
              discovered += item
            }
          }
        }
      }

      val total = discovered.size
      val results = ArrayList<TrackEntity>(total)

      discovered.forEachIndexed { index, item ->
        onProgress(index + 1, total)
        val uriKey = item.uri.toString()
        val existing = existingTracks[uriKey]

        // Reuse existing record if file hasn't changed on disk since last scan
        if (existing != null && existing.lastModifiedSec == item.lastModifiedSec && existing.lastModifiedSec > 0L) {
          results += existing
        } else {
          val read =
            tagManager.readTagsFromUri(
              uri = item.uri,
              fileName = item.displayName,
              mimeType = item.mimeType,
              fallbackTitle = item.msTitle,
              fallbackArtist = item.msArtist,
              fallbackAlbum = item.msAlbum,
              fallbackAlbumArtist = item.msAlbumArtist,
              fallbackYear = item.msYear,
              fallbackTrack = item.msTrack,
              fallbackGenre = item.msGenre,
              fallbackComposer = item.msComposer,
              fallbackDurationMs = item.durationMs,
            )

          val report = TagSpecAnalyzer.evaluateLocalCompleteness(read.tags)
          val ext = item.displayName.substringAfterLast('.', "AUDIO").uppercase()

          val entity =
            TrackEntity(
              uriString = uriKey,
              mediaStoreId = item.mediaStoreId,
              displayName = item.displayName,
              filePath = item.filePath,
              folderName = item.folderName,
              mimeType = item.mimeType,
              formatLabel = ext,
              fileSizeBytes = item.fileSizeBytes,
              durationMs = read.durationMs,
              bitrateKbps = read.bitrateKbps,
              sampleRateHz = read.sampleRateHz,
              tagFormat = read.tags.tagFormat,
              isSafUri = item.isSafUri,
              lastModifiedSec = item.lastModifiedSec,
              localTitle = read.tags.title.ifBlank { item.displayName.substringBeforeLast('.') },
              localArtist = read.tags.artist,
              localAlbum = read.tags.album,
              localAlbumArtist = read.tags.albumArtist,
              localYear = read.tags.year,
              localTrackNumber = read.tags.trackNumber,
              localTotalTracks = read.tags.totalTracks,
              localDiscNumber = read.tags.discNumber,
              localTotalDiscs = read.tags.totalDiscs,
              localGenre = read.tags.genre,
              localComposer = read.tags.composer,
              localPublisher = read.tags.publisher,
              localIsrc = read.tags.isrc,
              localComment = read.tags.comment,
              localMusicBrainzId = read.tags.musicBrainzRecordingId,
              hasEmbeddedArt = read.tags.hasEmbeddedArt,
              localArtCachePath = read.cachedArtPath,
              mediaStoreAlbumId = item.mediaStoreAlbumId,
              completenessScore = report.score,
              missingFieldsSummary = report.missingSummary,
              syncStatus =
                existing?.syncStatus
                  ?: if (report.score < 95) TagSyncStatus.UNSCANNED else TagSyncStatus.SYNCED,
              statusMessage = existing?.statusMessage,
              serverMatchSource = existing?.serverMatchSource,
              serverConfidence = existing?.serverConfidence ?: 0,
              serverRecordingMbid = existing?.serverRecordingMbid,
              serverReleaseMbid = existing?.serverReleaseMbid,
              serverTitle = existing?.serverTitle,
              serverArtist = existing?.serverArtist,
              serverAlbum = existing?.serverAlbum,
              serverAlbumArtist = existing?.serverAlbumArtist,
              serverYear = existing?.serverYear,
              serverTrackNumber = existing?.serverTrackNumber,
              serverTotalTracks = existing?.serverTotalTracks,
              serverDiscNumber = existing?.serverDiscNumber,
              serverTotalDiscs = existing?.serverTotalDiscs,
              serverGenre = existing?.serverGenre,
              serverComposer = existing?.serverComposer,
              serverPublisher = existing?.serverPublisher,
              serverIsrc = existing?.serverIsrc,
              serverCoverArtUrl = existing?.serverCoverArtUrl,
              pendingUpgradeCount = existing?.pendingUpgradeCount ?: 0,
              lastAuditedAt = existing?.lastAuditedAt ?: 0L,
              lastSyncedAt = existing?.lastSyncedAt ?: 0L,
            )
          results += entity
        }
      }

      results
    }

  private fun queryMediaStoreAudio(): List<DiscoveredAudio> {
    val list = mutableListOf<DiscoveredAudio>()
    val collection =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
      } else {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
      }

    val projection =
      mutableListOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.MIME_TYPE,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATE_MODIFIED,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.YEAR,
        MediaStore.Audio.Media.TRACK,
        MediaStore.Audio.Media.COMPOSER,
      ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          add(MediaStore.Audio.Media.ALBUM_ARTIST)
          add(MediaStore.Audio.Media.GENRE)
        }
      }.toTypedArray()

    // Include music tracks & common audio files >= 5 seconds to capture all tracks while skipping UI clicks
    val selection =
      "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 5000)"

    context.contentResolver
      .query(collection, projection, selection, null, "${MediaStore.Audio.Media.TITLE} ASC")
      ?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
        val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
        val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
        val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
        val modCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
        val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
        val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
        val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
        val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
        val yearCol = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
        val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
        val composerCol = cursor.getColumnIndex(MediaStore.Audio.Media.COMPOSER)
        val albumArtistCol =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
          } else -1
        val genreCol =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
          } else -1

        while (cursor.moveToNext()) {
          val id = cursor.getLong(idCol)
          val displayName = cursor.getString(nameCol).orEmpty()
          if (displayName.isBlank()) continue
          val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
          val folder = path.substringBeforeLast('/', "").substringAfterLast('/', "Music")
          val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else "audio/*"
          val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
          val duration = if (durCol >= 0) cursor.getLong(durCol) else 0L
          val modSec = if (modCol >= 0) cursor.getLong(modCol) else 0L
          val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else null
          val rawTrack = if (trackCol >= 0) cursor.getInt(trackCol) else 0
          val normalizedTrack = if (rawTrack > 0) (rawTrack % 1000).toString() else ""
          val rawYear = if (yearCol >= 0) cursor.getInt(yearCol) else 0

          list +=
            DiscoveredAudio(
              uri = ContentUris.withAppendedId(collection, id),
              mediaStoreId = id,
              displayName = displayName,
              filePath = path,
              folderName = folder.ifBlank { "Music" },
              mimeType = mime,
              fileSizeBytes = size,
              durationMs = duration,
              lastModifiedSec = modSec,
              isSafUri = false,
              mediaStoreAlbumId = albumId,
              msTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else "",
              msArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else "",
              msAlbum = if (albumCol >= 0) cursor.getString(albumCol).orEmpty() else "",
              msAlbumArtist =
                if (albumArtistCol >= 0) cursor.getString(albumArtistCol).orEmpty() else "",
              msYear = if (rawYear > 0) rawYear.toString() else "",
              msTrack = normalizedTrack,
              msGenre = if (genreCol >= 0) cursor.getString(genreCol).orEmpty() else "",
              msComposer = if (composerCol >= 0) cursor.getString(composerCol).orEmpty() else "",
            )
        }
      }
    return list
  }

  private fun querySafTreeAudio(treeUri: Uri): List<DiscoveredAudio> {
    val results = mutableListOf<DiscoveredAudio>()
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val queue = ArrayDeque<Pair<String, String>>()
    queue.add(rootDocId to "Selected Folder")

    val supportedExt = com.example.data.tags.AudioFormatDetector.KNOWN_AUDIO_EXTENSIONS

    while (queue.isNotEmpty()) {
      val (parentDocId, folderName) = queue.removeFirst()
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
      val projection =
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_SIZE,
          DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        val docIdCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

        while (cursor.moveToNext()) {
          val docId = cursor.getString(docIdCol)
          val name = cursor.getString(nameCol).orEmpty()
          val mime = cursor.getString(mimeCol).orEmpty()

          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            queue.add(docId to name)
          } else {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (mime.startsWith("audio/") || ext in supportedExt) {
              val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
              val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
              val modMs = if (modCol >= 0) cursor.getLong(modCol) else 0L
              results +=
                DiscoveredAudio(
                  uri = docUri,
                  mediaStoreId = null,
                  displayName = name,
                  filePath = "$folderName/$name",
                  folderName = folderName,
                  mimeType = mime,
                  fileSizeBytes = size,
                  durationMs = 0L,
                  lastModifiedSec = modMs / 1000L,
                  isSafUri = true,
                  mediaStoreAlbumId = null,
                  msTitle = "",
                  msArtist = "",
                  msAlbum = "",
                  msAlbumArtist = "",
                  msYear = "",
                  msTrack = "",
                  msGenre = "",
                  msComposer = "",
                )
            }
          }
        }
      }
    }

    return results
  }
}

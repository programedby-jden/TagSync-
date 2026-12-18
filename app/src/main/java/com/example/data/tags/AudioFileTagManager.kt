package com.example.data.tags

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AudioFileTagManager(private val context: Context) {

  private val coversDir = File(context.cacheDir, "covers").apply { mkdirs() }
  private val stagingDir = File(context.cacheDir, "staging").apply { mkdirs() }

  companion object {
    // Safety ceiling for full-container byte-array codecs (MP4, WAV, AIFF, OGG, APE, DSF)
    private const val MAX_IN_MEMORY_BYTES = 128L * 1024L * 1024L
  }

  data class ReadTagResult(
    val tags: AudioTagData,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val durationMs: Long,
    val cachedArtPath: String?,
  )

  suspend fun readTagsFromUri(
    uri: Uri,
    fileName: String,
    mimeType: String,
    fallbackTitle: String = "",
    fallbackArtist: String = "",
    fallbackAlbum: String = "",
    fallbackAlbumArtist: String = "",
    fallbackYear: String = "",
    fallbackTrack: String = "",
    fallbackGenre: String = "",
    fallbackComposer: String = "",
    fallbackDurationMs: Long = 0L,
  ): ReadTagResult =
    withContext(Dispatchers.IO) {
      val header = readHeaderBytes(uri, 128)
      val detectedFormat = AudioFormatDetector.detect(header, fileName, mimeType)

      val codecTags: AudioTagData? =
        runCatching {
          when (detectedFormat) {
            AudioContainerFormat.MP3,
            AudioContainerFormat.AAC_ADTS,
            AudioContainerFormat.GENERIC_ID3 -> {
              val id3v2 =
                context.contentResolver.openInputStream(uri)?.use { stream ->
                  Id3TagCodec.read(stream, extractArt = true)
                }
              if (id3v2 != null && (id3v2.title.isNotBlank() || id3v2.artist.isNotBlank())) {
                id3v2
              } else {
                // Check ID3v1 / APEv2 trailers as fallback
                readTailBytes(uri, 1024)?.let { tail ->
                  ApeAndGenericTagCodec.readId3v1Trailer(tail)
                    ?: ApeAndGenericTagCodec.readApeV2(tail, extractArt = true)
                } ?: id3v2
              }
            }
            AudioContainerFormat.FLAC -> {
              context.contentResolver.openInputStream(uri)?.use { stream ->
                FlacTagCodec.read(stream, extractArt = true)
              }
            }
            AudioContainerFormat.MP4 -> {
              readBytesIfWithinLimit(uri)?.let { Mp4TagCodec.read(it, extractArt = true) }
            }
            AudioContainerFormat.WAV -> {
              readBytesIfWithinLimit(uri)?.let { WavTagCodec.read(it, extractArt = true) }
            }
            AudioContainerFormat.AIFF -> {
              readBytesIfWithinLimit(uri)?.let { AiffTagCodec.read(it, extractArt = true) }
            }
            AudioContainerFormat.OGG_VORBIS,
            AudioContainerFormat.OGG_OPUS,
            AudioContainerFormat.OGG_SPEEX -> {
              readBytesIfWithinLimit(uri)?.let { OggTagCodec.read(it, extractArt = true) }
            }
            AudioContainerFormat.DSF -> {
              readBytesIfWithinLimit(uri)?.let { ApeAndGenericTagCodec.readDsf(it, extractArt = true) }
            }
            AudioContainerFormat.APE_FAMILY,
            AudioContainerFormat.GENERIC_APEV2,
            AudioContainerFormat.UNKNOWN_MEDIA -> {
              readTailBytes(uri, 512 * 1024)?.let { tail ->
                ApeAndGenericTagCodec.readApeV2(tail, extractArt = true)
                  ?: ApeAndGenericTagCodec.readId3v1Trailer(tail)
              }
                ?: context.contentResolver.openInputStream(uri)?.use { stream ->
                  Id3TagCodec.read(stream, extractArt = true)
                }
            }
          }
        }.getOrNull()

      var retrieverTitle = ""
      var retrieverArtist = ""
      var retrieverAlbum = ""
      var retrieverAlbumArtist = ""
      var retrieverYear = ""
      var retrieverTrack = ""
      var retrieverDisc = ""
      var retrieverGenre = ""
      var retrieverComposer = ""
      var retrieverDuration = fallbackDurationMs
      var bitrateKbps = 0
      var sampleRateHz = 0
      var retrieverArt: ByteArray? = null

      val retriever = MediaMetadataRetriever()
      runCatching {
        retriever.setDataSource(context, uri)
        retrieverTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
        retrieverArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
        retrieverAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
        retrieverAlbumArtist =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).orEmpty()
        retrieverYear = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR).orEmpty()
        if (retrieverYear.isBlank()) {
          retrieverYear = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE).orEmpty()
        }
        retrieverTrack =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).orEmpty()
        retrieverDisc =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER).orEmpty()
        retrieverGenre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty()
        retrieverComposer =
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER).orEmpty()
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
          if (it > 0) retrieverDuration = it
        }
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.let {
          bitrateKbps = it / 1000
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()?.let {
            sampleRateHz = it
          }
        }
        if (codecTags?.embeddedArtBytes == null) {
          retrieverArt = retriever.embeddedPicture
        }
      }
      runCatching { retriever.release() }

      val trackPair = parseSlash(retrieverTrack)
      val discPair = parseSlash(retrieverDisc)
      val fallbackTrackPair = parseSlash(fallbackTrack)

      val artBytes = codecTags?.embeddedArtBytes ?: retrieverArt
      val hasArt = codecTags?.hasEmbeddedArt == true || (artBytes != null && artBytes.isNotEmpty())
      val cachedArtPath =
        if (artBytes != null && artBytes.isNotEmpty()) {
          saveArtToCache(uri.toString(), artBytes)
        } else {
          null
        }

      val resolvedTags =
        AudioTagData(
          title = firstNonGeneric(codecTags?.title, retrieverTitle, fallbackTitle),
          artist = firstNonGeneric(codecTags?.artist, retrieverArtist, fallbackArtist),
          album = firstNonGeneric(codecTags?.album, retrieverAlbum, fallbackAlbum),
          albumArtist =
            firstNonGeneric(codecTags?.albumArtist, retrieverAlbumArtist, fallbackAlbumArtist),
          year = firstNonBlank(codecTags?.year, retrieverYear, fallbackYear),
          trackNumber =
            firstNonBlank(codecTags?.trackNumber, trackPair.first, fallbackTrackPair.first),
          totalTracks =
            firstNonBlank(codecTags?.totalTracks, trackPair.second, fallbackTrackPair.second),
          discNumber = firstNonBlank(codecTags?.discNumber, discPair.first),
          totalDiscs = firstNonBlank(codecTags?.totalDiscs, discPair.second),
          genre = firstNonGeneric(codecTags?.genre, retrieverGenre, fallbackGenre),
          composer = firstNonGeneric(codecTags?.composer, retrieverComposer, fallbackComposer),
          publisher = codecTags?.publisher.orEmpty(),
          isrc = codecTags?.isrc.orEmpty(),
          comment = codecTags?.comment.orEmpty(),
          musicBrainzRecordingId = codecTags?.musicBrainzRecordingId.orEmpty(),
          musicBrainzReleaseId = codecTags?.musicBrainzReleaseId.orEmpty(),
          embeddedArtBytes = null,
          embeddedArtMimeType = codecTags?.embeddedArtMimeType,
          hasEmbeddedArt = hasArt,
          tagFormat = codecTags?.tagFormat?.ifBlank { detectedFormat.tagSpecName } ?: detectedFormat.tagSpecName,
        )

      ReadTagResult(
        tags = resolvedTags,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz,
        durationMs = retrieverDuration,
        cachedArtPath = cachedArtPath,
      )
    }

  suspend fun writeTagsToUri(
    uri: Uri,
    fileName: String,
    mimeType: String,
    filePath: String,
    tags: AudioTagData,
  ): TagWriteResult =
    withContext(Dispatchers.IO) {
      val header = readHeaderBytes(uri, 128)
      val detectedFormat = AudioFormatDetector.detect(header, fileName, mimeType)

      // Preserve existing embedded art if caller didn't supply new art bytes
      val finalTags =
        if (tags.embeddedArtBytes == null && tags.hasEmbeddedArt) {
          val existingArt = loadCachedArtBytes(uri.toString())
          tags.copy(embeddedArtBytes = existingArt, embeddedArtMimeType = "image/jpeg")
        } else {
          tags
        }

      if (finalTags.embeddedArtBytes != null && finalTags.embeddedArtBytes.isNotEmpty()) {
        saveArtToCache(uri.toString(), finalTags.embeddedArtBytes)
      }

      val stagedFile = File(stagingDir, "staged_${System.currentTimeMillis()}_${hashKey(uri.toString())}")
      try {
        var wroteBinaryFile = false
        var updatedFormatName = detectedFormat.tagSpecName

        when (detectedFormat) {
          AudioContainerFormat.MP3,
          AudioContainerFormat.AAC_ADTS,
          AudioContainerFormat.GENERIC_ID3 -> {
            context.contentResolver.openInputStream(uri)?.use { input ->
              FileOutputStream(stagedFile).use { output ->
                Id3TagCodec.writeMp3WithId3v23(input, output, finalTags)
              }
            } ?: return@withContext TagWriteResult.Failure("Unable to open audio file for reading.")
            wroteBinaryFile = true
            updatedFormatName = if (detectedFormat == AudioContainerFormat.AAC_ADTS) "ID3v2 + ADTS" else "ID3v2.3"
          }

          AudioContainerFormat.FLAC -> {
            context.contentResolver.openInputStream(uri)?.use { input ->
              FileOutputStream(stagedFile).use { output ->
                FlacTagCodec.writeFlac(input, output, finalTags)
              }
            } ?: return@withContext TagWriteResult.Failure("Unable to open FLAC file for reading.")
            wroteBinaryFile = true
            updatedFormatName = "FLAC Vorbis"
          }

          AudioContainerFormat.MP4,
          AudioContainerFormat.WAV,
          AudioContainerFormat.AIFF,
          AudioContainerFormat.OGG_VORBIS,
          AudioContainerFormat.OGG_OPUS,
          AudioContainerFormat.OGG_SPEEX,
          AudioContainerFormat.DSF,
          AudioContainerFormat.APE_FAMILY,
          AudioContainerFormat.GENERIC_APEV2 -> {
            val originalBytes = readBytesIfWithinLimit(uri)
            if (originalBytes != null) {
              val rewritten =
                when (detectedFormat) {
                  AudioContainerFormat.MP4 -> Mp4TagCodec.write(originalBytes, finalTags)
                  AudioContainerFormat.WAV -> WavTagCodec.write(originalBytes, finalTags)
                  AudioContainerFormat.AIFF -> AiffTagCodec.write(originalBytes, finalTags)
                  AudioContainerFormat.OGG_VORBIS,
                  AudioContainerFormat.OGG_OPUS,
                  AudioContainerFormat.OGG_SPEEX -> OggTagCodec.write(originalBytes, finalTags)
                  AudioContainerFormat.DSF -> ApeAndGenericTagCodec.writeDsf(originalBytes, finalTags)
                  else -> ApeAndGenericTagCodec.writeApeV2(originalBytes, finalTags)
                }
              FileOutputStream(stagedFile).use { it.write(rewritten) }
              wroteBinaryFile = true
              updatedFormatName = detectedFormat.tagSpecName
            } else {
              // Very large file (> 128 MB): update MediaStore index safely without OOM
              return@withContext updateMediaStoreOnly(uri, filePath, finalTags)
            }
          }

          AudioContainerFormat.UNKNOWN_MEDIA -> {
            return@withContext updateMediaStoreOnly(uri, filePath, finalTags)
          }
        }

        if (!wroteBinaryFile || !stagedFile.exists() || stagedFile.length() == 0L) {
          return@withContext TagWriteResult.Failure("Failed to assemble updated tag container.")
        }

        // Safely overwrite destination URI via ParcelFileDescriptor ("rwt" or "wt")
        try {
          val pfd =
            context.contentResolver.openFileDescriptor(uri, "rwt")
              ?: context.contentResolver.openFileDescriptor(uri, "wt")
              ?: context.contentResolver.openFileDescriptor(uri, "w")

          if (pfd != null) {
            pfd.use { descriptor ->
              FileOutputStream(descriptor.fileDescriptor).use { out ->
                out.channel.truncate(0)
                FileInputStream(stagedFile).use { stagedIn -> stagedIn.copyTo(out) }
                out.fd.sync()
              }
            }
          } else {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
              FileInputStream(stagedFile).use { stagedIn -> stagedIn.copyTo(out) }
            } ?: return@withContext TagWriteResult.Failure("Cannot open file descriptor for writing.")
          }
        } catch (sec: SecurityException) {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
            return@withContext TagWriteResult.RequiresPermission(
              "Android requires permission to modify this audio file."
            )
          }
          return@withContext TagWriteResult.RequiresPermission(
            sec.message ?: "Write permission required for this audio file."
          )
        }

        // Refresh MediaStore index so system players see updated tags immediately
        updateMediaStoreColumnsBestEffort(uri, finalTags)
        if (filePath.isNotBlank() && filePath.startsWith("/")) {
          runCatching { MediaScannerConnection.scanFile(context, arrayOf(filePath), null, null) }
        }

        TagWriteResult.Success(updatedFormat = updatedFormatName, wroteFileBytes = true)
      } catch (e: Exception) {
        // Fallback: if a rare non-standard container fails binary rewriting, update MediaStore cleanly
        runCatching { updateMediaStoreOnly(uri, filePath, finalTags) }.getOrElse {
          TagWriteResult.Failure(e.message ?: "Unexpected tag write error.")
        }
      } finally {
        runCatching { stagedFile.delete() }
      }
    }

  private fun readHeaderBytes(uri: Uri, length: Int): ByteArray {
    return runCatching {
      context.contentResolver.openInputStream(uri)?.use { stream ->
        val buf = ByteArray(length)
        var total = 0
        while (total < length) {
          val n = stream.read(buf, total, length - total)
          if (n <= 0) break
          total += n
        }
        if (total == length) buf else buf.copyOf(total)
      } ?: ByteArray(0)
    }.getOrDefault(ByteArray(0))
  }

  private fun readTailBytes(uri: Uri, maxTailBytes: Int): ByteArray? {
    return runCatching {
      context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
        val size = pfd.statSize
        if (size <= 0L) return@use null
        val toRead = minOf(size, maxTailBytes.toLong()).toInt()
        FileInputStream(pfd.fileDescriptor).use { fis ->
          val skip = size - toRead
          if (skip > 0) fis.channel.position(skip)
          val buf = ByteArray(toRead)
          var offset = 0
          while (offset < toRead) {
            val n = fis.read(buf, offset, toRead - offset)
            if (n <= 0) break
            offset += n
          }
          if (offset == toRead) buf else buf.copyOf(offset)
        }
      }
    }.getOrNull()
  }

  private fun readBytesIfWithinLimit(uri: Uri): ByteArray? {
    return runCatching {
      context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
        val size = pfd.statSize
        if (size > MAX_IN_MEMORY_BYTES) return@use null
        FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
      } ?: context.contentResolver.openInputStream(uri)?.use { stream ->
        val bytes = stream.readBytes()
        if (bytes.size.toLong() <= MAX_IN_MEMORY_BYTES) bytes else null
      }
    }.getOrNull()
  }

  private fun updateMediaStoreOnly(
    uri: Uri,
    filePath: String,
    tags: AudioTagData,
  ): TagWriteResult {
    return try {
      updateMediaStoreColumnsBestEffort(uri, tags)
      if (filePath.isNotBlank() && filePath.startsWith("/")) {
        runCatching { MediaScannerConnection.scanFile(context, arrayOf(filePath), null, null) }
      }
      TagWriteResult.Success(updatedFormat = "MediaStore", wroteFileBytes = false)
    } catch (sec: SecurityException) {
      TagWriteResult.RequiresPermission(sec.message ?: "Write permission required.")
    } catch (e: Exception) {
      TagWriteResult.Failure(e.message ?: "Failed to update MediaStore metadata.")
    }
  }

  private fun updateMediaStoreColumnsBestEffort(uri: Uri, tags: AudioTagData) {
    if (!uri.toString().startsWith("content://media/")) return
    runCatching {
      val values = ContentValues().apply {
        if (tags.title.isNotBlank()) put(MediaStore.Audio.Media.TITLE, tags.title)
        if (tags.artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, tags.artist)
        if (tags.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, tags.album)
        if (tags.composer.isNotBlank()) put(MediaStore.Audio.Media.COMPOSER, tags.composer)
        tags.year.take(4).toIntOrNull()?.let { put(MediaStore.Audio.Media.YEAR, it) }
        val disc = tags.discNumber.toIntOrNull() ?: 0
        val track = tags.trackNumber.toIntOrNull() ?: 0
        if (track > 0) {
          put(MediaStore.Audio.Media.TRACK, disc * 1000 + track)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          if (tags.albumArtist.isNotBlank()) put(MediaStore.Audio.Media.ALBUM_ARTIST, tags.albumArtist)
          if (tags.genre.isNotBlank()) put(MediaStore.Audio.Media.GENRE, tags.genre)
        }
      }
      if (values.size() > 0) {
        context.contentResolver.update(uri, values, null, null)
      }
    }
  }

  fun saveArtToCache(uriString: String, bytes: ByteArray): String? {
    return runCatching {
      val file = File(coversDir, "${hashKey(uriString)}.jpg")
      FileOutputStream(file).use { it.write(bytes) }
      file.absolutePath
    }.getOrNull()
  }

  private fun loadCachedArtBytes(uriString: String): ByteArray? {
    val file = File(coversDir, "${hashKey(uriString)}.jpg")
    return if (file.exists()) runCatching { file.readBytes() }.getOrNull() else null
  }

  private fun hashKey(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
    return digest.take(12).joinToString("") { "%02x".format(it) }
  }

  private fun parseSlash(value: String): Pair<String, String> {
    if (value.isBlank()) return "" to ""
    val parts = value.split('/')
    val a = parts.getOrNull(0)?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.toString().orEmpty()
    val b = parts.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.toString().orEmpty()
    return a to b
  }

  private fun firstNonBlank(vararg values: String?): String =
    values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

  private fun firstNonGeneric(vararg values: String?): String {
    return values
      .firstOrNull { raw ->
        val v = raw?.trim().orEmpty()
        v.isNotBlank() &&
          !v.equals("<unknown>", ignoreCase = true) &&
          !v.equals("unknown", ignoreCase = true) &&
          !v.equals("unknown artist", ignoreCase = true) &&
          !v.equals("unknown album", ignoreCase = true)
      }
      ?.trim()
      .orEmpty()
  }
}

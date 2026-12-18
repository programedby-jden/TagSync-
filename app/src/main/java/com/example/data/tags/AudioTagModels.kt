package com.example.data.tags

data class AudioTagData(
  val title: String = "",
  val artist: String = "",
  val album: String = "",
  val albumArtist: String = "",
  val year: String = "",
  val trackNumber: String = "",
  val totalTracks: String = "",
  val discNumber: String = "",
  val totalDiscs: String = "",
  val genre: String = "",
  val composer: String = "",
  val publisher: String = "",
  val isrc: String = "",
  val comment: String = "",
  val musicBrainzRecordingId: String = "",
  val musicBrainzReleaseId: String = "",
  val embeddedArtBytes: ByteArray? = null,
  val embeddedArtMimeType: String? = null,
  val hasEmbeddedArt: Boolean = embeddedArtBytes != null,
  val tagFormat: String = "Unknown",
) {
  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is AudioTagData) return false
    return title == other.title &&
      artist == other.artist &&
      album == other.album &&
      albumArtist == other.albumArtist &&
      year == other.year &&
      trackNumber == other.trackNumber &&
      totalTracks == other.totalTracks &&
      discNumber == other.discNumber &&
      totalDiscs == other.totalDiscs &&
      genre == other.genre &&
      composer == other.composer &&
      publisher == other.publisher &&
      isrc == other.isrc &&
      comment == other.comment &&
      musicBrainzRecordingId == other.musicBrainzRecordingId &&
      musicBrainzReleaseId == other.musicBrainzReleaseId &&
      hasEmbeddedArt == other.hasEmbeddedArt &&
      tagFormat == other.tagFormat
  }

  override fun hashCode(): Int {
    var result = title.hashCode()
    result = 31 * result + artist.hashCode()
    result = 31 * result + album.hashCode()
    result = 31 * result + albumArtist.hashCode()
    result = 31 * result + year.hashCode()
    result = 31 * result + trackNumber.hashCode()
    result = 31 * result + totalTracks.hashCode()
    result = 31 * result + genre.hashCode()
    result = 31 * result + hasEmbeddedArt.hashCode()
    result = 31 * result + tagFormat.hashCode()
    return result
  }
}

sealed interface TagWriteResult {
  data class Success(val updatedFormat: String, val wroteFileBytes: Boolean) : TagWriteResult

  data class RequiresPermission(val message: String) : TagWriteResult

  data class Failure(val reason: String) : TagWriteResult
}

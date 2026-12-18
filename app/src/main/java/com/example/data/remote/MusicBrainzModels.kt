package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class MbRecordingSearchResponse(
  val count: Int = 0,
  val recordings: List<MbRecording> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class MbRecording(
  val id: String,
  val score: Int = 0,
  val title: String = "",
  val length: Long? = null,
  @Json(name = "first-release-date") val firstReleaseDate: String? = null,
  @Json(name = "artist-credit") val artistCredit: List<MbArtistCredit>? = null,
  val releases: List<MbRelease>? = null,
  val isrcs: List<String>? = null,
  val genres: List<MbGenre>? = null,
  val tags: List<MbTag>? = null,
)

@JsonClass(generateAdapter = true)
data class MbArtistCredit(
  val name: String? = null,
  val joinphrase: String? = null,
  val artist: MbArtist? = null,
)

@JsonClass(generateAdapter = true)
data class MbArtist(
  val id: String = "",
  val name: String = "",
)

@JsonClass(generateAdapter = true)
data class MbRelease(
  val id: String = "",
  val title: String = "",
  val status: String? = null,
  val date: String? = null,
  val country: String? = null,
  @Json(name = "track-count") val trackCount: Int? = null,
  @Json(name = "artist-credit") val artistCredit: List<MbArtistCredit>? = null,
  @Json(name = "release-group") val releaseGroup: MbReleaseGroup? = null,
  @Json(name = "label-info") val labelInfo: List<MbLabelInfo>? = null,
  val media: List<MbMedia>? = null,
)

@JsonClass(generateAdapter = true)
data class MbReleaseGroup(
  val id: String = "",
  val title: String? = null,
  @Json(name = "primary-type") val primaryType: String? = null,
  @Json(name = "first-release-date") val firstReleaseDate: String? = null,
  val genres: List<MbGenre>? = null,
)

@JsonClass(generateAdapter = true)
data class MbLabelInfo(
  @Json(name = "catalog-number") val catalogNumber: String? = null,
  val label: MbLabel? = null,
)

@JsonClass(generateAdapter = true)
data class MbLabel(
  val id: String = "",
  val name: String = "",
)

@JsonClass(generateAdapter = true)
data class MbMedia(
  val position: Int? = null,
  @Json(name = "track-count") val trackCount: Int? = null,
  val track: List<MbTrack>? = null,
  @Json(name = "track-offset") val trackOffset: Int? = null,
)

@JsonClass(generateAdapter = true)
data class MbTrack(
  val id: String = "",
  val number: String? = null,
  val position: Int? = null,
  val title: String? = null,
  val length: Long? = null,
)

@JsonClass(generateAdapter = true)
data class MbGenre(
  val name: String = "",
  val count: Int = 0,
)

@JsonClass(generateAdapter = true)
data class MbTag(
  val name: String = "",
  val count: Int = 0,
)

@JsonClass(generateAdapter = true)
data class CoverArtResponse(
  val images: List<CoverArtImage> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class CoverArtImage(
  val front: Boolean = false,
  val image: String = "",
  val thumbnails: CoverArtThumbnails? = null,
)

@JsonClass(generateAdapter = true)
data class CoverArtThumbnails(
  @Json(name = "500") val size500: String? = null,
  @Json(name = "250") val size250: String? = null,
  val large: String? = null,
)

@JsonClass(generateAdapter = true)
data class ItunesSearchResponse(
  val resultCount: Int = 0,
  val results: List<ItunesTrackResult> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ItunesTrackResult(
  val trackId: Long? = null,
  val trackName: String? = null,
  val artistName: String? = null,
  val collectionName: String? = null,
  val collectionArtistName: String? = null,
  val releaseDate: String? = null,
  val primaryGenreName: String? = null,
  val trackNumber: Int? = null,
  val trackCount: Int? = null,
  val discNumber: Int? = null,
  val discCount: Int? = null,
  val trackTimeMillis: Long? = null,
  val artworkUrl100: String? = null,
)

data class ServerMetadataCandidate(
  val source: String,
  val confidence: Int,
  val recordingMbid: String = "",
  val releaseMbid: String = "",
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
  val durationMs: Long = 0L,
  val coverArtUrl: String? = null,
)

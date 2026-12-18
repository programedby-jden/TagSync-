package com.example.data.remote

import com.example.data.local.TrackEntity
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class MetadataServerRepository {

  private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

  private val mbHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .addInterceptor { chain ->
        val req =
          chain
            .request()
            .newBuilder()
            .header("User-Agent", "TagSync/1.0 (https://github.com/tagsync-android)")
            .header("Accept", "application/json")
            .build()
        chain.proceed(req)
      }
      .build()

  private val standardHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()

  private val musicBrainzApi: MusicBrainzApi =
    Retrofit.Builder()
      .baseUrl("https://musicbrainz.org/ws/2/")
      .client(mbHttpClient)
      .addConverterFactory(MoshiConverterFactory.create(moshi))
      .build()
      .create(MusicBrainzApi::class.java)

  private val coverArtApi: CoverArtArchiveApi =
    Retrofit.Builder()
      .baseUrl("https://coverartarchive.org/")
      .client(standardHttpClient)
      .addConverterFactory(MoshiConverterFactory.create(moshi))
      .build()
      .create(CoverArtArchiveApi::class.java)

  private val itunesApi: ItunesSearchApi =
    Retrofit.Builder()
      .baseUrl("https://itunes.apple.com/")
      .client(standardHttpClient)
      .addConverterFactory(MoshiConverterFactory.create(moshi))
      .build()
      .create(ItunesSearchApi::class.java)

  private val mbRateMutex = Mutex()
  private var lastMbCallAtMs = 0L

  private suspend fun <T> rateLimitedMbCall(block: suspend () -> T): T {
    return mbRateMutex.withLock {
      val now = System.currentTimeMillis()
      val elapsed = now - lastMbCallAtMs
      if (elapsed < 1050L) {
        delay(1050L - elapsed)
      }
      try {
        block()
      } finally {
        lastMbCallAtMs = System.currentTimeMillis()
      }
    }
  }

  /**
   * Searches MusicBrainz + iTunes metadata servers for candidates matching [track]
   * (or an optional user-supplied [customQuery]).
   */
  suspend fun searchCandidates(
    track: TrackEntity,
    customQuery: String? = null,
  ): Result<List<ServerMetadataCandidate>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val (inferredArtist, inferredTitle) = inferArtistAndTitle(track)
        val searchTerm =
          customQuery?.trim()?.takeIf { it.isNotBlank() }
            ?: buildList {
              if (inferredArtist.isNotBlank()) add(inferredArtist)
              if (inferredTitle.isNotBlank()) add(inferredTitle)
              if (isEmpty() && track.localAlbum.isNotBlank()) add(track.localAlbum)
            }.joinToString(" ")

        if (searchTerm.isBlank()) return@runCatching emptyList()

        // 1. Query iTunes Search API (fast, rich genre/trackCount/discCount/artwork)
        val itunesResults =
          runCatching { itunesApi.searchSongs(term = searchTerm, limit = 8).results }
            .getOrDefault(emptyList())

        val itunesCandidates =
          itunesResults.mapNotNull { item ->
            val title = item.trackName?.trim().orEmpty()
            val artist = item.artistName?.trim().orEmpty()
            if (title.isBlank() || artist.isBlank()) return@mapNotNull null

            val year = item.releaseDate?.take(10).orEmpty()
            val cover =
              item.artworkUrl100
                ?.replace("100x100bb", "600x600bb")
                ?.replace("100x100", "600x600")
            val score =
              scoreCandidate(
                queryTitle = inferredTitle,
                queryArtist = inferredArtist,
                queryAlbum = track.localAlbum,
                queryDurationMs = track.durationMs,
                candTitle = title,
                candArtist = artist,
                candAlbum = item.collectionName.orEmpty(),
                candDurationMs = item.trackTimeMillis ?: 0L,
              )

            ServerMetadataCandidate(
              source = "iTunes",
              confidence = score,
              title = title,
              artist = artist,
              album = item.collectionName.orEmpty().trim(),
              albumArtist = item.collectionArtistName?.trim().orEmpty().ifBlank { artist },
              year = year,
              trackNumber = item.trackNumber?.takeIf { it > 0 }?.toString().orEmpty(),
              totalTracks = item.trackCount?.takeIf { it > 0 }?.toString().orEmpty(),
              discNumber = item.discNumber?.takeIf { it > 0 }?.toString().orEmpty(),
              totalDiscs = item.discCount?.takeIf { it > 0 }?.toString().orEmpty(),
              genre = item.primaryGenreName.orEmpty().trim(),
              durationMs = item.trackTimeMillis ?: 0L,
              coverArtUrl = cover,
            )
          }

        // 2. Query MusicBrainz WS/2 (canonical recording/release specs, ISRC, label, track/disc totals)
        val luceneQuery =
          if (!customQuery.isNullOrBlank()) {
            escapeLucene(customQuery)
          } else {
            buildMusicBrainzLuceneQuery(inferredTitle, inferredArtist, track.localAlbum)
          }

        val mbResponse =
          runCatching { rateLimitedMbCall { musicBrainzApi.searchRecordings(query = luceneQuery, limit = 6) } }
            .getOrNull()

        val mbCandidates =
          mbResponse?.recordings.orEmpty().map { rec ->
            val artistName = formatArtistCredit(rec.artistCredit)
            val bestRelease = pickBestRelease(rec.releases.orEmpty(), track.localAlbum)
            val trackPos = findTrackPosition(bestRelease, rec.title)
            val genre =
              rec.genres
                ?.sortedByDescending { it.count }
                ?.firstOrNull()
                ?.name
                ?.let(::capitalizeWords)
                ?: rec.tags
                  ?.sortedByDescending { it.count }
                  ?.firstOrNull()
                  ?.name
                  ?.let(::capitalizeWords)
                ?: ""
            val releaseYear =
              bestRelease?.date?.takeIf { it.isNotBlank() }
                ?: rec.firstReleaseDate?.takeIf { it.isNotBlank() }
                ?: ""

            val score =
              scoreCandidate(
                queryTitle = inferredTitle,
                queryArtist = inferredArtist,
                queryAlbum = track.localAlbum,
                queryDurationMs = track.durationMs,
                candTitle = rec.title,
                candArtist = artistName,
                candAlbum = bestRelease?.title.orEmpty(),
                candDurationMs = rec.length ?: 0L,
              )

            // Cross-reference matching iTunes result for cover art / genre fallback if present
            val matchingItunes =
              itunesCandidates.firstOrNull {
                normalizeForCompare(it.title) == normalizeForCompare(rec.title) &&
                  normalizeForCompare(it.artist) == normalizeForCompare(artistName)
              }

            ServerMetadataCandidate(
              source = "MusicBrainz",
              confidence = score,
              recordingMbid = rec.id,
              releaseMbid = bestRelease?.id.orEmpty(),
              title = rec.title.trim(),
              artist = artistName,
              album = bestRelease?.title.orEmpty().trim(),
              albumArtist =
                formatArtistCredit(bestRelease?.artistCredit).ifBlank { artistName },
              year = releaseYear,
              trackNumber = trackPos.trackNum.ifBlank { matchingItunes?.trackNumber.orEmpty() },
              totalTracks =
                trackPos.totalTracks.ifBlank {
                  bestRelease?.trackCount?.toString().orEmpty().ifBlank { matchingItunes?.totalTracks.orEmpty() }
                },
              discNumber = trackPos.discNum.ifBlank { matchingItunes?.discNumber.orEmpty() },
              totalDiscs = trackPos.totalDiscs.ifBlank { matchingItunes?.totalDiscs.orEmpty() },
              genre = genre.ifBlank { matchingItunes?.genre.orEmpty() },
              publisher =
                bestRelease?.labelInfo
                  ?.firstOrNull { !it.label?.name.isNullOrBlank() }
                  ?.label
                  ?.name
                  .orEmpty(),
              isrc = rec.isrcs?.firstOrNull().orEmpty(),
              durationMs = rec.length ?: 0L,
              coverArtUrl = matchingItunes?.coverArtUrl,
            )
          }

        val combined = (mbCandidates + itunesCandidates).sortedByDescending { it.confidence }
        combined.take(10)
      }
    }

  /**
   * Enriches a selected candidate with full MusicBrainz recording/release details
   * (ISRC, label, full track/disc counts, genres) and Cover Art Archive front artwork.
   */
  suspend fun enrichCandidate(candidate: ServerMetadataCandidate): ServerMetadataCandidate =
    withContext(Dispatchers.IO) {
      var enriched = candidate

      if (candidate.recordingMbid.isNotBlank()) {
        val fullRec =
          runCatching { rateLimitedMbCall { musicBrainzApi.lookupRecording(candidate.recordingMbid) } }
            .getOrNull()

        if (fullRec != null) {
          val fullArtist = formatArtistCredit(fullRec.artistCredit).ifBlank { enriched.artist }
          val isrc = fullRec.isrcs?.firstOrNull().orEmpty().ifBlank { enriched.isrc }
          val genre =
            fullRec.genres
              ?.sortedByDescending { it.count }
              ?.firstOrNull()
              ?.name
              ?.let(::capitalizeWords)
              ?: fullRec.tags
                ?.sortedByDescending { it.count }
                ?.firstOrNull()
                ?.name
                ?.let(::capitalizeWords)
              ?: enriched.genre

          enriched =
            enriched.copy(
              title = fullRec.title.ifBlank { enriched.title },
              artist = fullArtist,
              isrc = isrc,
              genre = genre.ifBlank { enriched.genre },
            )
        }
      }

      if (enriched.releaseMbid.isNotBlank()) {
        val fullRelease =
          runCatching { rateLimitedMbCall { musicBrainzApi.lookupRelease(enriched.releaseMbid) } }
            .getOrNull()

        if (fullRelease != null) {
          val releaseArtist =
            formatArtistCredit(fullRelease.artistCredit).ifBlank { enriched.albumArtist }
          val label =
            fullRelease.labelInfo
              ?.firstOrNull { !it.label?.name.isNullOrBlank() }
              ?.label
              ?.name
              .orEmpty()
              .ifBlank { enriched.publisher }
          val genreFromGroup =
            fullRelease.releaseGroup?.genres?.sortedByDescending { it.count }?.firstOrNull()?.name
              ?.let(::capitalizeWords)
              .orEmpty()
          val trackPos = findTrackPosition(fullRelease, enriched.title)

          enriched =
            enriched.copy(
              album = fullRelease.title.ifBlank { enriched.album },
              albumArtist = releaseArtist,
              year = fullRelease.date?.takeIf { it.isNotBlank() } ?: enriched.year,
              publisher = label,
              genre = enriched.genre.ifBlank { genreFromGroup },
              trackNumber = trackPos.trackNum.ifBlank { enriched.trackNumber },
              totalTracks = trackPos.totalTracks.ifBlank { enriched.totalTracks },
              discNumber = trackPos.discNum.ifBlank { enriched.discNumber },
              totalDiscs = trackPos.totalDiscs.ifBlank { enriched.totalDiscs },
            )
        }

        // Fetch official Cover Art Archive artwork if missing or prefer CAA 500px
        val caaUrl =
          runCatching {
            val caa = coverArtApi.getReleaseCoverArt(enriched.releaseMbid)
            val front = caa.images.firstOrNull { it.front } ?: caa.images.firstOrNull()
            front?.thumbnails?.size500 ?: front?.thumbnails?.large ?: front?.image
          }.getOrNull()

        if (!caaUrl.isNullOrBlank()) {
          enriched = enriched.copy(coverArtUrl = caaUrl)
        }
      }

      // If still missing cover art or genre, cross-query iTunes quickly
      if (enriched.coverArtUrl.isNullOrBlank() || enriched.genre.isBlank()) {
        val itunesFallback =
          runCatching {
            itunesApi
              .searchSongs(term = "${enriched.artist} ${enriched.title}", limit = 3)
              .results
              .firstOrNull()
          }.getOrNull()

        if (itunesFallback != null) {
          val art =
            itunesFallback.artworkUrl100
              ?.replace("100x100bb", "600x600bb")
              ?.replace("100x100", "600x600")
          enriched =
            enriched.copy(
              coverArtUrl = enriched.coverArtUrl ?: art,
              genre = enriched.genre.ifBlank { itunesFallback.primaryGenreName.orEmpty() },
              totalTracks =
                enriched.totalTracks.ifBlank {
                  itunesFallback.trackCount?.takeIf { it > 0 }?.toString().orEmpty()
                },
            )
        }
      }

      enriched
    }

  suspend fun downloadCoverArt(url: String): ByteArray? =
    withContext(Dispatchers.IO) {
      runCatching {
        val req = Request.Builder().url(url).build()
        standardHttpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@use null
          resp.body?.bytes()
        }
      }.getOrNull()
    }

  private fun inferArtistAndTitle(track: TrackEntity): Pair<String, String> {
    val cleanTitle = cleanTitleNoise(track.localTitle)
    val cleanArtist = cleanArtistNoise(track.localArtist)
    if (cleanArtist.isNotBlank() && cleanTitle.isNotBlank()) {
      return cleanArtist to cleanTitle
    }

    // Parse common filename patterns like "01 - Artist - Title.mp3" or "Artist - Title.mp3"
    val baseName = track.displayName.substringBeforeLast('.').trim()
    val withoutTrackPrefix = baseName.replace(Regex("""^\d{1,3}[\s._-]+"""), "").trim()
    val dashParts = withoutTrackPrefix.split(" - ").map { it.trim() }.filter { it.isNotBlank() }
    return when {
      dashParts.size >= 2 -> {
        (cleanArtist.ifBlank { dashParts[0] }) to (cleanTitle.ifBlank { dashParts[1] })
      }
      else -> {
        cleanArtist to (cleanTitle.ifBlank { withoutTrackPrefix })
      }
    }
  }

  private fun buildMusicBrainzLuceneQuery(title: String, artist: String, album: String): String {
    val parts = mutableListOf<String>()
    if (title.isNotBlank()) parts += "recording:\"${escapeLucene(title)}\""
    if (artist.isNotBlank()) parts += "artist:\"${escapeLucene(artist)}\""
    if (album.isNotBlank() && !album.equals("Downloads", true) && !album.equals("Music", true)) {
      parts += "release:\"${escapeLucene(album)}\""
    }
    return if (parts.isNotEmpty()) parts.joinToString(" AND ") else escapeLucene(title)
  }

  private fun escapeLucene(value: String): String =
    value.replace("\"", "").replace(Regex("""[+\-&|!(){}\[\]^~*?:\\/]"""), " ").trim()

  private data class TrackPositionInfo(
    val trackNum: String = "",
    val totalTracks: String = "",
    val discNum: String = "",
    val totalDiscs: String = "",
  )

  private fun pickBestRelease(releases: List<MbRelease>, localAlbum: String): MbRelease? {
    if (releases.isEmpty()) return null
    val normAlbum = normalizeForCompare(localAlbum)
    return releases.maxByOrNull { rel ->
      var score = 0
      if (rel.status.equals("Official", ignoreCase = true)) score += 30
      if (rel.releaseGroup?.primaryType.equals("Album", ignoreCase = true)) score += 20
      if (!rel.date.isNullOrBlank()) score += 10
      if (normAlbum.isNotBlank() && normalizeForCompare(rel.title) == normAlbum) score += 50
      if (!rel.media.isNullOrEmpty()) score += 10
      score
    }
  }

  private fun findTrackPosition(release: MbRelease?, recordingTitle: String): TrackPositionInfo {
    if (release == null) return TrackPositionInfo()
    val mediaList = release.media.orEmpty()
    val totalDiscs = mediaList.size.takeIf { it > 0 }?.toString().orEmpty()
    val normTarget = normalizeForCompare(recordingTitle)

    for (media in mediaList) {
      val matchedTrack =
        media.track?.firstOrNull { normalizeForCompare(it.title.orEmpty()) == normTarget }
          ?: media.track?.firstOrNull()
      if (matchedTrack != null) {
        val trackNum =
          matchedTrack.position?.toString()
            ?: matchedTrack.number?.filter { it.isDigit() }
            ?: ""
        val totalTracks =
          media.trackCount?.takeIf { it > 0 }?.toString()
            ?: release.trackCount?.takeIf { it > 0 }?.toString()
            ?: ""
        val discNum = media.position?.takeIf { it > 0 }?.toString() ?: "1"
        return TrackPositionInfo(
          trackNum = trackNum,
          totalTracks = totalTracks,
          discNum = discNum,
          totalDiscs = totalDiscs,
        )
      }
    }

    return TrackPositionInfo(
      totalTracks = release.trackCount?.takeIf { it > 0 }?.toString().orEmpty(),
      totalDiscs = totalDiscs,
    )
  }

  private fun formatArtistCredit(credits: List<MbArtistCredit>?): String {
    if (credits.isNullOrEmpty()) return ""
    val sb = StringBuilder()
    credits.forEach { credit ->
      sb.append(credit.name ?: credit.artist?.name.orEmpty())
      sb.append(credit.joinphrase.orEmpty())
    }
    return sb.toString().trim()
  }

  private fun scoreCandidate(
    queryTitle: String,
    queryArtist: String,
    queryAlbum: String,
    queryDurationMs: Long,
    candTitle: String,
    candArtist: String,
    candAlbum: String,
    candDurationMs: Long,
  ): Int {
    var score = 0.0
    var weightSum = 0.0

    if (queryTitle.isNotBlank()) {
      score += 45.0 * stringSimilarity(queryTitle, candTitle)
      weightSum += 45.0
    }
    if (queryArtist.isNotBlank()) {
      score += 30.0 * stringSimilarity(queryArtist, candArtist)
      weightSum += 30.0
    }
    if (queryAlbum.isNotBlank()) {
      score += 10.0 * stringSimilarity(queryAlbum, candAlbum)
      weightSum += 10.0
    }
    if (queryDurationMs > 0 && candDurationMs > 0) {
      val diffSec = abs(queryDurationMs - candDurationMs) / 1000.0
      val durScore =
        when {
          diffSec <= 2.0 -> 1.0
          diffSec <= 5.0 -> 0.85
          diffSec <= 12.0 -> 0.55
          diffSec <= 25.0 -> 0.25
          else -> 0.0
        }
      score += 15.0 * durScore
      weightSum += 15.0
    }

    if (weightSum <= 0.0) return 50
    return ((score / weightSum) * 100.0).toInt().coerceIn(0, 100)
  }

  private fun stringSimilarity(a: String, b: String): Double {
    val na = normalizeForCompare(a)
    val nb = normalizeForCompare(b)
    if (na.isEmpty() || nb.isEmpty()) return 0.0
    if (na == nb) return 1.0
    if (na.contains(nb) || nb.contains(na)) return 0.88
    val maxLen = max(na.length, nb.length)
    val dist = levenshtein(na, nb)
    return (1.0 - dist.toDouble() / maxLen).coerceIn(0.0, 1.0)
  }

  private fun levenshtein(a: String, b: String): Int {
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      var prev = dp[0]
      dp[0] = i
      for (j in 1..b.length) {
        val temp = dp[j]
        dp[j] =
          if (a[i - 1] == b[j - 1]) prev
          else 1 + minOf(dp[j], dp[j - 1], prev)
        prev = temp
      }
    }
    return dp[b.length]
  }

  private fun normalizeForCompare(value: String): String {
    return value
      .lowercase(Locale.ROOT)
      .replace(Regex("""\(feat\.?[^)]*\)"""), "")
      .replace(Regex("""\[[^]]*]"""), "")
      .replace(Regex("""[^a-z0-9\s]"""), " ")
      .replace(Regex("""\s+"""), " ")
      .trim()
  }

  private fun cleanTitleNoise(raw: String): String =
    raw.replace(Regex("""\.(mp3|flac|m4a|ogg|wav|opus)$""", RegexOption.IGNORE_CASE), "").trim()

  private fun cleanArtistNoise(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.equals("<unknown>", true) || trimmed.equals("unknown artist", true)) ""
    else trimmed
  }

  private fun capitalizeWords(text: String): String {
    return text.split(" ").filter { it.isNotBlank() }.joinToString(" ") { word ->
      word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }
  }
}

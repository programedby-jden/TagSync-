package com.example.data.remote

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface MusicBrainzApi {
  @GET("recording")
  suspend fun searchRecordings(
    @Query("query") query: String,
    @Query("limit") limit: Int = 6,
    @Query("fmt") fmt: String = "json",
  ): MbRecordingSearchResponse

  @GET("recording/{mbid}")
  suspend fun lookupRecording(
    @Path("mbid") mbid: String,
    @Query("inc") inc: String = "artists+releases+release-groups+media+isrcs+genres+tags",
    @Query("fmt") fmt: String = "json",
  ): MbRecording

  @GET("release/{mbid}")
  suspend fun lookupRelease(
    @Path("mbid") mbid: String,
    @Query("inc") inc: String = "artists+labels+release-groups+recordings+media",
    @Query("fmt") fmt: String = "json",
  ): MbRelease
}

interface CoverArtArchiveApi {
  @GET("release/{mbid}")
  suspend fun getReleaseCoverArt(@Path("mbid") mbid: String): CoverArtResponse
}

interface ItunesSearchApi {
  @GET("search")
  suspend fun searchSongs(
    @Query("term") term: String,
    @Query("media") media: String = "music",
    @Query("entity") entity: String = "song",
    @Query("limit") limit: Int = 8,
  ): ItunesSearchResponse
}

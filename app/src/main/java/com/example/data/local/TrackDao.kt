package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
  @Query("SELECT * FROM tracks ORDER BY localArtist ASC, localAlbum ASC, CAST(localTrackNumber AS INTEGER) ASC, displayName ASC")
  fun observeAllTracks(): Flow<List<TrackEntity>>

  @Query("SELECT * FROM tracks WHERE uriString = :uriString LIMIT 1")
  fun observeTrack(uriString: String): Flow<TrackEntity?>

  @Query("SELECT * FROM tracks WHERE uriString = :uriString LIMIT 1")
  suspend fun getTrackByUri(uriString: String): TrackEntity?

  @Query("SELECT * FROM tracks")
  suspend fun getAllTracksSnapshot(): List<TrackEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertTracks(tracks: List<TrackEntity>)

  @Update
  suspend fun updateTrack(track: TrackEntity)

  @Query("DELETE FROM tracks WHERE uriString NOT IN (:activeUris)")
  suspend fun deleteTracksNotIn(activeUris: List<String>)

  @Query("DELETE FROM tracks")
  suspend fun clearAll()
}

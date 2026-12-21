package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AudioTrackDao {

    @Query("SELECT * FROM audio_tracks ORDER BY sortOrder ASC, id ASC")
    fun observeAllTracks(): Flow<List<AudioTrackEntity>>

    @Query("SELECT * FROM audio_tracks ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllTracksSnapshot(): List<AudioTrackEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM audio_tracks")
    suspend fun getMaxSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTracksIgnore(tracks: List<AudioTrackEntity>): List<Long>

    @Query("DELETE FROM audio_tracks WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM audio_tracks")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAllTracks(newTracks: List<AudioTrackEntity>) {
        clearAll()
        if (newTracks.isNotEmpty()) {
            val ordered = newTracks.mapIndexed { index, track ->
                track.copy(id = 0L, sortOrder = index)
            }
            insertTracksIgnore(ordered)
        }
    }
}

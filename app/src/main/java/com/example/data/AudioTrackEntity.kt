package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "audio_tracks",
    indices = [Index(value = ["uri"], unique = true)],
)
data class AudioTrackEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val fileName: String,
    val fileExtension: String,
    val durationMs: Long,
    val sortOrder: Int,
    val addedAt: Long = System.currentTimeMillis(),
    val artworkPath: String? = null,
)

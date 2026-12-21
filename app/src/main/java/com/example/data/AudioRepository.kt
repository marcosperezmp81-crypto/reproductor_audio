package com.example.data

import android.net.Uri
import kotlinx.coroutines.flow.Flow

data class AppendTracksResult(
    val addedTracks: List<AudioTrackEntity>,
    val duplicateCount: Int,
)

class AudioRepository(
    private val dao: AudioTrackDao,
    private val scanner: AudioFolderScanner,
    private val preferences: PlaybackPreferences,
) {
    val playlistFlow: Flow<List<AudioTrackEntity>> = dao.observeAllTracks()

    suspend fun getPlaylistSnapshot(): List<AudioTrackEntity> = dao.getAllTracksSnapshot()

    suspend fun scanFolder(treeUri: Uri): ScannedFolderResult = scanner.scanFolder(treeUri)

    suspend fun appendTracks(newTracks: List<AudioTrackEntity>): AppendTracksResult {
        val existingUris = dao.getAllTracksSnapshot().map { it.uri }.toSet()
        val uniqueNew = newTracks.filterNot { it.uri in existingUris }
        val duplicateCount = newTracks.size - uniqueNew.size

        if (uniqueNew.isNotEmpty()) {
            val baseOrder = dao.getMaxSortOrder() + 1
            val ordered = uniqueNew.mapIndexed { index, track ->
                track.copy(id = 0L, sortOrder = baseOrder + index)
            }
            dao.insertTracksIgnore(ordered)
        }
        return AppendTracksResult(
            addedTracks = dao.getAllTracksSnapshot(),
            duplicateCount = duplicateCount,
        )
    }

    suspend fun replaceTracks(newTracks: List<AudioTrackEntity>): List<AudioTrackEntity> {
        dao.replaceAllTracks(newTracks)
        return dao.getAllTracksSnapshot()
    }

    suspend fun removeTrack(uri: String): List<AudioTrackEntity> {
        dao.deleteByUri(uri)
        return dao.getAllTracksSnapshot()
    }

    suspend fun clearAll() {
        dao.clearAll()
        preferences.lastTrackUri = null
        preferences.lastPositionMs = 0L
    }

    var isShuffleEnabled: Boolean
        get() = preferences.isShuffleEnabled
        set(value) {
            preferences.isShuffleEnabled = value
        }

    var repeatMode: Int
        get() = preferences.repeatMode
        set(value) {
            preferences.repeatMode = value
        }

    var lastTrackUri: String?
        get() = preferences.lastTrackUri
        set(value) {
            preferences.lastTrackUri = value
        }

    var lastPositionMs: Long
        get() = preferences.lastPositionMs
        set(value) {
            preferences.lastPositionMs = value
        }
}

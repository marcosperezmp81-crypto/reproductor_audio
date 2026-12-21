package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.example.R
import com.example.data.AudioFolderScanner
import com.example.data.AudioRepository
import com.example.data.AudioTrackEntity
import com.example.data.OndaLocalDatabase
import com.example.data.PlaybackPreferences
import com.example.playback.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val database = OndaLocalDatabase.getInstance(application)
    private val preferences = PlaybackPreferences(application)
    private val repository = AudioRepository(
        dao = database.audioTrackDao(),
        scanner = AudioFolderScanner(application),
        preferences = preferences,
    )

    private val feedbackCounter = MutableStateFlow(0L)
    private val uiControls = MutableStateFlow(ControlsState())

    private val playbackController = PlaybackController(
        context = application,
        scope = viewModelScope,
        initialShuffle = repository.isShuffleEnabled,
        initialRepeatMode = repository.repeatMode,
        onError = { trackTitle ->
            emitFeedback(R.string.msg_playback_error, trackTitle)
        },
        onPositionSnapshot = { uri, positionMs ->
            if (uri != null) {
                repository.lastTrackUri = uri
                repository.lastPositionMs = positionMs
            }
        },
    )

    val uiState: StateFlow<MainUiState> = combine(
        repository.playlistFlow,
        playbackController.state,
        uiControls,
    ) { tracks, player, controls ->
        val folders = tracks.map { it.folderName }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
        val activeFolder = controls.selectedFolderFilter?.takeIf { it in folders }
        val normalizedQuery = controls.searchQuery.trim().lowercase()

        val filtered = tracks.filter { track ->
            val matchesFolder = activeFolder == null || track.folderName == activeFolder
            val matchesQuery = normalizedQuery.isEmpty() ||
                track.title.lowercase().contains(normalizedQuery) ||
                track.artist.lowercase().contains(normalizedQuery) ||
                track.folderName.lowercase().contains(normalizedQuery) ||
                track.fileExtension.lowercase().contains(normalizedQuery)
            matchesFolder && matchesQuery
        }

        val currentTrack = player.currentMediaId?.let { id ->
            tracks.firstOrNull { it.uri == id }
        } ?: repository.lastTrackUri?.let { savedUri ->
            tracks.firstOrNull { it.uri == savedUri }
        } ?: tracks.firstOrNull()

        val resolvedIndex = currentTrack?.let { ct ->
            tracks.indexOfFirst { it.uri == ct.uri }.takeIf { it >= 0 }
        } ?: 0

        val resolvedDuration = if (player.durationMs > 0L) {
            player.durationMs
        } else {
            currentTrack?.durationMs ?: 0L
        }

        val totalDuration = tracks.sumOf { it.durationMs.coerceAtLeast(0L) }

        MainUiState(
            tracks = tracks,
            filteredTracks = filtered,
            availableFolders = folders,
            selectedFolderFilter = activeFolder,
            searchQuery = controls.searchQuery,
            activeTab = controls.activeTab,
            currentTrack = currentTrack,
            currentIndex = resolvedIndex,
            isPlaying = player.isPlaying,
            isBuffering = player.isBuffering,
            currentPositionMs = if (player.currentMediaId == currentTrack?.uri) {
                player.currentPositionMs
            } else {
                0L
            },
            durationMs = resolvedDuration,
            isShuffleEnabled = player.isShuffleEnabled,
            repeatMode = player.repeatMode,
            isScanning = controls.isScanning,
            pendingFolderImport = controls.pendingFolderImport,
            showClearDialog = controls.showClearDialog,
            totalDurationMs = totalDuration,
            latestFeedback = controls.latestFeedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(
            isShuffleEnabled = repository.isShuffleEnabled,
            repeatMode = repository.repeatMode,
        ),
    )

    init {
        playbackController.connect()
        viewModelScope.launch {
            val savedTracks = repository.getPlaylistSnapshot()
            if (savedTracks.isNotEmpty()) {
                playbackController.syncQueueIfEmpty(
                    tracks = savedTracks,
                    lastTrackUri = repository.lastTrackUri,
                    lastPositionMs = repository.lastPositionMs,
                    shuffle = repository.isShuffleEnabled,
                    repeatMode = repository.repeatMode,
                )
            }
        }
    }

    override fun onCleared() {
        playbackController.release()
        super.onCleared()
    }

    fun selectTab(tab: MainTab) {
        uiControls.update { it.copy(activeTab = tab) }
    }

    fun onFolderSelected(treeUri: Uri) {
        viewModelScope.launch {
            uiControls.update { it.copy(isScanning = true) }
            try {
                val result = repository.scanFolder(treeUri)
                if (result.tracks.isEmpty()) {
                    emitFeedback(R.string.msg_no_audio_found, result.folderName)
                    return@launch
                }

                val existing = repository.getPlaylistSnapshot()
                if (existing.isEmpty()) {
                    val saved = repository.replaceTracks(result.tracks)
                    playbackController.replaceQueue(
                        tracks = saved,
                        startIndex = 0,
                        autoPlay = true,
                        shuffle = repository.isShuffleEnabled,
                        repeatMode = repository.repeatMode,
                    )
                    uiControls.update {
                        it.copy(
                            activeTab = MainTab.NOW_PLAYING,
                            selectedFolderFilter = null,
                        )
                    }
                    if (saved.size == 1) {
                        emitFeedback(R.string.msg_folder_loaded_single, result.folderName)
                    } else {
                        emitFeedback(R.string.msg_folder_loaded_plural, saved.size, result.folderName)
                    }
                } else {
                    // Always ask the user whether to append or replace when a playlist already exists.
                    uiControls.update {
                        it.copy(
                            pendingFolderImport = FolderImportPreview(
                                folderName = result.folderName,
                                tracks = result.tracks,
                            ),
                        )
                    }
                }
            } catch (_: Exception) {
                emitFeedback(R.string.msg_scan_error)
            } finally {
                uiControls.update { it.copy(isScanning = false) }
            }
        }
    }

    fun appendPendingFolder() {
        val pending = uiControls.value.pendingFolderImport ?: return
        uiControls.update { it.copy(pendingFolderImport = null) }

        viewModelScope.launch {
            val previousCount = repository.getPlaylistSnapshot().size
            val appendResult = repository.appendTracks(pending.tracks)
            val newAddedCount = pending.tracks.size - appendResult.duplicateCount

            playbackController.appendItems(appendResult.addedTracks, previousCount)

            when {
                newAddedCount == 0 -> emitFeedback(R.string.msg_folder_all_duplicates, pending.folderName)
                appendResult.duplicateCount > 0 -> emitFeedback(
                    R.string.msg_folder_appended_duplicates,
                    newAddedCount,
                    appendResult.duplicateCount,
                )
                else -> emitFeedback(R.string.msg_folder_appended, newAddedCount, pending.folderName)
            }
        }
    }

    fun replaceWithPendingFolder() {
        val pending = uiControls.value.pendingFolderImport ?: return
        uiControls.update { it.copy(pendingFolderImport = null, selectedFolderFilter = null) }

        viewModelScope.launch {
            val replaced = repository.replaceTracks(pending.tracks)
            playbackController.replaceQueue(
                tracks = replaced,
                startIndex = 0,
                autoPlay = true,
                shuffle = repository.isShuffleEnabled,
                repeatMode = repository.repeatMode,
            )
            emitFeedback(R.string.msg_folder_replaced, replaced.size, pending.folderName)
        }
    }

    fun dismissPendingFolder() {
        uiControls.update { it.copy(pendingFolderImport = null) }
    }

    fun playTrack(track: AudioTrackEntity) {
        viewModelScope.launch {
            val allTracks = repository.getPlaylistSnapshot()
            playbackController.playTrackByUri(track.uri, allTracks)
            repository.lastTrackUri = track.uri
            repository.lastPositionMs = 0L
        }
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun skipNext() {
        playbackController.skipToNext()
    }

    fun skipPrevious() {
        playbackController.skipToPrevious()
    }

    fun seekTo(positionMs: Long) {
        playbackController.seekTo(positionMs)
    }

    fun setShuffleEnabled(enabled: Boolean) {
        if (repository.isShuffleEnabled == enabled && playbackController.state.value.isShuffleEnabled == enabled) {
            return
        }
        repository.isShuffleEnabled = enabled
        playbackController.setShuffleEnabled(enabled)
        if (enabled) {
            emitFeedback(R.string.msg_mode_random_active)
        } else {
            emitFeedback(R.string.msg_mode_linear_active)
        }
    }

    fun toggleShuffle() {
        setShuffleEnabled(!uiState.value.isShuffleEnabled)
    }

    fun cycleRepeatMode() {
        val nextMode = when (uiState.value.repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        repository.repeatMode = nextMode
        playbackController.setRepeatMode(nextMode)
    }

    fun removeTrack(track: AudioTrackEntity) {
        viewModelScope.launch {
            repository.removeTrack(track.uri)
            playbackController.removeItemByUri(track.uri)
            emitFeedback(R.string.msg_track_removed)
        }
    }

    fun requestClearPlaylist() {
        uiControls.update { it.copy(showClearDialog = true) }
    }

    fun dismissClearDialog() {
        uiControls.update { it.copy(showClearDialog = false) }
    }

    fun confirmClearPlaylist() {
        uiControls.update {
            it.copy(
                showClearDialog = false,
                selectedFolderFilter = null,
                searchQuery = "",
            )
        }
        viewModelScope.launch {
            repository.clearAll()
            playbackController.replaceQueue(emptyList(), autoPlay = false)
            emitFeedback(R.string.msg_playlist_cleared)
        }
    }

    fun updateSearchQuery(query: String) {
        uiControls.update { it.copy(searchQuery = query) }
    }

    fun selectFolderFilter(folderName: String?) {
        uiControls.update { it.copy(selectedFolderFilter = folderName) }
    }

    fun consumeFeedback(eventId: Long) {
        uiControls.update { current ->
            if (current.latestFeedback?.id == eventId) current.copy(latestFeedback = null) else current
        }
    }

    private fun emitFeedback(resId: Int, vararg args: Any) {
        val nextId = feedbackCounter.value + 1L
        feedbackCounter.value = nextId
        uiControls.update {
            it.copy(
                latestFeedback = FeedbackEvent.TextRes(
                    id = nextId,
                    resId = resId,
                    formatArgs = args.toList(),
                ),
            )
        }
    }

    private data class ControlsState(
        val activeTab: MainTab = MainTab.PLAYLIST,
        val searchQuery: String = "",
        val selectedFolderFilter: String? = null,
        val isScanning: Boolean = false,
        val pendingFolderImport: FolderImportPreview? = null,
        val showClearDialog: Boolean = false,
        val latestFeedback: FeedbackEvent? = null,
    )
}

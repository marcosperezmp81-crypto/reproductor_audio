package com.example.ui

import androidx.media3.common.Player
import com.example.data.AudioTrackEntity
import java.util.Locale

enum class MainTab {
    NOW_PLAYING,
    PLAYLIST,
}

data class FolderImportPreview(
    val folderName: String,
    val tracks: List<AudioTrackEntity>,
)

sealed interface FeedbackEvent {
    val id: Long

    data class TextRes(
        override val id: Long,
        val resId: Int,
        val formatArgs: List<Any> = emptyList(),
    ) : FeedbackEvent
}

data class MainUiState(
    val tracks: List<AudioTrackEntity> = emptyList(),
    val filteredTracks: List<AudioTrackEntity> = emptyList(),
    val availableFolders: List<String> = emptyList(),
    val selectedFolderFilter: String? = null,
    val searchQuery: String = "",
    val activeTab: MainTab = MainTab.PLAYLIST,
    val currentTrack: AudioTrackEntity? = null,
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val isScanning: Boolean = false,
    val pendingFolderImport: FolderImportPreview? = null,
    val showClearDialog: Boolean = false,
    val totalDurationMs: Long = 0L,
    val latestFeedback: FeedbackEvent? = null,
)

fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

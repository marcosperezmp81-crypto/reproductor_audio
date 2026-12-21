package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.AudioTrackEntity
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlayerSnapshot(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentMediaId: String? = null,
    val currentIndex: Int = 0,
    val mediaItemCount: Int = 0,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val lastErrorTrackTitle: String? = null,
)

class PlaybackController(
    private val context: Context,
    private val scope: CoroutineScope,
    initialShuffle: Boolean,
    initialRepeatMode: Int,
    private val onError: (trackTitle: String) -> Unit,
    private val onPositionSnapshot: (uri: String?, positionMs: Long) -> Unit,
) {
    private val _state = MutableStateFlow(
        PlayerSnapshot(
            isShuffleEnabled = initialShuffle,
            repeatMode = initialRepeatMode,
        ),
    )
    val state: StateFlow<PlayerSnapshot> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var pendingAction: ((MediaController) -> Unit)? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncSnapshot()
            if (isPlaying) startProgressLoop() else stopProgressLoop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncSnapshot()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncSnapshot()
            mediaController?.let { controller ->
                onPositionSnapshot(controller.currentMediaItem?.mediaId, controller.currentPosition.coerceAtLeast(0L))
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.update { it.copy(isShuffleEnabled = shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.update { it.copy(repeatMode = repeatMode) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val title = mediaController?.currentMediaItem?.mediaMetadata?.title?.toString()
                ?: "archivo de audio"
            _state.update { it.copy(lastErrorTrackTitle = title, isPlaying = false) }
            onError(title)
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, AudioPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    syncSnapshot()
                    if (controller.isPlaying) {
                        startProgressLoop()
                    }
                    pendingAction?.let { action ->
                        pendingAction = null
                        action(controller)
                    }
                } catch (_: Exception) {
                    // Connection failed or was cancelled during teardown.
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun release() {
        stopProgressLoop()
        mediaController?.let { controller ->
            onPositionSnapshot(controller.currentMediaItem?.mediaId, controller.currentPosition.coerceAtLeast(0L))
            controller.removeListener(playerListener)
        }
        mediaController = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }

    fun syncQueueIfEmpty(
        tracks: List<AudioTrackEntity>,
        lastTrackUri: String?,
        lastPositionMs: Long,
        shuffle: Boolean,
        repeatMode: Int,
    ) {
        withController { controller ->
            if (controller.mediaItemCount == 0 && tracks.isNotEmpty()) {
                val items = tracks.map { it.toMediaItem() }
                val startIndex = lastTrackUri?.let { uri ->
                    tracks.indexOfFirst { it.uri == uri }.takeIf { it >= 0 }
                } ?: 0
                controller.shuffleModeEnabled = shuffle
                controller.repeatMode = repeatMode
                controller.setMediaItems(items, startIndex, lastPositionMs.coerceAtLeast(0L))
                controller.prepare()
                syncSnapshot()
            }
        }
    }

    fun replaceQueue(
        tracks: List<AudioTrackEntity>,
        startIndex: Int = 0,
        autoPlay: Boolean = false,
        shuffle: Boolean = _state.value.isShuffleEnabled,
        repeatMode: Int = _state.value.repeatMode,
    ) {
        withController { controller ->
            val items = tracks.map { it.toMediaItem() }
            controller.shuffleModeEnabled = shuffle
            controller.repeatMode = repeatMode
            if (items.isEmpty()) {
                controller.stop()
                controller.clearMediaItems()
            } else {
                val safeIndex = startIndex.coerceIn(0, items.lastIndex)
                controller.setMediaItems(items, safeIndex, 0L)
                controller.prepare()
                if (autoPlay) {
                    controller.play()
                }
            }
            syncSnapshot()
        }
    }

    fun appendItems(allTracks: List<AudioTrackEntity>, previousCount: Int) {
        withController { controller ->
            if (controller.mediaItemCount == 0) {
                replaceQueue(allTracks, startIndex = 0, autoPlay = false)
                return@withController
            }
            val existingIds = (0 until controller.mediaItemCount)
                .mapNotNull { controller.getMediaItemAt(it).mediaId }
                .toSet()
            val itemsToAdd = allTracks
                .filterNot { it.uri in existingIds }
                .map { it.toMediaItem() }

            if (itemsToAdd.isNotEmpty()) {
                controller.addMediaItems(itemsToAdd)
                if (previousCount == 0) {
                    controller.prepare()
                }
            }
            syncSnapshot()
        }
    }

    fun removeItemByUri(uri: String) {
        withController { controller ->
            for (i in 0 until controller.mediaItemCount) {
                if (controller.getMediaItemAt(i).mediaId == uri) {
                    controller.removeMediaItem(i)
                    break
                }
            }
            if (controller.mediaItemCount == 0) {
                controller.stop()
            }
            syncSnapshot()
        }
    }

    fun playTrackByUri(uri: String, allTracks: List<AudioTrackEntity>) {
        withController { controller ->
            var targetIndex = -1
            for (i in 0 until controller.mediaItemCount) {
                if (controller.getMediaItemAt(i).mediaId == uri) {
                    targetIndex = i
                    break
                }
            }

            if (targetIndex >= 0) {
                controller.seekToDefaultPosition(targetIndex)
                controller.prepare()
                controller.play()
            } else {
                val fallbackIndex = allTracks.indexOfFirst { it.uri == uri }.coerceAtLeast(0)
                replaceQueue(allTracks, startIndex = fallbackIndex, autoPlay = true)
            }
            syncSnapshot()
        }
    }

    fun togglePlayPause() {
        withController { controller ->
            if (controller.isPlaying) {
                controller.pause()
            } else {
                if (controller.playbackState == Player.STATE_ENDED) {
                    controller.seekToDefaultPosition(0)
                }
                if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
                    controller.prepare()
                }
                controller.play()
            }
            syncSnapshot()
        }
    }

    fun skipToNext() {
        withController { controller ->
            if (controller.mediaItemCount == 0) return@withController
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
            } else if (controller.repeatMode == Player.REPEAT_MODE_ALL) {
                controller.seekToDefaultPosition(0)
            }
            controller.prepare()
            controller.play()
            syncSnapshot()
        }
    }

    fun skipToPrevious() {
        withController { controller ->
            if (controller.mediaItemCount == 0) return@withController
            if (controller.currentPosition > 3_500L) {
                controller.seekTo(0L)
            } else if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
            } else {
                controller.seekTo(0L)
            }
            syncSnapshot()
        }
    }

    fun seekTo(positionMs: Long) {
        withController { controller ->
            val clamped = positionMs.coerceIn(0L, controller.duration.coerceAtLeast(0L))
            controller.seekTo(clamped)
            _state.update { it.copy(currentPositionMs = clamped) }
        }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        _state.update { it.copy(isShuffleEnabled = enabled) }
        withController { controller ->
            controller.shuffleModeEnabled = enabled
            syncSnapshot()
        }
    }

    fun setRepeatMode(repeatMode: Int) {
        _state.update { it.copy(repeatMode = repeatMode) }
        withController { controller ->
            controller.repeatMode = repeatMode
            syncSnapshot()
        }
    }

    private fun withController(action: (MediaController) -> Unit) {
        val current = mediaController
        if (current != null) {
            action(current)
        } else {
            pendingAction = action
            connect()
        }
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            var tickCount = 0
            while (isActive) {
                val controller = mediaController ?: break
                val pos = controller.currentPosition.coerceAtLeast(0L)
                val dur = controller.duration.takeIf { it > 0L } ?: 0L
                _state.update {
                    it.copy(
                        currentPositionMs = pos,
                        durationMs = if (dur > 0L) dur else it.durationMs,
                    )
                }
                tickCount++
                if (tickCount % 6 == 0) {
                    onPositionSnapshot(controller.currentMediaItem?.mediaId, pos)
                }
                delay(300L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun syncSnapshot() {
        val controller = mediaController ?: return
        val currentItem = controller.currentMediaItem
        val dur = controller.duration.takeIf { it > 0L } ?: 0L
        _state.update {
            it.copy(
                isConnected = true,
                isPlaying = controller.isPlaying,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                currentMediaId = currentItem?.mediaId,
                currentIndex = controller.currentMediaItemIndex.coerceAtLeast(0),
                mediaItemCount = controller.mediaItemCount,
                currentPositionMs = controller.currentPosition.coerceAtLeast(0L),
                durationMs = dur,
                isShuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = controller.repeatMode,
            )
        }
    }

    private fun AudioTrackEntity.toMediaItem(): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist.ifBlank { folderName })
            .setAlbumTitle(album.ifBlank { folderName })
            .setExtras(
                Bundle().apply {
                    putString(EXTRA_FOLDER, folderName)
                    putString(EXTRA_EXTENSION, fileExtension)
                },
            )

        artworkPath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                metadataBuilder.setArtworkUri(Uri.fromFile(file))
            }
        }

        return MediaItem.Builder()
            .setMediaId(uri)
            .setUri(Uri.parse(uri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    companion object {
        const val EXTRA_FOLDER = "extra_folder"
        const val EXTRA_EXTENSION = "extra_extension"
    }
}

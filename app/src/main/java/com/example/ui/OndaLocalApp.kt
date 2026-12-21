package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.ui.components.ClearPlaylistDialog
import com.example.ui.components.FolderImportDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.PlaylistScreen

@Composable
fun OndaLocalApp(
    viewModel: PlayerViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var askedNotificationPermission by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Playback continues regardless of notification permission result.
    }

    val ensureNotificationPermission: () -> Unit = {
        if (!askedNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                askedNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Provider may not support persistable permissions; still attempt immediate scan.
            }
            ensureNotificationPermission()
            viewModel.onFolderSelected(treeUri)
        }
    }

    val openFolderPicker: () -> Unit = {
        folderPickerLauncher.launch(null)
    }

    LaunchedEffect(uiState.latestFeedback) {
        val event = uiState.latestFeedback ?: return@LaunchedEffect
        when (event) {
            is FeedbackEvent.TextRes -> {
                val message = if (event.formatArgs.isEmpty()) {
                    context.getString(event.resId)
                } else {
                    context.getString(event.resId, *event.formatArgs.toTypedArray())
                }
                snackbarHostState.showSnackbar(message)
            }
        }
        viewModel.consumeFeedback(event.id)
    }

    val pendingImport = uiState.pendingFolderImport
    if (pendingImport != null) {
        FolderImportDialog(
            preview = pendingImport,
            onAppend = viewModel::appendPendingFolder,
            onReplace = viewModel::replaceWithPendingFolder,
            onDismiss = viewModel::dismissPendingFolder,
        )
    }

    if (uiState.showClearDialog) {
        ClearPlaylistDialog(
            onConfirm = viewModel::confirmClearPlaylist,
            onDismiss = viewModel::dismissClearDialog,
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 840.dp

        if (!isExpandedLayout && uiState.activeTab == MainTab.NOW_PLAYING) {
            BackHandler {
                viewModel.selectTab(MainTab.PLAYLIST)
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!isExpandedLayout) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val activeTrack = uiState.currentTrack
                        if (uiState.activeTab == MainTab.PLAYLIST && activeTrack != null) {
                            MiniPlayerBar(
                                track = activeTrack,
                                isPlaying = uiState.isPlaying,
                                isShuffleEnabled = uiState.isShuffleEnabled,
                                currentPositionMs = uiState.currentPositionMs,
                                durationMs = uiState.durationMs,
                                onExpand = { viewModel.selectTab(MainTab.NOW_PLAYING) },
                                onTogglePlayPause = {
                                    ensureNotificationPermission()
                                    viewModel.togglePlayPause()
                                },
                                onNext = viewModel::skipNext,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            NavigationBarItem(
                                selected = uiState.activeTab == MainTab.PLAYLIST,
                                onClick = { viewModel.selectTab(MainTab.PLAYLIST) },
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == MainTab.PLAYLIST) {
                                            Icons.AutoMirrored.Filled.QueueMusic
                                        } else {
                                            Icons.AutoMirrored.Outlined.QueueMusic
                                        },
                                        contentDescription = stringResource(R.string.nav_playlist),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_playlist)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("nav_playlist_tab"),
                            )
                            NavigationBarItem(
                                selected = uiState.activeTab == MainTab.NOW_PLAYING,
                                onClick = { viewModel.selectTab(MainTab.NOW_PLAYING) },
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeTab == MainTab.NOW_PLAYING) {
                                            Icons.Filled.GraphicEq
                                        } else {
                                            Icons.Outlined.GraphicEq
                                        },
                                        contentDescription = stringResource(R.string.nav_now_playing),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_now_playing)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("nav_now_playing_tab"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            if (isExpandedLayout) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    NowPlayingScreen(
                        uiState = uiState,
                        onTogglePlayPause = {
                            ensureNotificationPermission()
                            viewModel.togglePlayPause()
                        },
                        onSkipNext = viewModel::skipNext,
                        onSkipPrevious = viewModel::skipPrevious,
                        onSeekTo = viewModel::seekTo,
                        onSetShuffle = viewModel::setShuffleEnabled,
                        onCycleRepeat = viewModel::cycleRepeatMode,
                        onPickFolder = openFolderPicker,
                        modifier = Modifier
                            .weight(0.46f)
                            .fillMaxHeight(),
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PlaylistScreen(
                        uiState = uiState,
                        onPickFolder = openFolderPicker,
                        onTrackClick = { track ->
                            ensureNotificationPermission()
                            viewModel.playTrack(track)
                        },
                        onRemoveTrack = viewModel::removeTrack,
                        onClearPlaylist = viewModel::requestClearPlaylist,
                        onSetShuffle = viewModel::setShuffleEnabled,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onSelectFolderFilter = viewModel::selectFolderFilter,
                        modifier = Modifier
                            .weight(0.54f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                AnimatedContent(
                    targetState = uiState.activeTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab_transition",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) { tab ->
                    when (tab) {
                        MainTab.PLAYLIST -> PlaylistScreen(
                            uiState = uiState,
                            onPickFolder = openFolderPicker,
                            onTrackClick = { track ->
                                ensureNotificationPermission()
                                viewModel.playTrack(track)
                            },
                            onRemoveTrack = viewModel::removeTrack,
                            onClearPlaylist = viewModel::requestClearPlaylist,
                            onSetShuffle = viewModel::setShuffleEnabled,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onSelectFolderFilter = viewModel::selectFolderFilter,
                        )
                        MainTab.NOW_PLAYING -> NowPlayingScreen(
                            uiState = uiState,
                            onTogglePlayPause = {
                                ensureNotificationPermission()
                                viewModel.togglePlayPause()
                            },
                            onSkipNext = viewModel::skipNext,
                            onSkipPrevious = viewModel::skipPrevious,
                            onSeekTo = viewModel::seekTo,
                            onSetShuffle = viewModel::setShuffleEnabled,
                            onCycleRepeat = viewModel::cycleRepeatMode,
                            onPickFolder = openFolderPicker,
                        )
                    }
                }
            }
        }
    }
}

package com.example.data

import android.content.Context
import androidx.media3.common.Player

class PlaybackPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isShuffleEnabled: Boolean
        get() = prefs.getBoolean(KEY_SHUFFLE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_SHUFFLE_ENABLED, value).apply()

    var repeatMode: Int
        get() = prefs.getInt(KEY_REPEAT_MODE, Player.REPEAT_MODE_ALL)
        set(value) = prefs.edit().putInt(KEY_REPEAT_MODE, value).apply()

    var lastTrackUri: String?
        get() = prefs.getString(KEY_LAST_TRACK_URI, null)
        set(value) = prefs.edit().putString(KEY_LAST_TRACK_URI, value).apply()

    var lastPositionMs: Long
        get() = prefs.getLong(KEY_LAST_POSITION_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_POSITION_MS, value).apply()

    private companion object {
        const val PREFS_NAME = "onda_local_playback_prefs"
        const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
        const val KEY_REPEAT_MODE = "repeat_mode"
        const val KEY_LAST_TRACK_URI = "last_track_uri"
        const val KEY_LAST_POSITION_MS = "last_position_ms"
    }
}

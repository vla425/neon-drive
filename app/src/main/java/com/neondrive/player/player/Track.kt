package com.neondrive.player.player

import android.net.Uri

data class Track(
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumArt: Any?
)

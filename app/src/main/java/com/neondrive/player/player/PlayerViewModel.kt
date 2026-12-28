package com.neondrive.player.player

import android.app.Application
import android.content.ContentUris
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlayerUiState(
    val title: String = "NEON DRIVE",
    val artist: String = "Добавьте музыку на устройство",
    val album: String = "",
    val albumArt: Any? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val audioSessionId: Int = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false
)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(PlayerUiState())
    val uiState = _ui.asStateFlow()

    private var tracks: List<Track> = emptyList()
    private var currentTrack: Track? = null
    private var lastArtUri: Uri? = null

    val player: ExoPlayer = ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
        )
        addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentTrack = resolveTrack(mediaItem)
                sync()
            }
            override fun onPlaybackStateChanged(playbackState: Int) = sync()
            override fun onIsPlayingChanged(isPlaying: Boolean) = sync()
            override fun onAudioSessionIdChanged(audioSessionId: Int) = sync()
        })
    }

    init {
        loadLibrary()
        viewModelScope.launch {
            while (isActive) {
                syncProgress()
                delay(400)
            }
        }
    }

    fun loadLibrary() {
        val resolver = getApplication<Application>().contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val found = mutableListOf<Track>()
        runCatching {
            resolver.query(collection, projection, selection, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val albumId = c.getLong(albumIdCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val art = if (albumId > 0) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"), albumId
                        )
                    } else null
                    found += Track(
                        uri = uri,
                        title = c.getString(titleCol) ?: "Без названия",
                        artist = c.getString(artistCol) ?: "Неизвестный исполнитель",
                        album = c.getString(albumCol) ?: "",
                        durationMs = c.getLong(durationCol),
                        albumArt = art
                    )
                }
            }
        }
        tracks = found
        if (tracks.isNotEmpty() && player.mediaItemCount == 0) {
            player.setMediaItems(tracks.map { it.toMediaItem() })
            player.prepare()
            currentTrack = tracks.first()
        }
        sync()
    }

    fun playPause() {
        if (player.mediaItemCount == 0) {
            loadLibrary()
            if (player.mediaItemCount == 0) return
        }
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
        sync()
    }

    fun next() {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
    }

    fun previous() {
        if (player.currentPosition > 3000) player.seekTo(0)
        else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
        else player.seekTo(0)
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
        syncProgress()
    }

    fun playUri(uri: Uri) {
        val app = getApplication<Application>()
        val track = buildTrackFromUri(uri)
        if (tracks.none { it.uri == uri }) tracks = tracks + track
        currentTrack = track
        player.setMediaItem(track.toMediaItem())
        player.prepare()
        player.play()
        sync()
    }

    private fun buildTrackFromUri(uri: Uri): Track {
        val app = getApplication<Application>()
        val retriever = MediaMetadataRetriever()
        var title = uri.lastPathSegment?.substringAfterLast('/') ?: "Аудиофайл"
        var artist = "Неизвестный исполнитель"
        var album = ""
        var art: Any? = null
        runCatching {
            retriever.setDataSource(app, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { album = it }
            val picture = retriever.embeddedPicture
            if (picture != null) {
                val f = File(app.cacheDir, "cover_${uri.toString().hashCode()}.jpg")
                f.writeBytes(picture)
                art = f
            }
        }
        runCatching { retriever.release() }
        return Track(uri, title, artist, album, 0L, art)
    }

    private fun resolveTrack(item: MediaItem?): Track? {
        if (item == null) return null
        val uri = item.localConfiguration?.uri ?: return null
        tracks.firstOrNull { it.uri == uri }?.let { return it }
        return currentTrack?.takeIf { it.uri == uri } ?: buildTrackFromUri(uri)
    }

    private fun Track.toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .build()
            )
            .build()

    private fun sync() {
        val track = currentTrack ?: resolveTrack(player.currentMediaItem)
        _ui.update {
            it.copy(
                title = track?.title ?: "NEON DRIVE",
                artist = track?.artist ?: "Добавьте музыку на устройство",
                album = track?.album ?: "",
                albumArt = track?.albumArt,
                isPlaying = player.isPlaying,
                durationMs = player.duration.coerceAtLeast(0L),
                audioSessionId = player.audioSessionId,
                hasNext = player.hasNextMediaItem(),
                hasPrevious = player.hasPreviousMediaItem()
            )
        }
    }

    private fun syncProgress() {
        _ui.update {
            it.copy(
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                isPlaying = player.isPlaying
            )
        }
    }

    override fun onCleared() {
        player.release()
        super.onCleared()
    }
}

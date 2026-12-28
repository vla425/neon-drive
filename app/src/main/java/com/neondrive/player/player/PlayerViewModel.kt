package com.neondrive.player.player

import android.app.Application
import android.content.Context
import android.provider.DocumentsContract
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.ContentUris
import android.media.MediaMetadataRetriever
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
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

enum class EqPreset(val label: String) {
    FLAT("FLAT"),
    BASS("BASS"),
    POP("POP"),
    ROCK("ROCK")
}

data class QueueItem(val title: String, val artist: String)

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
    val hasPrevious: Boolean = false,
    val boostPercent: Int = 100,
    val preset: EqPreset = EqPreset.FLAT,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val shuffle: Boolean = false,
    val playlist: List<QueueItem> = emptyList(),
    val currentIndex: Int = 0
)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val _ui = MutableStateFlow(PlayerUiState())
    val uiState = _ui.asStateFlow()

    private var tracks: List<Track> = emptyList()
    private var currentTrack: Track? = null
    private var effectsSession = 0
    private var equalizer: Equalizer? = null
    private var loudness: LoudnessEnhancer? = null

    private val prefs = app.getSharedPreferences("neon", Context.MODE_PRIVATE)
    private var playlistDirty = true

    val spectrum = SpectrumProcessor()

    private fun buildRenderers(context: Context) = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): AudioSink? =
            DefaultAudioSink.Builder(context)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf<AudioProcessor>(spectrum))
                .build()
    }

    val player: ExoPlayer = ExoPlayer.Builder(app, buildRenderers(app)).build().apply {
        repeatMode = Player.REPEAT_MODE_ALL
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
            override fun onRepeatModeChanged(repeatMode: Int) = sync()
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = sync()
        })
    }

    init {
        val saved = prefs.getString("last_tree", null)
        if (saved != null) loadFolder(Uri.parse(saved), false) else loadLibrary()
        viewModelScope.launch {
            while (isActive) {
                syncProgress()
                delay(400)
            }
        }
    }

    fun loadLibrary(force: Boolean = false) {
        if (!force && prefs.getString("last_tree", null) != null) return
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
            playlistDirty = true
            currentTrack = tracks.first()
        }
        sync()
    }

    fun playPause() {
        if (player.mediaItemCount == 0) {
            loadLibrary(true)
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
        val track = buildTrackFromUri(uri)
        if (tracks.none { it.uri == uri }) tracks = tracks + track
        currentTrack = track
        player.setMediaItem(track.toMediaItem())
        playlistDirty = true
        player.prepare()
        player.play()
        sync()
    }

    fun playFolder(tree: Uri) = loadFolder(tree, true)

    private fun loadFolder(tree: Uri, autoplay: Boolean) {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                val out = mutableListOf<Track>()
                runCatching {
                    scanFolder(tree, DocumentsContract.getTreeDocumentId(tree), out, 0)
                }
                out.sortedBy { it.title.lowercase() }
            }
            if (list.isEmpty()) {
                if (!autoplay) {
                    prefs.edit().remove("last_tree").apply()
                    loadLibrary(true)
                }
                return@launch
            }
            prefs.edit().putString("last_tree", tree.toString()).apply()
            tracks = list
            currentTrack = list.first()
            player.setMediaItems(list.map { it.toMediaItem() })
            playlistDirty = true
            player.prepare()
            if (autoplay) player.play()
            sync()
        }
    }

    fun playIndex(index: Int) {
        if (index !in 0 until player.mediaItemCount) return
        player.seekTo(index, 0L)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    private fun scanFolder(tree: Uri, docId: String, out: MutableList<Track>, depth: Int) {
        if (depth > 6) return
        val resolver = getApplication<Application>().contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val exts = setOf("mp3","flac","m4a","aac","ogg","oga","opus","wav","wma","ape","alac","aiff","aif","mka","amr","mid","wv","dsf")
        runCatching {
            resolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ), null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanFolder(tree, id, out, depth + 1)
                    } else if (mime.startsWith("audio/") ||
                        name.substringAfterLast('.', "").lowercase() in exts) {
                        out += Track(
                            uri = DocumentsContract.buildDocumentUriUsingTree(tree, id),
                            title = name.substringBeforeLast('.'),
                            artist = "Неизвестный исполнитель",
                            album = "",
                            durationMs = 0L,
                            albumArt = null
                        )
                    }
                }
            }
        }
    }

    fun setBoost(percent: Int) {
        val value = percent.coerceIn(100, 200)
        _ui.update { it.copy(boostPercent = value) }
        applyBoost(value)
    }

    fun setPreset(preset: EqPreset) {
        _ui.update { it.copy(preset = preset) }
        applyPreset(preset)
    }

    private fun setupEffects(session: Int) {
        if (session == 0 || session == effectsSession) return
        releaseEffects()
        effectsSession = session
        runCatching { equalizer = Equalizer(0, session).apply { enabled = true } }
        runCatching { loudness = LoudnessEnhancer(session) }
        applyPreset(_ui.value.preset)
        applyBoost(_ui.value.boostPercent)
    }

    private fun applyPreset(preset: EqPreset) {
        val eq = equalizer ?: return
        runCatching {
            val bands = eq.numberOfBands.toInt()
            if (bands <= 0) return
            val range = eq.bandLevelRange
            for (i in 0 until bands) {
                val pos = if (bands == 1) 0.5f else i.toFloat() / (bands - 1)
                val db = when (preset) {
                    EqPreset.FLAT -> 0f
                    EqPreset.BASS -> when {
                        pos < 0.33f -> 8f
                        pos < 0.66f -> 2f
                        else -> -2f
                    }
                    EqPreset.POP -> when {
                        pos < 0.33f -> 1f
                        pos < 0.66f -> 5f
                        else -> 3f
                    }
                    EqPreset.ROCK -> when {
                        pos < 0.25f -> 5f
                        pos < 0.65f -> -2f
                        else -> 4f
                    }
                }
                val level = (db * 100).toInt().coerceIn(
                    range[0].toInt(), range[1].toInt()
                ).toShort()
                eq.setBandLevel(i.toShort(), level)
            }
            eq.enabled = true
        }
    }

    private fun applyBoost(percent: Int) {
        val enhancer = loudness ?: return
        runCatching {
            val gainMb = ((percent - 100).coerceAtLeast(0) * 10)
            enhancer.setTargetGain(gainMb)
            enhancer.enabled = gainMb > 0
        }
    }

    private fun releaseEffects() {
        runCatching { equalizer?.enabled = false }
        runCatching { equalizer?.release() }
        runCatching { loudness?.enabled = false }
        runCatching { loudness?.release() }
        equalizer = null
        loudness = null
        effectsSession = 0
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
        val known = tracks.firstOrNull { it.uri == uri }
        if (known != null && known.albumArt != null) return known
        val rich = buildTrackFromUri(uri)
        val merged = if (known != null) rich.copy(
            title = if (known.title.isNotBlank() && rich.title == (uri.lastPathSegment?.substringAfterLast('/') ?: "")) known.title else rich.title
        ) else rich
        if (known != null) tracks = tracks.map { if (it.uri == uri) merged else it }
        return merged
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

    private fun buildQueue(): List<QueueItem> =
        (0 until player.mediaItemCount).map { i ->
            val md = player.getMediaItemAt(i).mediaMetadata
            QueueItem(md.title?.toString() ?: "Трек ${i + 1}", md.artist?.toString() ?: "")
        }

    private fun sync() {
        val track = currentTrack ?: resolveTrack(player.currentMediaItem)
        val queue = if (playlistDirty || player.mediaItemCount != _ui.value.playlist.size) {
            playlistDirty = false
            buildQueue()
        } else _ui.value.playlist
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
                hasPrevious = player.hasPreviousMediaItem(),
                repeatMode = player.repeatMode,
                shuffle = player.shuffleModeEnabled,
                playlist = queue,
                currentIndex = player.currentMediaItemIndex
            )
        }
        setupEffects(player.audioSessionId)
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
        releaseEffects()
        player.release()
        super.onCleared()
    }
}

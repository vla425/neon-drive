package com.neondrive.player.player

import android.app.Application
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

object PlayerHolder {
    val spectrum = SpectrumProcessor()
    private var exo: ExoPlayer? = null
    private var model: PlayerViewModel? = null

    @Synchronized
    fun player(app: Application): ExoPlayer = exo ?: build(app).also { exo = it }

    @Synchronized
    fun viewModel(app: Application): PlayerViewModel =
        model ?: PlayerViewModel(app).also { model = it }

    private fun build(app: Application): ExoPlayer {
        val factory = object : DefaultRenderersFactory(app) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink? =
                DefaultAudioSink.Builder(context)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf<AudioProcessor>(spectrum))
                    .build()
        }
        return ExoPlayer.Builder(app, factory).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
            repeatMode = Player.REPEAT_MODE_ALL
        }
    }
}

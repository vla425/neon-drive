package com.neondrive.player.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class SpectrumProcessor : BaseAudioProcessor() {

    companion object {
        const val BANDS = 48
        private const val N = 1024
    }

    private val ring = FloatArray(N)
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / (N - 1))).toFloat() }
    private var pos = 0
    private var filled = 0
    private var channels = 2
    private var sampleRate = 44100
    private var lastCompute = 0L

    @Volatile private var levels = FloatArray(BANDS)
    @Volatile private var lastInput = 0L

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val dup = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = size / (2 * channels)
        for (i in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) sum += dup.getShort().toInt()
            ring[pos] = sum / (channels * 32768f)
            pos = (pos + 1) % N
        }
        filled = min(N, filled + frames)
        val now = System.nanoTime()
        lastInput = now
        if (filled >= N && now - lastCompute > 25_000_000L) {
            lastCompute = now
            compute()
        }
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        filled = 0
        pos = 0
        ring.fill(0f)
    }

    override fun onReset() {
        onFlush()
        levels = FloatArray(BANDS)
    }

    fun snapshot(): FloatArray {
        val current = levels
        val ageMs = (System.nanoTime() - lastInput) / 1_000_000L
        if (ageMs > 120) {
            val decayed = FloatArray(BANDS) { current[it] * 0.82f }
            levels = decayed
            return decayed.copyOf()
        }
        return current.copyOf()
    }

    private fun compute() {
        for (i in 0 until N) {
            re[i] = ring[(pos + i) % N] * window[i]
            im[i] = 0f
        }
        fft()
        val old = levels
        val next = FloatArray(BANDS)
        val ratio = 16000.0 / 40.0
        for (b in 0 until BANDS) {
            val fLo = 40.0 * ratio.pow(b.toDouble() / BANDS)
            val fHi = 40.0 * ratio.pow((b + 1).toDouble() / BANDS)
            val lo = (fLo * N / sampleRate).toInt().coerceIn(1, N / 2 - 1)
            val hi = max(lo, (fHi * N / sampleRate).toInt().coerceIn(1, N / 2 - 1))
            var m = 0f
            for (k in lo..hi) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k]) / (N / 4f)
                if (mag > m) m = mag
            }
            val db = 20f * log10(m + 1e-6f)
            val tilt = 0.12f * b / BANDS
            val target = ((db + 62f) / 52f + tilt).coerceIn(0f, 1f)
            val prev = old[b]
            next[b] = if (target > prev) prev + (target - prev) * 0.7f
                      else prev * 0.86f + target * 0.14f
        }
        levels = next
    }

    private fun fft() {
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= N) {
            val ang = -2.0 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < N) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

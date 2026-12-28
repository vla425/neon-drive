package com.neondrive.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neondrive.player.player.PlayerViewModel
import com.neondrive.player.ui.NeonCarTheme
import com.neondrive.player.ui.PlayerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NeonCarTheme {
                val vm: PlayerViewModel = viewModel()
                val state by vm.uiState.collectAsStateWithLifecycle()
                val context = LocalContext.current
                var fftLevels by remember { mutableStateOf(FloatArray(44)) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { vm.loadLibrary() }

                LaunchedEffect(Unit) {
                    val needed = mutableListOf<String>()
                    val audioPerm = if (Build.VERSION.SDK_INT >= 33)
                        Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
                    if (ContextCompat.checkSelfPermission(context, audioPerm) != PackageManager.PERMISSION_GRANTED)
                        needed += audioPerm
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                        needed += Manifest.permission.RECORD_AUDIO
                    if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray())
                }

                val fileLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri: Uri? ->
                    if (uri != null) {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        vm.playUri(uri)
                    }
                }

                var visualizer by remember { mutableStateOf<Visualizer?>(null) }
                LaunchedEffect(state.audioSessionId) {
                    visualizer?.release()
                    visualizer = null
                    val session = state.audioSessionId
                    if (session != 0 && ContextCompat.checkSelfPermission(
                            context, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        runCatching {
                            val v = Visualizer(session)
                            v.captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                            v.setDataCaptureListener(
                                object : Visualizer.OnDataCaptureListener {
                                    override fun onWaveFormDataCapture(
                                        visualizer: Visualizer?, waveform: ByteArray?, samplingRate: Int
                                    ) {}
                                    override fun onFftDataCapture(
                                        visualizer: Visualizer?, fft: ByteArray?, samplingRate: Int
                                    ) {
                                        if (fft == null) return
                                        val bars = FloatArray(44)
                                        val usable = fft.size / 2
                                        for (i in bars.indices) {
                                            val idx = (Math.pow(i / 44.0, 1.7) * (usable - 1)).toInt()
                                                .coerceIn(0, usable - 1)
                                            bars[i] = ((fft[idx].toInt() and 0xFF) / 255f)
                                        }
                                        fftLevels = bars
                                    }
                                },
                                Visualizer.getMaxCaptureRate() / 2,
                                false,
                                true
                            )
                            v.enabled = true
                            visualizer = v
                        }
                    }
                }
                DisposableEffect(Unit) {
                    onDispose {
                        visualizer?.enabled = false
                        visualizer?.release()
                    }
                }

                PlayerScreen(
                    state = state,
                    fftLevels = fftLevels,
                    onPlayPause = vm::playPause,
                    onNext = vm::next,
                    onPrevious = vm::previous,
                    onSeek = vm::seekTo,
                    onOpenFile = { fileLauncher.launch(arrayOf("audio/*")) },
                    onBoostChange = vm::setBoost,
                    onPresetChange = vm::setPreset
                )
            }
        }
    }
}

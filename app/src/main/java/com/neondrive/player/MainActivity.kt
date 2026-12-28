package com.neondrive.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
import com.neondrive.player.player.PlayerHolder
import com.neondrive.player.player.SpectrumProcessor
import com.neondrive.player.ui.NeonCarTheme
import com.neondrive.player.ui.PlayerScreen

class MainActivity : ComponentActivity() {
    override fun onStop() {
        super.onStop()
        runCatching { PlayerHolder.viewModel(application).persist() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching {
            startService(Intent(this, com.neondrive.player.player.PlaybackService::class.java))
        }
        setContent {
            NeonCarTheme {
                val vm = remember { PlayerHolder.viewModel(application) }
                val state by vm.uiState.collectAsStateWithLifecycle()
                val context = LocalContext.current
                var fftLevels by remember { mutableStateOf(FloatArray(SpectrumProcessor.BANDS)) }

                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { }

                fun askNotifications() {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {
                    vm.loadLibrary()
                    askNotifications()
                }

                LaunchedEffect(Unit) {
                    val audioPerm = if (Build.VERSION.SDK_INT >= 33)
                        Manifest.permission.READ_MEDIA_AUDIO
                    else Manifest.permission.READ_EXTERNAL_STORAGE
                    if (ContextCompat.checkSelfPermission(context, audioPerm)
                        != PackageManager.PERMISSION_GRANTED
                    ) permissionLauncher.launch(audioPerm) else askNotifications()
                }

                LaunchedEffect(Unit) {
                    while (true) {
                        androidx.compose.runtime.withFrameNanos { }
                        fftLevels = vm.spectrum.snapshot()
                    }
                }

                val folderLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocumentTree()
                ) { uri: Uri? ->
                    if (uri != null) {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        vm.playFolder(uri)
                    }
                }

                PlayerScreen(
                    state = state,
                    fftLevels = fftLevels,
                    onPlayPause = vm::playPause,
                    onNext = vm::next,
                    onPrevious = vm::previous,
                    onSeek = vm::seekTo,
                    onOpenFolder = { folderLauncher.launch(null) },
                    onBoostChange = vm::setBoost,
                    onPresetChange = vm::setPreset,
                    onCycleRepeat = vm::cycleRepeat,
                    onToggleShuffle = vm::toggleShuffle,
                    onPlayIndex = vm::playIndex
                )
            }
        }
    }
}

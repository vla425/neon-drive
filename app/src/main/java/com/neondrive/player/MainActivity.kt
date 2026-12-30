package com.neondrive.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import com.neondrive.player.ui.HomeScreen
import com.neondrive.player.ui.PlayerScreen

class MainActivity : ComponentActivity() {
    private val speedTracker by lazy { SpeedTracker(this) }
    private var showPlayer by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) showPlayer = false
    }

    override fun onStart() {
        super.onStart()
        speedTracker.start()
    }

    override fun onStop() {
        super.onStop()
        speedTracker.stop()
        runCatching { PlayerHolder.viewModel(application).persist() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val neonPrefs = getSharedPreferences("neon", MODE_PRIVATE)
        if (!neonPrefs.getBoolean("car_bundled_sonata_photo_v1", false)) {
            runCatching {
                val dest = java.io.File(filesDir, "car.png")
                assets.open("sonata_tagaz_2009.png").use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                neonPrefs.edit().putBoolean("car_bundled_sonata_photo_v1", true).apply()
            }
        }
        runCatching {
            startService(Intent(this, com.neondrive.player.player.PlaybackService::class.java))
        }
        setContent {
            NeonCarTheme {
                val vm = remember { PlayerHolder.viewModel(application) }
                val state by vm.uiState.collectAsStateWithLifecycle()
                val context = LocalContext.current
                var fftLevels by remember { mutableStateOf(FloatArray(SpectrumProcessor.BANDS)) }

                var speed by remember { mutableStateOf<Int?>(null) }
                val prefs = remember { context.getSharedPreferences("neon", android.content.Context.MODE_PRIVATE) }
                var shortcuts by remember {
                    val saved = prefs.getString("shortcuts", null)
                    val initial = if (saved != null) {
                        saved.split(",").filter { it.isNotBlank() }
                    } else {
                        val defs = listOf(
                            "ru.yandex.yandexnavi",
                            "com.google.android.youtube",
                            "com.android.chrome"
                        ).filter { pkg -> context.packageManager.getLaunchIntentForPackage(pkg) != null }
                        prefs.edit().putString("shortcuts", defs.joinToString(",")).apply()
                        defs
                    }
                    mutableStateOf(initial)
                }
                var radioPkg by remember { mutableStateOf(prefs.getString("radio_pkg", null)) }

                val permsLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    vm.loadLibrary()
                    speedTracker.start()
                }

                LaunchedEffect(Unit) {
                    val wanted = buildList {
                        add(
                            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                            else Manifest.permission.READ_EXTERNAL_STORAGE
                        )
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    val missing = wanted.filter {
                        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isNotEmpty()) permsLauncher.launch(missing.toTypedArray())
                    else speedTracker.start()
                }

                LaunchedEffect(Unit) {
                    while (true) {
                        speed = speedTracker.current()
                        kotlinx.coroutines.delay(500)
                    }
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

                if (showPlayer) {
                    BackHandler(true) { showPlayer = false }
                PlayerScreen(
                    state = state,
                    fftLevels = fftLevels,
                    speedKmh = speed,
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
                } else {
                    HomeScreen(
                        state = state,
                        speedKmh = speed,
                        spectrum = fftLevels,
                        radioPkg = radioPkg,
                        shortcuts = shortcuts,
                        onPlayPause = vm::playPause,
                        onNext = vm::next,
                        onPrevious = vm::previous,
                        onOpenPlayer = { showPlayer = true },
                        onSetRadio = {
                            radioPkg = it
                            prefs.edit().putString("radio_pkg", it).apply()
                        },
                        onAddShortcut = {
                            if (it !in shortcuts) {
                                shortcuts = shortcuts + it
                                prefs.edit().putString("shortcuts", shortcuts.joinToString(",")).apply()
                            }
                        },
                        onRemoveShortcut = {
                            shortcuts = shortcuts - it
                            prefs.edit().putString("shortcuts", shortcuts.joinToString(",")).apply()
                        }
                    )
                }
            }
        }
    }
}

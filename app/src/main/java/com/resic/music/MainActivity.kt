package com.resic.music

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.resic.music.domain.model.AccentTheme
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.domain.repository.SettingsRepository
import com.resic.music.presentation.navigation.ReSicRootShell
import com.resic.music.presentation.theme.ReSicTheme
import com.resic.music.service.PlaybackController
import com.resic.music.utils.ArtworkColorExtractor
import com.resic.music.utils.ArtworkPalette
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var musicRepository: MusicRepository
    @Inject lateinit var playbackController: PlaybackController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            CoroutineScope(Dispatchers.IO).launch {
                musicRepository.scanDeviceMusic()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        requestAudioPermissionsIfNeeded()

        setContent {
            val settings by settingsRepository.observeSettings().collectAsState(
                initial = com.resic.music.domain.model.AppSettings()
            )
            val playback by playbackController.state.collectAsState()
            var adaptivePalette by remember { mutableStateOf<ArtworkPalette?>(null) }

            val activeSong = playback.currentSong
            LaunchedEffect(activeSong?.id, activeSong?.artworkUri, settings.accentTheme) {
                if (settings.accentTheme != AccentTheme.ADAPTIVE) {
                    adaptivePalette = null
                } else if (activeSong == null) {
                    adaptivePalette = ArtworkColorExtractor.fallbackFor("resic")
                } else {
                    adaptivePalette = ArtworkColorExtractor.extract(
                        context = this@MainActivity,
                        artworkUri = activeSong.artworkUri,
                        seed = "${activeSong.title} ${activeSong.artist}"
                    )
                }
            }

            ReSicTheme(settings = settings, adaptivePalette = adaptivePalette) {
                ReSicRootShell()
            }
        }
    }

    private fun requestAudioPermissionsIfNeeded() {
        val required = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                required.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                required.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                required.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        if (required.isNotEmpty()) {
            permissionLauncher.launch(required.toTypedArray())
        } else {
            CoroutineScope(Dispatchers.IO).launch {
                musicRepository.scanDeviceMusic()
            }
        }
    }
}

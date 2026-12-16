package com.resic.music.presentation.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.resic.music.domain.model.AccentTheme
import com.resic.music.domain.model.AppFontStyle
import com.resic.music.domain.model.AppSettings
import com.resic.music.domain.model.CornerShapeStyle
import com.resic.music.domain.model.NowPlayingLayout
import com.resic.music.domain.model.RepeatModeSetting
import com.resic.music.domain.model.VinylSkin
import com.resic.music.domain.repository.MusicRepository
import com.resic.music.domain.repository.SettingsRepository
import com.resic.music.presentation.components.ReSicAccentPillButton
import com.resic.music.presentation.components.ReSicGlassPillButton
import com.resic.music.presentation.components.ReSicSegmentedChip
import com.resic.music.presentation.theme.MonoTextStyle
import com.resic.music.presentation.theme.ReSicThemeTokens
import com.resic.music.presentation.theme.adaptiveGlassCard
import com.resic.music.service.AudioEffectsManager
import com.resic.music.service.PlaybackController
import com.resic.music.utils.BackgroundPlaybackHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SettingsSection(val label: String) {
    AUDIO("Audio & EQ"),
    PLAYBACK("Playback"),
    APPEARANCE("Appearance"),
    LOCAL("Local Music"),
    ABOUT("About")
}

private data class EqPresetDef(val name: String, val bandsMb: List<Short>)

private val EQ_PRESET_LIST = listOf(
    EqPresetDef("Flat", listOf(0, 0, 0, 0, 0)),
    EqPresetDef("Studio Warm", listOf(300, 200, 0, 100, 200)),
    EqPresetDef("Bass Boost", listOf(600, 400, 0, -100, 100)),
    EqPresetDef("Vocal Clarity", listOf(-200, 100, 400, 300, 100)),
    EqPresetDef("Electronic", listOf(400, 200, -100, 300, 500)),
    EqPresetDef("Acoustic", listOf(200, 100, 200, 300, 200))
)

private val EQ_BAND_LABELS = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val musicRepository: MusicRepository,
    private val audioEffectsManager: AudioEffectsManager,
    private val playbackController: PlaybackController
) : ViewModel() {
    val uiState: StateFlow<Pair<AppSettings, Int>> = combine(
        settingsRepository.observeSettings(),
        musicRepository.observeLocalSongs()
    ) { settings, songs ->
        settings to songs.size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings() to 0)

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings { prev ->
                val next = transform(prev)
                audioEffectsManager.applyConfig(next.equalizer)
                playbackController.setPlaybackSpeed(next.equalizer.playbackSpeed)
                next
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    initialSection: SettingsSection = SettingsSection.AUDIO,
    onBack: () -> Unit,
    onOpenLocalScanner: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val (settings, songsCount) = viewModel.uiState.collectAsState().value
    val accent = ReSicThemeTokens.accent
    var activeSection by remember(initialSection) { mutableStateOf(initialSection) }
    var folderInput by remember { mutableStateOf("") }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var bgReadiness by remember { mutableStateOf(BackgroundPlaybackHelper.checkReadiness(context)) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        bgReadiness = BackgroundPlaybackHelper.checkReadiness(context)
        if (!granted) {
            BackgroundPlaybackHelper.openNotificationSettings(context)
        }
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                bgReadiness = BackgroundPlaybackHelper.checkReadiness(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = accent.highlight,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Settings & Audio",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
            }
        }

        // Section Navigation Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SettingsSection.entries) { section ->
                    ReSicSegmentedChip(
                        label = section.label,
                        selected = activeSection == section,
                        onClick = { activeSection = section }
                    )
                }
            }
        }

        when (activeSection) {
            SettingsSection.AUDIO -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "5-Band Equalizer",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "Hardware Media3 AudioFX Equalizer & Bass chain",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFA1A1AA)
                                )
                            }
                            val enabled = settings.equalizer.enabled
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (enabled) accent.solidBg else Color.White.copy(alpha = 0.10f))
                                    .clickable {
                                        viewModel.update {
                                            it.copy(equalizer = it.equalizer.copy(enabled = !enabled))
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (enabled) "Enabled" else "Bypassed",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (enabled) accent.solidOnBg else Color(0xFFD4D4D8)
                                )
                            }
                        }

                        // Presets
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EQ_PRESET_LIST.forEachIndexed { idx, preset ->
                                ReSicSegmentedChip(
                                    label = preset.name,
                                    selected = settings.equalizer.presetIndex == idx,
                                    onClick = {
                                        viewModel.update {
                                            it.copy(
                                                equalizer = it.equalizer.copy(
                                                    presetIndex = idx,
                                                    bandLevelsMb = preset.bandsMb
                                                )
                                            )
                                        }
                                    }
                                )
                            }
                        }

                        // 5-Band Sliders
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(20.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            EQ_BAND_LABELS.forEachIndexed { idx, freq ->
                                val mb = settings.equalizer.bandLevelsMb.getOrElse(idx) { 0 }.toInt()
                                val db = mb / 100f
                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(freq, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD4D4D8))
                                        Text(
                                            text = if (db > 0f) "+${String.format("%.1f", db)} dB" else "${String.format("%.1f", db)} dB",
                                            style = MonoTextStyle.copy(fontSize = 12.sp),
                                            color = Color(0xFFA1A1AA)
                                        )
                                    }
                                    Slider(
                                        value = db,
                                        enabled = settings.equalizer.enabled,
                                        onValueChange = { nextDb ->
                                            val nextBands = settings.equalizer.bandLevelsMb.toMutableList()
                                            while (nextBands.size < 5) nextBands.add(0)
                                            nextBands[idx] = (nextDb * 100f).roundToInt().coerceIn(-1200, 1200).toShort()
                                            viewModel.update {
                                                it.copy(
                                                    equalizer = it.equalizer.copy(
                                                        presetIndex = -1,
                                                        bandLevelsMb = nextBands
                                                    )
                                                )
                                            }
                                        },
                                        valueRange = -12f..12f,
                                        colors = whiteSliderColors()
                                    )
                                }
                            }
                        }

                        // Bass Boost, Virtualizer, Playback Speed
                        SliderSettingCard(
                            label = "Bass Boost",
                            valueText = "${settings.equalizer.bassBoostStrength / 10}%",
                            value = settings.equalizer.bassBoostStrength.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v ->
                                viewModel.update {
                                    it.copy(equalizer = it.equalizer.copy(bassBoostStrength = v.roundToInt().toShort()))
                                }
                            }
                        )

                        SliderSettingCard(
                            label = "Spatial Virtualizer",
                            valueText = "${settings.equalizer.virtualizerStrength / 10}%",
                            value = settings.equalizer.virtualizerStrength.toFloat(),
                            range = 0f..1000f,
                            onValueChange = { v ->
                                viewModel.update {
                                    it.copy(equalizer = it.equalizer.copy(virtualizerStrength = v.roundToInt().toShort()))
                                }
                            }
                        )

                        SliderSettingCard(
                            label = "Playback Speed",
                            valueText = String.format("%.2fx", settings.equalizer.playbackSpeed),
                            value = settings.equalizer.playbackSpeed,
                            range = 0.5f..2.0f,
                            onValueChange = { spd ->
                                viewModel.update {
                                    it.copy(equalizer = it.equalizer.copy(playbackSpeed = spd))
                                }
                            }
                        )
                    }
                }
            }

            SettingsSection.PLAYBACK -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Playback Behavior", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        ToggleSettingCard(
                            title = "Auto-play when selecting tracks",
                            checked = settings.autoPlay,
                            onCheckedChange = { v -> viewModel.update { it.copy(autoPlay = v) } }
                        )
                        ToggleSettingCard(
                            title = "Resume last played song on startup",
                            checked = settings.resumeLastPlayed,
                            onCheckedChange = { v -> viewModel.update { it.copy(resumeLastPlayed = v) } }
                        )
                        ToggleSettingCard(
                            title = "Gapless playback transitions",
                            checked = settings.gaplessPlayback,
                            onCheckedChange = { v -> viewModel.update { it.copy(gaplessPlayback = v) } }
                        )
                        ToggleSettingCard(
                            title = "Start queues with shuffle enabled",
                            checked = settings.defaultShuffle,
                            onCheckedChange = { v -> viewModel.update { it.copy(defaultShuffle = v) } }
                        )
                        SliderSettingCard(
                            label = "Crossfade Duration",
                            valueText = "${settings.crossfadeSec}s",
                            value = settings.crossfadeSec.toFloat(),
                            range = 0f..12f,
                            onValueChange = { v -> viewModel.update { it.copy(crossfadeSec = v.roundToInt()) } }
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Default Repeat Behavior", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RepeatModeSetting.entries.forEach { mode ->
                                    ReSicSegmentedChip(
                                        label = when (mode) {
                                            RepeatModeSetting.OFF -> "Off"
                                            RepeatModeSetting.ALL -> "Repeat All"
                                            RepeatModeSetting.ONE -> "Repeat One"
                                        },
                                        selected = settings.defaultRepeat == mode,
                                        onClick = { viewModel.update { it.copy(defaultRepeat = mode) } }
                                    )
                                }
                            }
                        }

                        // Lockscreen & Background Playback Helper Card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Lockscreen & Background Playback",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White
                            )
                            Text(
                                text = "Local music, Audius, and Jamendo play natively with lockscreen artwork, seek progress, and Next/Previous controls. Set battery usage to Unrestricted so your phone does not pause streams when locked.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Media Notifications",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White
                                    )
                                    Text(
                                        text = if (bgReadiness.hasNotificationPermission) {
                                            "Enabled — lockscreen controls visible"
                                        } else {
                                            "Needed to display lockscreen player"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (bgReadiness.hasNotificationPermission) Color(0xFF4ADE80) else Color(0xFFFBBF24)
                                    )
                                }
                                ReSicGlassPillButton(
                                    text = if (bgReadiness.hasNotificationPermission) "Settings" else "Allow",
                                    icon = Icons.Rounded.NotificationsActive,
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = {
                                        if (!bgReadiness.hasNotificationPermission &&
                                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                        ) {
                                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            BackgroundPlaybackHelper.openNotificationSettings(context)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Background Battery Mode",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White
                                    )
                                    Text(
                                        text = if (bgReadiness.isIgnoringBatteryOptimizations) {
                                            "Unrestricted — streams stay active"
                                        } else {
                                            "Optimized — set to Unrestricted if audio stops"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (bgReadiness.isIgnoringBatteryOptimizations) Color(0xFF4ADE80) else Color(0xFFFBBF24)
                                    )
                                }
                                ReSicGlassPillButton(
                                    text = "Battery",
                                    icon = Icons.Rounded.BatteryChargingFull,
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = {
                                        BackgroundPlaybackHelper.openBatteryOptimizationSettings(context)
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            SettingsSection.APPEARANCE -> {
                item {
                    val liveAccent = ReSicThemeTokens.accent
                    val liveShapes = ReSicThemeTokens.shapes
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Appearance & Theme", style = MaterialTheme.typography.titleMedium, color = Color.White)

                        // Live Theme & Surface Preview Card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(elevated = true)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Live Style Preview",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = liveAccent.highlight
                                )
                                Text(
                                    text = "${settings.fontStyle.label} · ${settings.cornerStyle.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFA1A1AA)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(liveShapes.cardShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .border(1.dp, liveAccent.softBorder, liveShapes.cardShape)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(liveShapes.artworkShape)
                                        .background(liveAccent.solidBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "RS",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = liveAccent.solidOnBg,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Midnight Echoes",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "ReSic Studio Session · ${settings.vinylSkin.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFA1A1AA)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(liveShapes.controlShape)
                                        .background(liveAccent.solidBg)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Accent",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = liveAccent.solidOnBg,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        ToggleSettingCard(
                            title = "Pure Black AMOLED Canvas",
                            subtitle = "Uses #000000 background instead of charcoal",
                            checked = settings.pureBlackAmoled,
                            onCheckedChange = { v -> viewModel.update { it.copy(pureBlackAmoled = v) } }
                        )
                        ToggleSettingCard(
                            title = "Dynamic Album Artwork Background",
                            checked = settings.dynamicArtworkBackground,
                            onCheckedChange = { v -> viewModel.update { it.copy(dynamicArtworkBackground = v) } }
                        )
                        ToggleSettingCard(
                            title = "Smooth Vinyl & Motion Animations",
                            checked = settings.animationsEnabled,
                            onCheckedChange = { v -> viewModel.update { it.copy(animationsEnabled = v) } }
                        )
                        SliderSettingCard(
                            label = "Glass Surface Intensity",
                            valueText = "${(settings.glassIntensity * 100).roundToInt()}%",
                            value = settings.glassIntensity,
                            range = 0.2f..1.0f,
                            onValueChange = { v -> viewModel.update { it.copy(glassIntensity = v) } }
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Accent Color", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                            Text(
                                text = if (settings.accentTheme == AccentTheme.ADAPTIVE) {
                                    "Auto-matches the active song's cover art with contrast-safe text"
                                } else {
                                    "Switch to Adaptive to auto-match every track cover"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AccentTheme.entries.forEach { theme ->
                                    val label = when (theme) {
                                        AccentTheme.ADAPTIVE -> "Adaptive"
                                        else -> theme.name.lowercase().replaceFirstChar { it.uppercase() }
                                    }
                                    ReSicSegmentedChip(
                                        label = label,
                                        selected = settings.accentTheme == theme,
                                        onClick = { viewModel.update { it.copy(accentTheme = theme) } }
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Font Style", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppFontStyle.entries.forEach { style ->
                                    ReSicSegmentedChip(
                                        label = style.label,
                                        selected = settings.fontStyle == style,
                                        onClick = { viewModel.update { it.copy(fontStyle = style) } }
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Card & Cover Corners", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CornerShapeStyle.entries.forEach { corner ->
                                    ReSicSegmentedChip(
                                        label = corner.label,
                                        selected = settings.cornerStyle == corner,
                                        onClick = { viewModel.update { it.copy(cornerStyle = corner) } }
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Player Appearance", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NowPlayingLayout.entries.forEach { layout ->
                                    val label = when (layout) {
                                        NowPlayingLayout.CLASSIC -> "Classic Immersion"
                                        NowPlayingLayout.VINYL -> "Vinyl Play"
                                        NowPlayingLayout.CASSETTE -> "Retro Cassette"
                                        NowPlayingLayout.MINIMAL -> "Minimal Focus"
                                        NowPlayingLayout.FULLSCREEN -> "Full-Screen Dynamic"
                                    }
                                    ReSicSegmentedChip(
                                        label = label,
                                        selected = settings.nowPlayingLayout == layout,
                                        onClick = { viewModel.update { it.copy(nowPlayingLayout = layout) } }
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Vinyl Disc Skin", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VinylSkin.entries.forEach { skin ->
                                    ReSicSegmentedChip(
                                        label = skin.label,
                                        selected = settings.vinylSkin == skin,
                                        onClick = { viewModel.update { it.copy(vinylSkin = skin) } }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SettingsSection.LOCAL -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Local Music Library", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                Text("$songsCount tracks indexed", style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
                            }
                            ReSicAccentPillButton(
                                text = "Scanner",
                                icon = Icons.Rounded.Refresh,
                                shape = RoundedCornerShape(12.dp),
                                onClick = onOpenLocalScanner,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Excluded Folders", style = MaterialTheme.typography.titleSmall, color = Color.White)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (folderInput.isEmpty()) {
                                        Text("e.g. Podcasts, WhatsApp Audio", style = MaterialTheme.typography.bodySmall, color = Color(0xFF71717A))
                                    }
                                    BasicTextField(
                                        value = folderInput,
                                        onValueChange = { folderInput = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                        cursorBrush = SolidColor(Color.White),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                ReSicGlassPillButton(
                                    text = "Exclude",
                                    icon = Icons.Rounded.FolderOpen,
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = {
                                        val trimmed = folderInput.trim()
                                        if (trimmed.isNotEmpty()) {
                                            viewModel.update { it.copy(excludedFolders = it.excludedFolders + trimmed) }
                                            folderInput = ""
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                            if (settings.excludedFolders.isEmpty()) {
                                Text("No excluded folders configured.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF71717A))
                            } else {
                                settings.excludedFolders.forEach { folder ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(folder, style = MaterialTheme.typography.bodySmall, color = Color(0xFFE4E4E7))
                                        IconButton(
                                            onClick = {
                                                viewModel.update { it.copy(excludedFolders = it.excludedFolders - folder) }
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = Color(0xFFA1A1AA), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SettingsSection.ABOUT -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("About ReSic", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("ReSic Music Player · v1.0.0", style = MaterialTheme.typography.titleSmall, color = Color.White)
                            Text(
                                text = "Minimalist dark-glass music experience engineered with local MediaStore scanning, hardware-grade EQ, 3 Now Playing layouts, and YouTube Data API v3 discovery.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Privacy & Media Policy", style = MaterialTheme.typography.titleSmall, color = Color(0xFFE4E4E7))
                            Text(
                                text = "Local audio files stay strictly on your device. Online video discovery uses official YouTube Data API v3 metadata and embedded players without extracting or downloading streams.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFA1A1AA)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun whiteSliderColors() = SliderDefaults.colors(
    thumbColor = Color.White,
    activeTrackColor = Color.White,
    inactiveTrackColor = Color.White.copy(alpha = 0.20f)
)

@Composable
private fun ToggleSettingCard(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val accent = ReSicThemeTokens.accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE4E4E7))
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFFA1A1AA))
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = accent.solidOnBg,
                checkedTrackColor = accent.solidBg,
                uncheckedThumbColor = Color(0xFFA1A1AA),
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}

@Composable
private fun SliderSettingCard(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .adaptiveGlassCard(shape = RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = Color(0xFFD4D4D8))
            Text(valueText, style = MonoTextStyle.copy(fontSize = 12.sp), color = Color(0xFFA1A1AA))
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = whiteSliderColors()
        )
    }
}

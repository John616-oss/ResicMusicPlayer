package com.resic.music.presentation.navigation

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.resic.music.presentation.components.BottomTab
import com.resic.music.presentation.components.FloatingBottomNav
import com.resic.music.presentation.components.FloatingMiniPlayer
import com.resic.music.presentation.components.YouTubeWebPlayerHost
import com.resic.music.presentation.home.HomeScreen
import com.resic.music.presentation.library.LibraryScreen
import com.resic.music.presentation.localmusic.LocalMusicScreen
import com.resic.music.presentation.player.NowPlayingScreen
import com.resic.music.presentation.player.PlayerViewModel
import com.resic.music.presentation.search.SearchScreen
import com.resic.music.presentation.settings.SettingsScreen
import com.resic.music.presentation.settings.SettingsSection
import com.resic.music.presentation.theme.ReSicThemeTokens
import com.resic.music.utils.BackgroundPlaybackHelper

@Composable
fun ReSicRootShell(playerViewModel: PlayerViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    var activeTab by remember { mutableStateOf(BottomTab.HOME) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var settingsSection by remember { mutableStateOf(SettingsSection.AUDIO) }
    var dismissedNotifPrompt by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var readiness by remember { mutableStateOf(BackgroundPlaybackHelper.checkReadiness(context)) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        readiness = BackgroundPlaybackHelper.checkReadiness(context)
        if (!granted) {
            BackgroundPlaybackHelper.openNotificationSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                readiness = BackgroundPlaybackHelper.checkReadiness(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val playback by playerViewModel.playbackState.collectAsState()
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomClearance = navBarInset + if (playback.currentSong != null) 156.dp else 96.dp

    val navigateToTab: (BottomTab) -> Unit = { tab ->
        activeTab = tab
        navController.navigate(tab.route) {
            popUpTo(navController.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        YouTubeWebPlayerHost(
            playerViewModel = playerViewModel,
            modifier = Modifier.align(Alignment.TopStart)
        )

        if (showSettings) {
            SettingsScreen(
                initialSection = settingsSection,
                onBack = { showSettings = false },
                onOpenLocalScanner = {
                    showSettings = false
                    navigateToTab(BottomTab.LOCAL)
                }
            )
        } else {
            NavHost(
                navController = navController,
                startDestination = BottomTab.HOME.route,
                modifier = Modifier.fillMaxSize()
            ) {
                composable(BottomTab.HOME.route) {
                    HomeScreen(
                        bottomClearance = bottomClearance,
                        onOpenSettings = {
                            settingsSection = SettingsSection.APPEARANCE
                            showSettings = true
                        },
                        onOpenEqualizer = {
                            settingsSection = SettingsSection.AUDIO
                            showSettings = true
                        },
                        onNavigateLocal = { navigateToTab(BottomTab.LOCAL) },
                        onNavigateSearch = { navigateToTab(BottomTab.SEARCH) }
                    )
                }
                composable(BottomTab.LIBRARY.route) {
                    LibraryScreen(bottomClearance = bottomClearance)
                }
                composable(BottomTab.LOCAL.route) {
                    LocalMusicScreen(bottomClearance = bottomClearance)
                }
                composable(BottomTab.SEARCH.route) {
                    SearchScreen(bottomClearance = bottomClearance)
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                if (playback.currentSong != null &&
                    !playback.isYouTubeTrack &&
                    !readiness.hasNotificationPermission &&
                    !dismissedNotifPrompt
                ) {
                    val accent = ReSicThemeTokens.accent
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xEB111218))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Enable notifications to show lockscreen artwork & controls.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE4E4E7),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Enable",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = accent.highlight,
                                modifier = Modifier
                                    .clickable {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            BackgroundPlaybackHelper.openNotificationSettings(context)
                                        }
                                    }
                                    .padding(vertical = 2.dp)
                            )
                            Text(
                                text = "Hide",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFA1A1AA),
                                modifier = Modifier
                                    .clickable { dismissedNotifPrompt = true }
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                }

                playback.playbackError?.let { errMsg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xE6291218))
                            .border(1.dp, Color(0x66F87171), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFEE2E2),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Dismiss",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFCA5A5),
                            modifier = Modifier
                                .clickable { playerViewModel.dismissPlaybackError() }
                                .padding(start = 10.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                }

                val progress = if (playback.durationMs > 0L) {
                    playback.positionMs.toFloat() / playback.durationMs.toFloat()
                } else 0f

                FloatingMiniPlayer(
                    song = playback.currentSong,
                    isPlaying = playback.isPlaying,
                    progress = progress,
                    onTogglePlay = playerViewModel::togglePlayPause,
                    onNext = playerViewModel::next,
                    onExpand = { showNowPlaying = true }
                )

                if (playback.currentSong != null) {
                    Spacer(Modifier.height(4.dp))
                }

                FloatingBottomNav(
                    activeTab = activeTab,
                    onSelectTab = navigateToTab
                )
            }
        }

        if (showNowPlaying && playback.currentSong != null) {
            NowPlayingScreen(
                activeTab = activeTab,
                onClose = { showNowPlaying = false },
                onNavigateTab = { tab ->
                    showNowPlaying = false
                    navigateToTab(tab)
                },
                onOpenEqualizer = {
                    showNowPlaying = false
                    settingsSection = SettingsSection.AUDIO
                    showSettings = true
                }
            )
        }
    }
}

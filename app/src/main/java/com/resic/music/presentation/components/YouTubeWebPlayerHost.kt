package com.resic.music.presentation.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.resic.music.presentation.player.PlayerViewModel
import com.resic.music.service.YouTubePlayerCommand
import com.resic.music.service.youtubeVideoIdOrNull
import kotlin.math.roundToLong

private class YouTubeAudioBridge(
    private val onState: (String, Int) -> Unit,
    private val onProgress: (String, Long, Long) -> Unit,
    private val onError: (String) -> Unit
) {
    @JavascriptInterface
    fun onPlayerState(videoId: String, state: Int) {
        onState(videoId, state)
    }

    @JavascriptInterface
    fun onProgress(videoId: String, currentSec: Double, durationSec: Double) {
        if (!currentSec.isNaN() && !currentSec.isInfinite() &&
            !durationSec.isNaN() && !durationSec.isInfinite() && durationSec > 0.0
        ) {
            onProgress(
                videoId,
                (currentSec * 1000.0).roundToLong().coerceAtLeast(0L),
                (durationSec * 1000.0).roundToLong().coerceAtLeast(0L)
            )
        }
    }

    @JavascriptInterface
    fun onPlayerError(videoId: String) {
        onError(videoId)
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface", "ClickableViewAccessibility")
@Composable
fun YouTubeWebPlayerHost(
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier
) {
    val playback by playerViewModel.playbackState.collectAsState()
    val activeVideoId = playback.currentSong?.youtubeVideoIdOrNull()
    val safeActiveVideoId = remember(activeVideoId) {
        activeVideoId?.filter { it.isLetterOrDigit() || it == '-' || it == '_' }?.takeIf { it.isNotEmpty() }
    }

    var hasInitializedYouTube by remember { mutableStateOf(false) }
    LaunchedEffect(safeActiveVideoId) {
        if (safeActiveVideoId != null) {
            hasInitializedYouTube = true
        }
    }

    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val focusListener = remember(playerViewModel) {
        AudioManager.OnAudioFocusChangeListener { focusChange ->
            if (focusChange == AudioManager.AUDIOFOCUS_LOSS ||
                focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
            ) {
                playerViewModel.pauseFromAudioFocus()
            }
        }
    }
    val focusRequest = remember(focusListener) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
    }

    LaunchedEffect(playback.isYouTubeTrack, playback.isPlaying) {
        if (playback.isYouTubeTrack && playback.isPlaying) {
            audioManager.requestAudioFocus(focusRequest)
        } else {
            audioManager.abandonAudioFocusRequest(focusRequest)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioManager.abandonAudioFocusRequest(focusRequest)
        }
    }

    if (!hasInitializedYouTube) return

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedVideoId by remember { mutableStateOf<String?>(null) }
    var initialHtmlLoaded by remember { mutableStateOf(false) }

    val initialVideoId = remember { safeActiveVideoId ?: "" }
    val embedHtml = remember(initialVideoId) {
        """
        <!DOCTYPE html>
        <html>
          <body style="margin:0;padding:0;background:#000;overflow:hidden;">
            <div id="player" style="position:fixed;inset:0;width:100%;height:100%;"></div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
              var ytPlayer = null;
              var playerReady = false;
              var activeVid = '$initialVideoId';
              var wantsPlay = true;
              var targetRate = 1.0;

              function emitState(code) {
                if (window.ReSicBridge && activeVid) {
                  window.ReSicBridge.onPlayerState(activeVid, code);
                }
              }

              function onYouTubeIframeAPIReady() {
                ytPlayer = new YT.Player('player', {
                  width: '100%',
                  height: '100%',
                  host: 'https://www.youtube-nocookie.com',
                  videoId: activeVid,
                  playerVars: {
                    autoplay: 1,
                    enablejsapi: 1,
                    origin: 'https://www.youtube-nocookie.com',
                    rel: 0,
                    modestbranding: 1,
                    playsinline: 1
                  },
                  events: {
                    onReady: function(ev) {
                      playerReady = true;
                      try {
                        ev.target.setPlaybackRate(targetRate);
                        if (wantsPlay && activeVid) {
                          ev.target.playVideo();
                        } else {
                          ev.target.pauseVideo();
                        }
                      } catch (e) {}
                    },
                    onStateChange: function(ev) {
                      emitState(ev.data);
                      if ((ev.data === 5 || ev.data === -1) && wantsPlay && activeVid) {
                        try { ev.target.playVideo(); } catch (e) {}
                      }
                    },
                    onError: function() {
                      if (window.ReSicBridge && activeVid) {
                        window.ReSicBridge.onPlayerError(activeVid);
                      }
                    }
                  }
                });
              }

              window.resicLoad = function(vid, shouldPlay, rate) {
                activeVid = vid || '';
                wantsPlay = !!shouldPlay;
                targetRate = rate || 1.0;
                if (!playerReady || !ytPlayer) return;
                try {
                  if (!activeVid) {
                    ytPlayer.pauseVideo();
                    return;
                  }
                  ytPlayer.loadVideoById(activeVid);
                  ytPlayer.setPlaybackRate(targetRate);
                  if (wantsPlay) {
                    ytPlayer.playVideo();
                  } else {
                    ytPlayer.pauseVideo();
                  }
                } catch (e) {}
              };

              window.resicPlay = function() {
                wantsPlay = true;
                if (playerReady && ytPlayer) {
                  try { ytPlayer.playVideo(); } catch (e) {}
                }
              };

              window.resicPause = function() {
                wantsPlay = false;
                if (playerReady && ytPlayer) {
                  try { ytPlayer.pauseVideo(); } catch (e) {}
                }
              };

              window.resicSeek = function(sec) {
                if (playerReady && ytPlayer) {
                  try { ytPlayer.seekTo(sec, true); } catch (e) {}
                }
              };

              window.resicSetRate = function(rate) {
                targetRate = rate || 1.0;
                if (playerReady && ytPlayer) {
                  try { ytPlayer.setPlaybackRate(targetRate); } catch (e) {}
                }
              };

              setInterval(function() {
                if (!playerReady || !ytPlayer || !activeVid) return;
                try {
                  if (ytPlayer.getPlayerState && ytPlayer.getPlayerState() === 1) {
                    var cur = ytPlayer.getCurrentTime ? ytPlayer.getCurrentTime() : 0;
                    var dur = ytPlayer.getDuration ? ytPlayer.getDuration() : 0;
                    if (window.ReSicBridge && dur > 0) {
                      window.ReSicBridge.onProgress(activeVid, cur, dur);
                    }
                  }
                } catch (e) {}
              }, 500);
            </script>
          </body>
        </html>
        """.trimIndent()
    }

    LaunchedEffect(safeActiveVideoId, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (safeActiveVideoId == null) {
            if (lastLoadedVideoId != null) {
                lastLoadedVideoId = null
                wv.evaluateJavascript("window.resicPause && window.resicPause();", null)
            }
            return@LaunchedEffect
        }
        if (!initialHtmlLoaded) {
            initialHtmlLoaded = true
            lastLoadedVideoId = safeActiveVideoId
        } else if (lastLoadedVideoId != safeActiveVideoId) {
            lastLoadedVideoId = safeActiveVideoId
            val shouldPlay = playback.isPlaying
            val speed = playback.playbackSpeed
            wv.evaluateJavascript(
                "window.resicLoad && window.resicLoad('$safeActiveVideoId', $shouldPlay, $speed);",
                null
            )
        }
    }

    LaunchedEffect(webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        playerViewModel.youTubeCommands.collect { cmd ->
            when (cmd) {
                is YouTubePlayerCommand.SetPlaying -> {
                    val fn = if (cmd.playing) "window.resicPlay && window.resicPlay();"
                    else "window.resicPause && window.resicPause();"
                    wv.evaluateJavascript(fn, null)
                }
                is YouTubePlayerCommand.SeekTo -> {
                    wv.evaluateJavascript("window.resicSeek && window.resicSeek(${cmd.seconds});", null)
                }
                is YouTubePlayerCommand.SetPlaybackRate -> {
                    wv.evaluateJavascript("window.resicSetRate && window.resicSetRate(${cmd.rate});", null)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    // Active non-zero off-interaction audio surface so Chromium keeps audio playback unthrottled
    Box(
        modifier = modifier
            .size(width = 200.dp, height = 113.dp)
            .alpha(0.005f)
    ) {
        AndroidView(
            modifier = Modifier.size(width = 200.dp, height = 113.dp),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    setOnTouchListener { _, _ -> true }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    webChromeClient = object : WebChromeClient() {
                        override fun getDefaultVideoPoster(): Bitmap =
                            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            if (request?.isForMainFrame == true) {
                                val currentId = lastLoadedVideoId
                                if (currentId != null) {
                                    playerViewModel.onYouTubeError(currentId)
                                }
                            }
                        }
                    }
                    addJavascriptInterface(
                        YouTubeAudioBridge(
                            onState = { vid, code ->
                                post { playerViewModel.onYouTubeStateChanged(vid, code) }
                            },
                            onProgress = { vid, posMs, durMs ->
                                post { playerViewModel.onYouTubeProgress(vid, posMs, durMs) }
                            },
                            onError = { vid ->
                                post { playerViewModel.onYouTubeError(vid) }
                            }
                        ),
                        "ReSicBridge"
                    )
                    loadDataWithBaseURL(
                        "https://www.youtube-nocookie.com",
                        embedHtml,
                        "text/html",
                        "utf-8",
                        null
                    )
                    webViewRef = this
                }
            }
        )
    }
}

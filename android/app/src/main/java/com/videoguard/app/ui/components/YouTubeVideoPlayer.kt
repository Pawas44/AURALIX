package com.videoguard.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.view.MotionEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.videoguard.app.service.PlaybackController

class BackgroundPlayWebView(context: Context) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        // Report VISIBLE so Chromium does not kill audio decoder in background
        super.onWindowVisibilityChanged(View.VISIBLE)
    }

    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        super.dispatchWindowVisibilityChanged(View.VISIBLE)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, View.VISIBLE)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(true)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        // Delegate all touch events to Compose layer so native YouTube controls handle them
        return false
    }
}

class YouTubeBridge(
    private val readyCallback: () -> Unit,
    private val stateChangeCallback: (Int) -> Unit,
    private val timeUpdateCallback: (Float, Float) -> Unit
) {
    @JavascriptInterface
    fun onReady() {
        readyCallback()
    }

    @JavascriptInterface
    fun onStateChange(state: Int) {
        stateChangeCallback(state)
    }

    @JavascriptInterface
    fun onTimeUpdate(currentTime: Float, duration: Float) {
        timeUpdateCallback(currentTime, duration)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeVideoPlayer(
    videoId: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
    onStateChange: (Int) -> Unit = {}
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentLoadedId by remember { mutableStateOf<String?>(null) }

    // Register with PlaybackController so transport buttons execute JS commands directly
    DisposableEffect(webViewRef) {
        PlaybackController.setCommandListener { command ->
            if (PlaybackController.isOfflineModeActive) {
                // Ignore WebView commands when offline playback is active
                return@setCommandListener
            }
            if (command.startsWith("loadVideo('") && command.endsWith("')")) {
                currentLoadedId = command.removePrefix("loadVideo('").removeSuffix("')")
            }
            webViewRef?.post {
                webViewRef?.evaluateJavascript(command, null)
            }
        }
        onDispose {
            PlaybackController.setCommandListener(null)
        }
    }

    // Video ID updates (skip blank pre-warm id)
    LaunchedEffect(videoId) {
        if (PlaybackController.isOfflineModeActive) {
            webViewRef?.evaluateJavascript("stopVideo();", null)
            return@LaunchedEffect
        }
        if (videoId.isBlank()) return@LaunchedEffect
        if (currentLoadedId != videoId) {
            currentLoadedId = videoId
            webViewRef?.evaluateJavascript("loadVideo('$videoId');", null)
        }
    }

    // Play/Pause sync from Compose state
    LaunchedEffect(isPlaying) {
        if (PlaybackController.isOfflineModeActive) {
            webViewRef?.evaluateJavascript("stopVideo();", null)
            return@LaunchedEffect
        }
        webViewRef?.evaluateJavascript("setPlaybackState($isPlaying);", null)
    }

    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        // In hidden audio-only mode (!isVisible), skip forcing 1080p video frames so audio starts fast
        val initialYtQuality = if (!isVisible) {
            "default"
        } else when {
            PlaybackController.playbackQuality.value.contains("Auto", ignoreCase = true) -> "default"
            PlaybackController.playbackQuality.value.contains("720") -> "hd720"
            PlaybackController.playbackQuality.value.contains("480") -> "large"
            PlaybackController.playbackQuality.value.contains("360") -> "medium"
            else -> "hd1080"
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                BackgroundPlayWebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(AndroidColor.BLACK)
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)

                    settings.apply {
                        javaScriptEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        domStorageEnabled = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                        allowContentAccess = true
                        allowFileAccess = true
                        allowFileAccessFromFileURLs = true
                        allowUniversalAccessFromFileURLs = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    }

                    webChromeClient = WebChromeClient()

                    val chromeUserAgent = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                    settings.userAgentString = chromeUserAgent
                    webViewClient = WebViewClient()

                    val bridge = YouTubeBridge(
                        readyCallback = {
                            post {
                                if (PlaybackController.isOfflineModeActive || currentLoadedId.isNullOrBlank()) {
                                    if (PlaybackController.isOfflineModeActive) evaluateJavascript("stopVideo();", null)
                                    return@post
                                }
                                evaluateJavascript("setPlaybackState($isPlaying);", null)
                                if (isVisible) {
                                    evaluateJavascript("setPlaybackQuality('$initialYtQuality');", null)
                                }
                                if (PlaybackController.isCaptionsEnabled.value) {
                                    evaluateJavascript("setCaptions(true);", null)
                                }
                            }
                        },
                        stateChangeCallback = { state ->
                            if (PlaybackController.isOfflineModeActive) {
                                // Strictly suppress WebView state callbacks during offline playback
                                return@YouTubeBridge
                            }
                            // Synchronize player state with PlaybackController
                            when (state) {
                                1 -> PlaybackController.setPlayingState(true)   // PLAYING
                                2 -> PlaybackController.setPlayingState(false)  // PAUSED
                                0 -> {
                                    // Guard against transient state 0 dispatched prematurely during loading/buffering
                                    if (PlaybackController.isSongFinished()) {
                                        if (PlaybackController.isLoopEnabled.value) {
                                            PlaybackController.seekTo(0f)
                                            PlaybackController.play()
                                        } else if (PlaybackController.isAutoplayEnabled.value) {
                                            PlaybackController.nextTrack()
                                        } else {
                                            PlaybackController.pause()
                                        }
                                    } else {
                                        android.util.Log.d("YouTubeVideoPlayer", "Debounced premature state 0: current=${PlaybackController.currentTimeSeconds.value}, duration=${PlaybackController.durationSeconds.value}")
                                    }
                                }
                            }
                            onStateChange(state)
                        },
                        timeUpdateCallback = { current, duration ->
                            if (PlaybackController.isOfflineModeActive) {
                                return@YouTubeBridge
                            }
                            PlaybackController.updateProgress(current, duration)
                        }
                    )
                    addJavascriptInterface(bridge, "AndroidBridge")

                    val htmlData = getYouTubePlayerHtml(videoId, initialYtQuality)
                    loadDataWithBaseURL("https://www.youtube-nocookie.com", htmlData, "text/html", "UTF-8", null)

                    webViewRef = this
                }
            },
            update = { webView ->
                webViewRef = webView
                webView.alpha = if (isVisible) 1f else 0f
                if (!isVisible) {
                    webView.translationX = -50000f
                    webView.translationY = -50000f
                } else {
                    webView.translationX = 0f
                    webView.translationY = 0f
                }
            }
        )
    }
}

private fun getYouTubePlayerHtml(videoId: String, quality: String = "hd1080"): String {
    return """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <style>
            * { margin: 0; padding: 0; box-sizing: border-box; }
            body, html { width: 100%; height: 100%; background-color: #000; overflow: hidden; pointer-events: none; user-select: none; }
            #player-wrapper { width: 100%; height: 100%; position: relative; overflow: hidden; background-color: #000; }
            #player { width: 100%; height: 100%; position: absolute; top: 0; left: 0; border: none; }
            .ytPlayerControlsContainerHost,
            .ytPlayerControlsContainerRendered,
            .ytmCustomControlHost,
            .ytmWatchPlayerControlsHost,
            .player-controls-content,
            .player-controls-background-container,
            .player-controls-background,
            .player-controls-top,
            .player-controls-middle,
            .player-controls-bottom,
            .ytwPlayerTopControlsHost,
            .ytwPlayerBottomControlsHost,
            .ytwPlayerMiddleControlsHost,
            .ytmVideoInfoHost,
            .ytwPlayerSeekOverlayHost,
            .ytwPlayerFullscreenControlsHost,
            .ytp-player-content,
            .ytp-unmute,
            .ytp-chrome-top,
            .ytp-show-cards-title,
            .ytp-pause-overlay,
            .ytp-pause-overlay-container,
            .ytp-youtube-button,
            .ytp-watermark,
            .ytp-copylink-button,
            .ytp-impression-link,
            .ytp-title,
            .ytp-title-text,
            .ytp-title-channel,
            .ytp-endscreen-content,
            .ytp-ce-element,
            .ytp-cards-teaser,
            .ytp-cards-button,
            .ytp-gradient-top,
            .ytp-gradient-bottom,
            .ytp-chrome-bottom,
            .ytp-scroll-min {
                display: none !important;
                opacity: 0 !important;
                visibility: hidden !important;
                pointer-events: none !important;
                height: 0 !important;
                width: 0 !important;
            }
          </style>
          <script>
            window.userWantsPlay = ${if (videoId.isNotBlank()) "true" else "false"};
            window.isLoadingNewVideo = false;
            window.currentVideoId = '$videoId';
            window.pendingSeekTime = null;
            window.lastSeekTimestamp = 0;
            window.targetQuality = '$quality';

            try {
              localStorage.setItem('yt-player-quality', JSON.stringify({
                data: JSON.stringify({ quality: 1080, previousQuality: 1080 }),
                expiration: Date.now() + 31536000000,
                creation: Date.now()
              }));
              localStorage.setItem('yt-player-sticky-quality', '$quality');
              sessionStorage.setItem('yt-player-quality', '$quality');
            } catch(e) {}

            try {
              Object.defineProperty(document, 'hidden', { get: function() { return false; } });
              Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; } });
              Object.defineProperty(document, 'webkitVisibilityState', { get: function() { return 'visible'; } });
              document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
              window.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
              window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
              window.addEventListener('blur', function(e) { e.stopImmediatePropagation(); }, true);
            } catch(e) {}

            function stopVideo() {
              window.userWantsPlay = false;
              window.isLoadingNewVideo = false;
              window.pendingSeekTime = null;
              try {
                if (window.ytPlayer && typeof window.ytPlayer.stopVideo === 'function') {
                  window.ytPlayer.stopVideo();
                } else if (window.ytPlayer && typeof window.ytPlayer.pauseVideo === 'function') {
                  window.ytPlayer.pauseVideo();
                }
                var vids = document.getElementsByTagName('video');
                for (var i = 0; i < vids.length; i++) {
                  vids[i].pause();
                  vids[i].currentTime = 0;
                }
                var iframe = document.getElementById('player');
                if (iframe && iframe.contentWindow) {
                  iframe.contentWindow.postMessage(JSON.stringify({
                    "event": "command",
                    "func": "stopVideo",
                    "args": ""
                  }), '*');
                }
              } catch(e) {}
            }

            function pauseVideo() {
              window.userWantsPlay = false;
              window.isLoadingNewVideo = false;
              try {
                if (window.ytPlayer && typeof window.ytPlayer.pauseVideo === 'function') {
                  window.ytPlayer.pauseVideo();
                }
                var vids = document.getElementsByTagName('video');
                for (var i = 0; i < vids.length; i++) {
                  vids[i].pause();
                }
                var iframe = document.getElementById('player');
                if (iframe && iframe.contentWindow) {
                  iframe.contentWindow.postMessage(JSON.stringify({
                    "event": "command",
                    "func": "pauseVideo",
                    "args": ""
                  }), '*');
                }
              } catch(e) {}
            }

            function setPlaybackState(play) {
              window.userWantsPlay = play;
              if (play) {
                if (window.ytPlayer && typeof window.ytPlayer.playVideo === 'function') {
                  window.ytPlayer.playVideo();
                } else {
                  var iframe = document.getElementById('player');
                  if (iframe && iframe.contentWindow) {
                    iframe.contentWindow.postMessage(JSON.stringify({
                      "event": "command",
                      "func": "playVideo",
                      "args": ""
                    }), '*');
                  }
                }
              } else {
                window.isLoadingNewVideo = false;
                if (window.ytPlayer && typeof window.ytPlayer.pauseVideo === 'function') {
                  window.ytPlayer.pauseVideo();
                } else {
                  var iframe = document.getElementById('player');
                  if (iframe && iframe.contentWindow) {
                    iframe.contentWindow.postMessage(JSON.stringify({
                      "event": "command",
                      "func": "pauseVideo",
                      "args": ""
                    }), '*');
                  }
                }
              }
            }

            function loadVideo(id) {
              window.currentVideoId = id;
              window.userWantsPlay = true;
              window.isLoadingNewVideo = true;
              window.trackLoadTimestamp = Date.now();
              window.didResetResumePos = false;
              setTimeout(function() {
                if (window.currentVideoId === id) {
                  window.isLoadingNewVideo = false;
                }
              }, 2200);

              if (window.ytPlayer && typeof window.ytPlayer.loadVideoById === 'function') {
                try {
                  window.ytPlayer.loadVideoById({
                    'videoId': id,
                    'startSeconds': 0
                  });
                } catch(e) {
                  try {
                    window.ytPlayer.loadVideoById(id, 0);
                  } catch(e2) {}
                }
              } else {
                var iframe = document.getElementById('player');
                if (iframe && iframe.contentWindow) {
                  iframe.contentWindow.postMessage(JSON.stringify({
                    "event": "command",
                    "func": "loadVideoById",
                    "args": [id, 0]
                  }), '*');
                  iframe.contentWindow.postMessage(JSON.stringify({
                    "event": "command",
                    "func": "playVideo",
                    "args": ""
                  }), '*');
                }
              }
            }

            function seekTo(seconds) {
              window.pendingSeekTime = seconds;
              window.lastSeekTimestamp = Date.now();
              if (window.ytPlayer && window.ytPlayer.seekTo) {
                window.ytPlayer.seekTo(seconds, true);
              }
            }

            function seekBy(seconds) {
              if (window.ytPlayer && window.ytPlayer.getCurrentTime && window.ytPlayer.seekTo) {
                var cur = window.ytPlayer.getCurrentTime();
                var target = cur + seconds;
                window.pendingSeekTime = target;
                window.lastSeekTimestamp = Date.now();
                window.ytPlayer.seekTo(target, true);
              }
            }

            function setPlaybackRate(rate) {
              if (window.ytPlayer && window.ytPlayer.setPlaybackRate) {
                window.ytPlayer.setPlaybackRate(rate);
              }
            }

            function enforceVideoQuality(quality) {
              var q = quality || window.targetQuality || '$quality';
              if (q === 'default' || q === 'auto' || q.indexOf('1080') !== -1) {
                q = 'hd1080';
              } else if (q.indexOf('720') !== -1) {
                q = 'hd720';
              } else if (q.indexOf('480') !== -1) {
                q = 'large';
              } else if (q.indexOf('360') !== -1) {
                q = 'medium';
              }
              window.targetQuality = q;

              // 1. YouTube IFrame API YT.Player instance
              try {
                if (window.ytPlayer) {
                  if (typeof window.ytPlayer.setPlaybackQualityRange === 'function') {
                    window.ytPlayer.setPlaybackQualityRange(q, q);
                  }
                  if (typeof window.ytPlayer.setPlaybackQuality === 'function') {
                    window.ytPlayer.setPlaybackQuality(q);
                  }
                  if (typeof window.ytPlayer.setSuggestedQuality === 'function') {
                    window.ytPlayer.setSuggestedQuality(q);
                  }
                }
              } catch(e) {}

              // 2. Direct DOM access to internal HTML5 movie_player inside same-origin iframe
              try {
                var iframe = document.getElementById('player');
                if (iframe) {
                  var doc = iframe.contentDocument || (iframe.contentWindow ? iframe.contentWindow.document : null);
                  if (doc) {
                    var mp = doc.getElementById('movie_player') || (doc.querySelector && doc.querySelector('.html5-video-player'));
                    if (mp) {
                      var chosen = q;
                      if (typeof mp.getAvailableQualityLevels === 'function') {
                        var levels = mp.getAvailableQualityLevels();
                        if (levels && levels.length > 0 && levels.indexOf(chosen) === -1) {
                          if (q === 'hd1080') {
                            for (var i = 0; i < levels.length; i++) {
                              if (levels[i] === 'hd1080' || levels[i] === 'hd720' || levels[i] === 'large') {
                                chosen = levels[i];
                                break;
                              }
                            }
                          } else if (q === 'hd720') {
                            for (var i = 0; i < levels.length; i++) {
                              if (levels[i] === 'hd720' || levels[i] === 'large' || levels[i] === 'medium') {
                                chosen = levels[i];
                                break;
                              }
                            }
                          }
                          if (!chosen || levels.indexOf(chosen) === -1) {
                            chosen = levels[0];
                          }
                        }
                      }
                      if (typeof mp.setPlaybackQualityRange === 'function') {
                        mp.setPlaybackQualityRange(chosen, chosen);
                      }
                      if (typeof mp.setPlaybackQuality === 'function') {
                        mp.setPlaybackQuality(chosen);
                      }
                      if (typeof mp.setSuggestedQuality === 'function') {
                        mp.setSuggestedQuality(chosen);
                      }
                    }
                  }

                  // 3. PostMessage to embed iframe
                  if (iframe.contentWindow) {
                    iframe.contentWindow.postMessage(JSON.stringify({
                      "event": "command",
                      "func": "setPlaybackQualityRange",
                      "args": [q, q]
                    }), '*');
                    iframe.contentWindow.postMessage(JSON.stringify({
                      "event": "command",
                      "func": "setPlaybackQuality",
                      "args": [q]
                    }), '*');
                  }
                }
              } catch(e) {}
            }

            function setPlaybackQuality(quality) {
              enforceVideoQuality(quality);
            }

            function setVolume(vol) {
              if (window.ytPlayer && window.ytPlayer.setVolume) {
                window.ytPlayer.setVolume(vol);
              }
            }

            function setCaptions(enabled) {
              if (window.ytPlayer) {
                try {
                  if (enabled) {
                    window.ytPlayer.loadModule("captions");
                    window.ytPlayer.setOption("captions", "track", {"languageCode": "en"});
                    window.ytPlayer.setOption("captions", "reload", true);
                  } else {
                    window.ytPlayer.unloadModule("captions");
                  }
                } catch(e) {}
              }
            }

            function cleanEmbedDOM() {
              try {
                var iframe = document.getElementById('player');
                if (!iframe) return;
                var doc = iframe.contentDocument || (iframe.contentWindow ? iframe.contentWindow.document : null);
                if (!doc) return;

                if (!doc.getElementById('vg-clean-style')) {
                  var style = doc.createElement('style');
                  style.id = 'vg-clean-style';
                  style.textContent = [
                    '.ytPlayerControlsContainerHost,',
                    '.ytPlayerControlsContainerRendered,',
                    '.ytmCustomControlHost,',
                    '.ytmWatchPlayerControlsHost,',
                    '.player-controls-content,',
                    '.player-controls-background-container,',
                    '.player-controls-background,',
                    '.player-controls-top,',
                    '.player-controls-middle,',
                    '.player-controls-bottom,',
                    '.ytwPlayerTopControlsHost,',
                    '.ytwPlayerBottomControlsHost,',
                    '.ytwPlayerMiddleControlsHost,',
                    '.ytmVideoInfoHost,',
                    '.ytwPlayerSeekOverlayHost,',
                    '.ytwPlayerFullscreenControlsHost,',
                    '.ytp-player-content,',
                    '.ytp-unmute,',
                    '.ytp-chrome-top,',
                    '.ytp-show-cards-title,',
                    '.ytp-pause-overlay,',
                    '.ytp-pause-overlay-container,',
                    '.ytp-youtube-button,',
                    '.ytp-watermark,',
                    '.ytp-copylink-button,',
                    '.ytp-impression-link,',
                    '.ytp-title,',
                    '.ytp-title-text,',
                    '.ytp-title-channel,',
                    '.ytp-endscreen-content,',
                    '.ytp-ce-element,',
                    '.ytp-cards-teaser,',
                    '.ytp-cards-button,',
                    '.ytp-gradient-top,',
                    '.ytp-gradient-bottom,',
                    '.ytp-chrome-bottom,',
                    '.ytp-scroll-min {',
                    '  display: none !important;',
                    '  opacity: 0 !important;',
                    '  visibility: hidden !important;',
                    '  pointer-events: none !important;',
                    '  height: 0 !important;',
                    '  width: 0 !important;',
                    '}'
                  ].join('\n');
                  (doc.head || doc.body || doc.documentElement).appendChild(style);
                }

                // Hide any overlays inside html5-video-player except the video container
                var vp = doc.querySelector('.html5-video-player');
                if (vp && vp.children) {
                  for (var i = 0; i < vp.children.length; i++) {
                    var c = vp.children[i];
                    var cls = c.className || "";
                    if (typeof cls === 'string' && cls.indexOf('html5-video-container') !== -1) {
                      continue;
                    }
                    c.style.setProperty('display', 'none', 'important');
                    c.style.setProperty('opacity', '0', 'important');
                    c.style.setProperty('visibility', 'hidden', 'important');
                    c.style.setProperty('pointer-events', 'none', 'important');
                  }
                }

                var selectors = [
                  '.ytPlayerControlsContainerHost',
                  '.ytmWatchPlayerControlsHost',
                  '.player-controls-content',
                  '.player-controls-background-container',
                  '.player-controls-top',
                  '.player-controls-bottom',
                  '.player-controls-middle',
                  '.ytwPlayerTopControlsHost',
                  '.ytwPlayerBottomControlsHost',
                  '.ytmVideoInfoHost',
                  '.ytp-player-content',
                  '.ytp-unmute',
                  '.ytp-chrome-top',
                  '.ytp-pause-overlay',
                  '.ytp-pause-overlay-container',
                  '.ytp-youtube-button',
                  '.ytp-watermark',
                  '.ytp-copylink-button',
                  '.ytp-impression-link',
                  '.ytp-gradient-top',
                  '.ytp-gradient-bottom',
                  '.ytp-scroll-min',
                  '.ytp-ce-element'
                ];
                for (var s = 0; s < selectors.length; s++) {
                  var els = doc.querySelectorAll(selectors[s]);
                  for (var e = 0; e < els.length; e++) {
                    els[e].style.setProperty('display', 'none', 'important');
                    els[e].style.setProperty('opacity', '0', 'important');
                    els[e].style.setProperty('visibility', 'hidden', 'important');
                    els[e].style.setProperty('pointer-events', 'none', 'important');
                  }
                }
              } catch(e) {}
            }

            var qualityTickCounter = 0;
            setInterval(function() {
              cleanEmbedDOM();
              qualityTickCounter++;
              if (qualityTickCounter % 20 === 0 && window.userWantsPlay) {
                enforceVideoQuality(window.targetQuality);
              }
            }, 50);

            setInterval(function() {
              if (window.isLoadingNewVideo) return;
              if (window.ytPlayer && typeof window.ytPlayer.getCurrentTime === 'function' && typeof window.ytPlayer.getDuration === 'function') {
                try {
                  var vData = (typeof window.ytPlayer.getVideoData === 'function') ? window.ytPlayer.getVideoData() : null;
                  if (vData && vData.video_id && window.currentVideoId && vData.video_id !== window.currentVideoId) {
                    return;
                  }
                  var cur = window.ytPlayer.getCurrentTime();
                  var dur = window.ytPlayer.getDuration();
                  if (typeof cur === 'number' && typeof dur === 'number' && !isNaN(cur) && !isNaN(dur) && cur >= 0 && dur > 0) {
                    if (window.trackLoadTimestamp && (Date.now() - window.trackLoadTimestamp < 2500) && cur > 3.5 && window.pendingSeekTime === null) {
                      if (!window.didResetResumePos && typeof window.ytPlayer.seekTo === 'function') {
                        window.didResetResumePos = true;
                        window.ytPlayer.seekTo(0, true);
                      }
                      return;
                    }
                    if (window.pendingSeekTime !== null) {
                      var elapsedSeek = Date.now() - window.lastSeekTimestamp;
                      if (elapsedSeek < 1800) {
                        if (Math.abs(cur - window.pendingSeekTime) > 2.0) {
                          return; // Still seeking/buffering, suppress stale timestamp jump
                        }
                        window.pendingSeekTime = null;
                      } else {
                        window.pendingSeekTime = null;
                      }
                    }
                    if (window.AndroidBridge && window.AndroidBridge.onTimeUpdate) {
                      window.AndroidBridge.onTimeUpdate(cur, dur);
                    }
                  }
                } catch(e) {}
              }
            }, 250);
          </script>
        </head>
        <body>
          <div id="player-wrapper">
            <div id="player"></div>
          </div>
          <script>
            var tag = document.createElement('script');
            tag.src = "https://www.youtube.com/iframe_api";
            var firstScriptTag = document.getElementsByTagName('script')[0];
            firstScriptTag.parentNode.insertBefore(tag, firstScriptTag);

            var ytPlayer;
            function onYouTubeIframeAPIReady() {
              ytPlayer = new YT.Player('player', {
                videoId: '$videoId',
                host: 'https://www.youtube-nocookie.com',
                playerVars: {
                  'autoplay': 1,
                  'playsinline': 1,
                  'controls': 0,
                  'rel': 0,
                  'modestbranding': 1,
                  'fs': 0,
                  'disablekb': 1,
                  'enablejsapi': 1,
                  'iv_load_policy': 3,
                  'showinfo': 0,
                  'autohide': 1,
                  'vq': '$quality',
                  'origin': 'https://www.youtube-nocookie.com'
                },
                events: {
                  'onReady': onPlayerReady,
                  'onStateChange': onPlayerStateChange
                }
              });
              window.ytPlayer = ytPlayer;
            }

            function onPlayerReady(event) {
              window.ytPlayer = event.target;
              enforceVideoQuality(window.targetQuality);
              if (window.currentVideoId && window.currentVideoId !== '$videoId') {
                try {
                  event.target.loadVideoById({
                    'videoId': window.currentVideoId,
                    'startSeconds': 0
                  });
                } catch(e) {}
              }
              if (window.userWantsPlay) {
                event.target.playVideo();
              }
              enforceVideoQuality(window.targetQuality);
              if (window.AndroidBridge && window.AndroidBridge.onReady) {
                window.AndroidBridge.onReady();
              }
            }

            function onPlayerStateChange(event) {
              // -1: UNSTARTED, 0: ENDED, 1: PLAYING, 2: PAUSED, 3: BUFFERING, 5: CUED
              var state = event.data;

              if (state === 1) { // PLAYING
                window.userWantsPlay = true;
                var vData1 = (typeof window.ytPlayer.getVideoData === 'function') ? window.ytPlayer.getVideoData() : null;
                if (!vData1 || !vData1.video_id || !window.currentVideoId || vData1.video_id === window.currentVideoId) {
                  var cur1 = (typeof window.ytPlayer.getCurrentTime === 'function') ? window.ytPlayer.getCurrentTime() : 0;
                  if (window.trackLoadTimestamp && (Date.now() - window.trackLoadTimestamp < 2200) && cur1 > 3.5 && !window.didResetResumePos) {
                    window.didResetResumePos = true;
                    if (typeof window.ytPlayer.seekTo === 'function') {
                      window.ytPlayer.seekTo(0, true);
                    }
                  } else {
                    window.isLoadingNewVideo = false;
                  }
                }
                enforceVideoQuality(window.targetQuality);
                if (window.AndroidBridge && window.AndroidBridge.onStateChange) {
                  window.AndroidBridge.onStateChange(1);
                }
              } else if (state === 3) { // BUFFERING
                enforceVideoQuality(window.targetQuality);
              } else if (state === 2) { // PAUSED
                // If a new track was loaded or user requested playback,
                // ignore transient unload pause and ensure playVideo is called!
                if (window.isLoadingNewVideo || window.userWantsPlay) {
                  if (window.ytPlayer && typeof window.ytPlayer.playVideo === 'function') {
                    window.ytPlayer.playVideo();
                  }
                } else {
                  window.userWantsPlay = false;
                  if (window.AndroidBridge && window.AndroidBridge.onStateChange) {
                    window.AndroidBridge.onStateChange(2);
                  }
                }
              } else if (state === 5) { // CUED
                if (window.userWantsPlay) {
                  if (window.ytPlayer && typeof window.ytPlayer.playVideo === 'function') {
                    window.ytPlayer.playVideo();
                  }
                }
              } else if (state === -1) { // UNSTARTED
                if (window.userWantsPlay) {
                  if (window.ytPlayer && typeof window.ytPlayer.playVideo === 'function') {
                    window.ytPlayer.playVideo();
                  }
                }
              } else if (state === 0) { // ENDED
                window.isLoadingNewVideo = false;
                if (window.AndroidBridge && window.AndroidBridge.onStateChange) {
                  window.AndroidBridge.onStateChange(0);
                }
              }
            }
          </script>
        </body>
        </html>
    """.trimIndent()
}

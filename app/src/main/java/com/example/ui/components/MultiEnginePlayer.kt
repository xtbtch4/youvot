package com.example.ui.components

import android.annotation.SuppressLint
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.PlayerEngine
import kotlinx.coroutines.delay

/**
 * Multi-engine YouTube player with automatic fallback and safe WebView lifecycle:
 *  - Waits for video metadata resolution in AUTO mode so the player never tears down mid-load
 *  - Direct Piped/Invidious MP4/HLS stream via native VideoView
 *  - YouTube IFrame Embed with strict-origin-when-cross-origin Referer + package origin (Error 153 fix)
 *  - Invidious Proxy Embed (local=true) to bypass Error 150 and YouTube datacenter bot-checks
 *  - Full mobile YouTube web player (m.youtube.com) with cookies enabled + bot-check detection
 */
@Composable
fun MultiEngineVideoPlayer(
    videoId: String,
    directVideoUrl: String?,
    preferredInvidiousHost: String?,
    invidiousHosts: List<String>,
    isLoadingDetails: Boolean,
    selectedEngine: PlayerEngine,
    volume: Int,
    seekCommandMs: Long?,
    onConsumeSeek: () -> Unit,
    onPlaybackUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onEngineNotice: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selectedEngine == PlayerEngine.AUTO && isLoadingDetails) {
        Box(
            modifier = modifier.background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Подготовка видеопотока...",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                )
            }
        }
        return
    }

    val orderedProxyHosts = remember(preferredInvidiousHost, invidiousHosts) {
        buildList {
            if (!preferredInvidiousHost.isNullOrBlank()) add(preferredInvidiousHost.trimEnd('/'))
            invidiousHosts.forEach { h ->
                val clean = h.trimEnd('/')
                if (clean.startsWith("https://") && !contains(clean)) add(clean)
            }
            if (isEmpty()) {
                add("https://inv.nadeko.net")
                add("https://invidious.nerdvpn.de")
                add("https://yt.chocolatemoo53.com")
            }
        }
    }

    var autoFallbackStep by remember(videoId, selectedEngine) { mutableIntStateOf(0) }
    var proxyHostIndex by remember(videoId, selectedEngine) { mutableIntStateOf(0) }

    val effectiveEngine = when (selectedEngine) {
        PlayerEngine.DIRECT_STREAM -> {
            if (!directVideoUrl.isNullOrBlank()) PlayerEngine.DIRECT_STREAM else PlayerEngine.INVIDIOUS_EMBED
        }
        PlayerEngine.YOUTUBE_EMBED -> PlayerEngine.YOUTUBE_EMBED
        PlayerEngine.INVIDIOUS_EMBED -> PlayerEngine.INVIDIOUS_EMBED
        PlayerEngine.MOBILE_WEB -> PlayerEngine.MOBILE_WEB
        PlayerEngine.AUTO -> when {
            autoFallbackStep == 0 && !directVideoUrl.isNullOrBlank() -> PlayerEngine.DIRECT_STREAM
            autoFallbackStep == 0 -> PlayerEngine.YOUTUBE_EMBED
            autoFallbackStep == 1 -> PlayerEngine.YOUTUBE_EMBED
            autoFallbackStep == 2 -> PlayerEngine.INVIDIOUS_EMBED
            else -> PlayerEngine.MOBILE_WEB
        }
    }

    when (effectiveEngine) {
        PlayerEngine.DIRECT_STREAM -> {
            if (!directVideoUrl.isNullOrBlank()) {
                DirectNativeVideoPlayer(
                    streamUrl = directVideoUrl,
                    volume = volume,
                    seekCommandMs = seekCommandMs,
                    onConsumeSeek = onConsumeSeek,
                    onPlaybackUpdate = onPlaybackUpdate,
                    onStreamError = {
                        if (selectedEngine == PlayerEngine.AUTO) {
                            autoFallbackStep = 2
                            onEngineNotice("Прямой поток недоступен — переключение на прокси-плеер...")
                        } else {
                            onEngineNotice("Ошибка прямого потока. Попробуйте «Прокси» или «Embed».")
                        }
                    },
                    modifier = modifier,
                )
            }
        }

        PlayerEngine.YOUTUBE_EMBED -> {
            YouTubeEmbedWebViewPlayer(
                videoId = videoId,
                volume = volume,
                seekCommandMs = seekCommandMs,
                onConsumeSeek = onConsumeSeek,
                onPlaybackUpdate = onPlaybackUpdate,
                onEmbedError = { code ->
                    if (selectedEngine == PlayerEngine.AUTO) {
                        autoFallbackStep = 2
                        onEngineNotice("Embed вернул ошибку $code — переключение на прокси-плеер...")
                    } else {
                        onEngineNotice("Ошибка YouTube Embed ($code). Попробуйте «Прокси».")
                    }
                },
                modifier = modifier,
            )
        }

        PlayerEngine.INVIDIOUS_EMBED -> {
            val activeHost = orderedProxyHosts.getOrNull(proxyHostIndex) ?: orderedProxyHosts.first()
            key(activeHost, videoId) {
                InvidiousProxyWebViewPlayer(
                    videoId = videoId,
                    host = activeHost,
                    volume = volume,
                    seekCommandMs = seekCommandMs,
                    onConsumeSeek = onConsumeSeek,
                    onPlaybackUpdate = onPlaybackUpdate,
                    onProxyError = {
                        val nextIdx = proxyHostIndex + 1
                        if (nextIdx < orderedProxyHosts.size.coerceAtMost(3)) {
                            proxyHostIndex = nextIdx
                            onEngineNotice("Зеркало ${activeHost.removePrefix("https://")} недоступно — пробуем другое...")
                        } else if (selectedEngine == PlayerEngine.AUTO) {
                            autoFallbackStep = 3
                            onEngineNotice("Прокси-плеер недоступен — переключение на Web YT...")
                        } else {
                            onEngineNotice("Прокси-зеркала не ответили. Попробуйте «Web YT» или другое видео.")
                        }
                    },
                    modifier = modifier,
                )
            }
        }

        PlayerEngine.MOBILE_WEB, PlayerEngine.AUTO -> {
            MobileYouTubeWebViewPlayer(
                videoId = videoId,
                volume = volume,
                seekCommandMs = seekCommandMs,
                onConsumeSeek = onConsumeSeek,
                onPlaybackUpdate = onPlaybackUpdate,
                onBotCheckDetected = {
                    onEngineNotice(
                        "YouTube запросил проверку «не бот» (частая проблема на облачных IP эмулятора). Нажмите «Прокси» или откройте на реальном телефоне."
                    )
                },
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun DirectNativeVideoPlayer(
    streamUrl: String,
    volume: Int,
    seekCommandMs: Long?,
    onConsumeSeek: () -> Unit,
    onPlaybackUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onStreamError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(streamUrl) { mutableStateOf(false) }

    // Timeout guard so a stalled proxy stream switches automatically instead of spinning forever
    LaunchedEffect(streamUrl) {
        delay(9_000L)
        if (!isPrepared) {
            onStreamError()
        }
    }

    LaunchedEffect(volume, mediaPlayerRef) {
        val volF = (volume.coerceIn(0, 100)) / 100f
        try {
            mediaPlayerRef?.setVolume(volF, volF)
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(seekCommandMs, isPrepared) {
        if (seekCommandMs != null && isPrepared) {
            try {
                videoViewRef?.seekTo(seekCommandMs.toInt().coerceAtLeast(0))
            } catch (_: Exception) {
            }
            onConsumeSeek()
        }
    }

    LaunchedEffect(streamUrl, isPrepared) {
        while (isPrepared) {
            val vv = videoViewRef
            if (vv != null) {
                try {
                    val pos = vv.currentPosition.toLong().coerceAtLeast(0L)
                    val dur = vv.duration.toLong().coerceAtLeast(0L)
                    onPlaybackUpdate(pos, dur, vv.isPlaying)
                } catch (_: Exception) {
                }
            }
            delay(350L)
        }
    }

    DisposableEffect(streamUrl) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Exception) {
            }
            mediaPlayerRef = null
            videoViewRef = null
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setOnPreparedListener { mp ->
                        mediaPlayerRef = mp
                        isPrepared = true
                        val volF = (volume.coerceIn(0, 100)) / 100f
                        try {
                            mp.setVolume(volF, volF)
                        } catch (_: Exception) {
                        }
                        start()
                    }
                    setOnErrorListener { _, _, _ ->
                        isPrepared = false
                        onStreamError()
                        true
                    }
                    setVideoURI(Uri.parse(streamUrl))
                    videoViewRef = this
                }
            },
            update = { vv -> videoViewRef = vv },
        )
        if (!isPrepared) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeEmbedWebViewPlayer(
    videoId: String,
    volume: Int,
    seekCommandMs: Long?,
    onConsumeSeek: () -> Unit,
    onPlaybackUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onEmbedError: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val appOrigin = "https://com.aistudio.newtubevot.kqvzxm"

    val html = remember(videoId) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <meta name="referrer" content="strict-origin-when-cross-origin">
          <style>
            html, body { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
            iframe, #player { width:100%; height:100%; border:0; }
          </style>
        </head>
        <body>
          <div id="player"></div>
          <script src="https://www.youtube.com/iframe_api"></script>
          <script>
            var player;
            var timer;
            function onYouTubeIframeAPIReady() {
              try {
                player = new YT.Player('player', {
                  videoId: '$videoId',
                  host: 'https://www.youtube.com',
                  playerVars: {
                    autoplay: 1,
                    playsinline: 1,
                    rel: 0,
                    modestbranding: 1,
                    enablejsapi: 1,
                    origin: '$appOrigin'
                  },
                  events: {
                    onReady: function() {
                      if (timer) clearInterval(timer);
                      timer = setInterval(reportState, 350);
                    },
                    onStateChange: function() { reportState(); },
                    onError: function(event) {
                      AndroidBridge.onError(event && event.data ? event.data : -1);
                    }
                  }
                });
              } catch (e) {
                AndroidBridge.onError(-2);
              }
            }
            function reportState() {
              try {
                if (!player || typeof player.getCurrentTime !== 'function') return;
                var pos = Math.round((player.getCurrentTime() || 0) * 1000);
                var dur = Math.round((player.getDuration() || 0) * 1000);
                var st = player.getPlayerState();
                AndroidBridge.onPlayback(pos, dur, st === 1);
              } catch (e) {}
            }
            function setPlayerVolume(v) {
              try { if (player && typeof player.setVolume === 'function') player.setVolume(v); } catch (e) {}
            }
            function seekPlayerMs(ms) {
              try { if (player && typeof player.seekTo === 'function') player.seekTo(ms / 1000.0, true); } catch (e) {}
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    LaunchedEffect(volume) {
        try {
            webViewRef?.evaluateJavascript("setPlayerVolume($volume);", null)
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(seekCommandMs) {
        if (seekCommandMs != null) {
            try {
                webViewRef?.evaluateJavascript("seekPlayerMs($seekCommandMs);", null)
            } catch (_: Exception) {
            }
            onConsumeSeek()
        }
    }

    DisposableEffect(videoId) {
        onDispose {
            safeDestroyWebView(webViewRef)
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                configurePlayerWebView(this)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        val allowed = url.contains("youtube") ||
                            url.contains("googlevideo.com") ||
                            url.contains("ytimg.com") ||
                            url.contains("google.com") ||
                            url.contains("gstatic.com") ||
                            url.contains("newtubevot")
                        return !allowed
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            mainHandler.post { onEmbedError(error?.errorCode ?: -1) }
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        mainHandler.post { onEmbedError(-99) }
                        return true
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onPlayback(posMs: Long, durMs: Long, isPlaying: Boolean) {
                            mainHandler.post { onPlaybackUpdate(posMs, durMs, isPlaying) }
                        }

                        @JavascriptInterface
                        fun onError(code: Int) {
                            mainHandler.post { onEmbedError(code) }
                        }
                    },
                    "AndroidBridge",
                )
                loadDataWithBaseURL("$appOrigin/", html, "text/html", "UTF-8", null)
                webViewRef = this
            }
        },
        update = { wv -> webViewRef = wv },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InvidiousProxyWebViewPlayer(
    videoId: String,
    host: String,
    volume: Int,
    seekCommandMs: Long?,
    onConsumeSeek: () -> Unit,
    onPlaybackUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onProxyError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember(host, videoId) { mutableStateOf<WebView?>(null) }
    val embedUrl = "$host/embed/$videoId?autoplay=1&local=true&listen=0&hl=ru"

    val syncScript = """
        (function() {
          if (window.__newtubeHooked) return;
          window.__newtubeHooked = true;
          window.__targetVol = 1.0;
          setInterval(function() {
            var v = document.querySelector('video');
            if (!v) return;
            try {
              v.volume = window.__targetVol;
              var pos = Math.round((v.currentTime || 0) * 1000);
              var dur = Math.round((v.duration || 0) * 1000);
              AndroidBridge.onPlayback(pos, isNaN(dur) ? 0 : dur, !v.paused && !v.ended);
            } catch (e) {}
          }, 350);
        })();
    """.trimIndent()

    LaunchedEffect(volume, webViewRef) {
        val volF = (volume.coerceIn(0, 100)) / 100.0
        try {
            webViewRef?.evaluateJavascript(
                "window.__targetVol=$volF; var v=document.querySelector('video'); if(v) v.volume=$volF;",
                null,
            )
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(seekCommandMs, webViewRef) {
        if (seekCommandMs != null) {
            val sec = seekCommandMs / 1000.0
            try {
                webViewRef?.evaluateJavascript(
                    "var v=document.querySelector('video'); if(v) v.currentTime=$sec;",
                    null,
                )
            } catch (_: Exception) {
            }
            onConsumeSeek()
        }
    }

    DisposableEffect(host, videoId) {
        onDispose {
            safeDestroyWebView(webViewRef)
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                configurePlayerWebView(this)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        try {
                            view?.evaluateJavascript(syncScript, null)
                        } catch (_: Exception) {
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            mainHandler.post { onProxyError() }
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 200) >= 400) {
                            mainHandler.post { onProxyError() }
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        mainHandler.post { onProxyError() }
                        return true
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onPlayback(posMs: Long, durMs: Long, isPlaying: Boolean) {
                            mainHandler.post { onPlaybackUpdate(posMs, durMs, isPlaying) }
                        }
                    },
                    "AndroidBridge",
                )
                loadUrl(embedUrl)
                webViewRef = this
            }
        },
        update = { wv ->
            if (wv.url != embedUrl && wv.originalUrl != embedUrl) {
                wv.loadUrl(embedUrl)
            }
            webViewRef = wv
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MobileYouTubeWebViewPlayer(
    videoId: String,
    volume: Int,
    seekCommandMs: Long?,
    onConsumeSeek: () -> Unit,
    onPlaybackUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onBotCheckDetected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var reportedBotCheck by remember(videoId) { mutableStateOf(false) }

    val syncScript = """
        (function() {
          if (window.__newtubeHooked) return;
          window.__newtubeHooked = true;
          window.__targetVol = 1.0;
          setInterval(function() {
            try {
              var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
              if (bodyText.indexOf("confirm you're not a bot") !== -1 || bodyText.indexOf("не бот") !== -1) {
                AndroidBridge.onBotCheck();
              }
            } catch (e) {}
            var v = document.querySelector('video');
            if (!v) return;
            try {
              v.volume = window.__targetVol;
              var pos = Math.round((v.currentTime || 0) * 1000);
              var dur = Math.round((v.duration || 0) * 1000);
              AndroidBridge.onPlayback(pos, isNaN(dur) ? 0 : dur, !v.paused && !v.ended);
            } catch (e) {}
          }, 600);
        })();
    """.trimIndent()

    LaunchedEffect(volume) {
        val volF = (volume.coerceIn(0, 100)) / 100.0
        try {
            webViewRef?.evaluateJavascript(
                "window.__targetVol=$volF; var v=document.querySelector('video'); if(v) v.volume=$volF;",
                null,
            )
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(seekCommandMs) {
        if (seekCommandMs != null) {
            val sec = seekCommandMs / 1000.0
            try {
                webViewRef?.evaluateJavascript(
                    "var v=document.querySelector('video'); if(v) v.currentTime=$sec;",
                    null,
                )
            } catch (_: Exception) {
            }
            onConsumeSeek()
        }
    }

    DisposableEffect(videoId) {
        onDispose {
            safeDestroyWebView(webViewRef)
            webViewRef = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                configurePlayerWebView(this)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        try {
                            view?.evaluateJavascript(syncScript, null)
                        } catch (_: Exception) {
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean = true
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onPlayback(posMs: Long, durMs: Long, isPlaying: Boolean) {
                            mainHandler.post { onPlaybackUpdate(posMs, durMs, isPlaying) }
                        }

                        @JavascriptInterface
                        fun onBotCheck() {
                            if (!reportedBotCheck) {
                                reportedBotCheck = true
                                mainHandler.post { onBotCheckDetected() }
                            }
                        }
                    },
                    "AndroidBridge",
                )
                loadUrl("https://m.youtube.com/watch?v=$videoId")
                webViewRef = this
            }
        },
        update = { wv -> webViewRef = wv },
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun configurePlayerWebView(webView: WebView) {
    webView.setBackgroundColor(android.graphics.Color.BLACK)
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = false
        loadWithOverviewMode = true
        useWideViewPort = true
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
    webView.webChromeClient = WebChromeClient()
    try {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
    } catch (_: Throwable) {
    }
}

private fun safeDestroyWebView(webView: WebView?) {
    if (webView == null) return
    try {
        webView.stopLoading()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.removeJavascriptInterface("AndroidBridge")
        webView.loadUrl("about:blank")
        webView.destroy()
    } catch (_: Throwable) {
    }
}

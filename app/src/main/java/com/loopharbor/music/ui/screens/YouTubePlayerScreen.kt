package com.loopharbor.music.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.loopharbor.music.BuildConfig
import com.loopharbor.music.R
import com.loopharbor.music.data.model.YouTubeVideo
import com.loopharbor.music.ui.viewmodel.YouTubeQueueState
import kotlinx.coroutines.delay

private const val YOUTUBE_EMBED_BASE_URL = "https://${BuildConfig.APPLICATION_ID}"
private const val PLAYBACK_STALL_TIMEOUT_MS = 18_000L

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubePlayerScreen(
    queueState: YouTubeQueueState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onVideoEnded: (String) -> Unit,
    onToggleAutoplaySimilar: (Boolean) -> Unit,
    onSelectUpNext: (YouTubeVideo) -> Unit,
    onBack: () -> Unit,
) {
    val currentVideo = queueState.currentVideo
    if (currentVideo == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No video selected", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onBack) {
                Text("Back to search results")
            }
        }
        return
    }

    val context = LocalContext.current
    val videoId = currentVideo.videoId
    val currentVideoIdState by rememberUpdatedState(videoId)
    val currentOnVideoEnded by rememberUpdatedState(onVideoEnded)

    var isIframeReady by remember { mutableStateOf(false) }
    var loadedVideoIdInPlayer by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var embedErrorMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun setSystemBarsVisible(visible: Boolean) {
        val window = (context as? Activity)?.window ?: return
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler(enabled = customView != null) {
        customViewCallback?.onCustomViewHidden()
        customView = null
        customViewCallback = null
        setSystemBarsVisible(true)
    }

    val webView = remember {
        val initialId = sanitizeVideoId(videoId)
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }

            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onPlayerReady(readyVideoId: String) {
                        post {
                            isIframeReady = true
                            loadedVideoIdInPlayer = readyVideoId
                        }
                    }

                    @JavascriptInterface
                    fun onVideoPlaying(reportedVideoId: String) {
                        post {
                            if (reportedVideoId == currentVideoIdState) {
                                isLoading = false
                                embedErrorMessage = null
                            }
                        }
                    }

                    @JavascriptInterface
                    fun onVideoBuffering(reportedVideoId: String) {
                        post {
                            if (reportedVideoId == currentVideoIdState && embedErrorMessage == null) {
                                isLoading = true
                            }
                        }
                    }

                    @JavascriptInterface
                    fun onPlayerError(reportedVideoId: String, code: Int) {
                        post {
                            if (reportedVideoId == currentVideoIdState) {
                                isLoading = false
                                embedErrorMessage = mapYouTubeError(code)
                            }
                        }
                    }

                    @JavascriptInterface
                    fun onVideoEnded(reportedVideoId: String) {
                        post {
                            if (reportedVideoId == currentVideoIdState) {
                                currentOnVideoEnded(reportedVideoId)
                            }
                        }
                    }
                },
                "MixPocketYouTubeBridge",
            )

            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (customView != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    customView = view
                    customViewCallback = callback
                    setSystemBarsVisible(false)
                }

                override fun onHideCustomView() {
                    val cb = customViewCallback
                    customView = null
                    customViewCallback = null
                    cb?.onCustomViewHidden()
                    setSystemBarsVisible(true)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val host = request?.url?.host?.lowercase().orEmpty()
                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                    if (scheme != "https" && scheme != "http") return true
                    val isEmbedNav = host.endsWith("youtube.com") &&
                        request?.url?.path?.startsWith("/embed/") == true
                    return !isEmbedNav
                }
            }

            loadDataWithBaseURL(
                YOUTUBE_EMBED_BASE_URL,
                buildYouTubeIframeHtml(initialId),
                "text/html",
                "UTF-8",
                null,
            )
        }
    }

    // Unified video-switch path for auto-next, manual Next/Previous, and Retry.
    LaunchedEffect(videoId, isIframeReady, reloadNonce) {
        embedErrorMessage = null
        isLoading = true
        if (isIframeReady && (loadedVideoIdInPlayer != videoId || reloadNonce > 0)) {
            val safeId = sanitizeVideoId(videoId)
            loadedVideoIdInPlayer = safeId
            webView.evaluateJavascript("window.mixPocketLoadVideo('$safeId');", null)
        }
    }

    // Clear or surface actionable Retry if playback stalls without reporting PLAYING.
    LaunchedEffect(videoId, isLoading, reloadNonce) {
        if (isLoading && embedErrorMessage == null) {
            delay(PLAYBACK_STALL_TIMEOUT_MS)
            if (isLoading && embedErrorMessage == null) {
                isLoading = false
                embedErrorMessage = "Video is taking longer than expected to load. Tap Retry or skip to Next."
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            setSystemBarsVisible(true)
            customViewCallback?.onCustomViewHidden()
            customView = null
            customViewCallback = null
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to search results",
                )
            }
            Text(
                text = "YouTube Player",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val error = embedErrorMessage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(androidx.compose.ui.graphics.Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize(),
            )
            if (isLoading && error == null) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            if (error != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.94f),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { reloadNonce++ }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry")
                            }
                            OutlinedButton(onClick = onBack) {
                                Text("Back")
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text("Online video") },
                )
                Text(
                    text = if (queueState.autoplaySimilar) {
                        "Played ${queueState.historyIndex + 1} of ${queueState.playHistory.size}"
                    } else {
                        "${queueState.searchIndex + 1} of ${queueState.searchQueue.size}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = currentVideo.title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = currentVideo.channelTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onPrevious,
                    enabled = queueState.hasPrevious,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Previous")
                }

                Button(
                    onClick = onNext,
                    enabled = queueState.hasNext,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Next")
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(Icons.Rounded.SkipNext, contentDescription = null)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            FilledTonalButton(
                onClick = {
                    val shareUrl = "https://www.youtube.com/watch?v=${currentVideo.videoId}"
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, currentVideo.title)
                        putExtra(Intent.EXTRA_TEXT, "${currentVideo.title}\n$shareUrl")
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share video"))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Share")
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Autoplay similar songs",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (queueState.autoplaySimilar) {
                                "Plays similar songs next"
                            } else {
                                "Plays search queue in order"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = queueState.autoplaySimilar,
                        onCheckedChange = onToggleAutoplaySimilar,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val upNext = queueState.upNextList
            val sectionLabel = if (queueState.autoplaySimilar && queueState.similarSuggestions.isNotEmpty()) {
                "Up next • Similar songs"
            } else {
                "Up next • Search queue"
            }
            Text(
                text = sectionLabel,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (queueState.autoplaySimilar && queueState.isLoadingSuggestions && queueState.similarSuggestions.isEmpty()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (upNext.isEmpty()) {
                Text(
                    text = if (queueState.autoplaySimilar && !queueState.isLoadingSuggestions) {
                        "No similar songs found"
                    } else if (queueState.autoplaySimilar) {
                        "Finding similar songs..."
                    } else {
                        "End of queue"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    upNext.forEach { item ->
                        UpNextVideoRow(
                            video = item,
                            onClick = { onSelectUpNext(item) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Playing via official YouTube embedded player inside MixPocket. YouTube video playback is not available for background audio or offline downloads.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        }

        val activeCustomView = customView
        if (activeCustomView != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black),
            ) {
                AndroidView(
                    factory = { ctx -> FrameLayout(ctx) },
                    update = { container ->
                        if (activeCustomView.parent !== container) {
                            (activeCustomView.parent as? ViewGroup)?.removeView(activeCustomView)
                            container.removeAllViews()
                            container.addView(
                                activeCustomView,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun UpNextVideoRow(
    video: YouTubeVideo,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = "${video.title} thumbnail",
                placeholder = painterResource(id = R.drawable.cover_harbor_pulse),
                error = painterResource(id = R.drawable.cover_harbor_pulse),
                fallback = painterResource(id = R.drawable.cover_harbor_pulse),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(76.dp)
                    .height(46.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = video.channelTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play ${video.title}",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

private fun sanitizeVideoId(videoId: String): String =
    videoId.replace(Regex("[^A-Za-z0-9_-]"), "")

private fun buildYouTubeIframeHtml(initialVideoId: String): String {
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
            <meta name="referrer" content="strict-origin-when-cross-origin" />
            <style>
                html, body {
                    margin: 0;
                    padding: 0;
                    width: 100%;
                    height: 100%;
                    background-color: #000000;
                    overflow: hidden;
                }
                #player {
                    width: 100%;
                    height: 100%;
                }
            </style>
        </head>
        <body>
            <div id="player"></div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
                var player = null;
                var currentRequestedVideoId = '$initialVideoId';
                var endedReportedForId = null;

                function activeVideoId(event) {
                    try {
                        if (event && event.target && event.target.getVideoData) {
                            var data = event.target.getVideoData();
                            if (data && data.video_id) return data.video_id;
                        }
                    } catch (e) {}
                    return currentRequestedVideoId;
                }

                window.mixPocketLoadVideo = function(videoId) {
                    currentRequestedVideoId = videoId;
                    endedReportedForId = null;
                    if (player && typeof player.loadVideoById === 'function') {
                        player.loadVideoById(videoId);
                    }
                };

                function onYouTubeIframeAPIReady() {
                    player = new YT.Player('player', {
                        width: '100%',
                        height: '100%',
                        videoId: currentRequestedVideoId,
                        playerVars: {
                            playsinline: 1,
                            controls: 1,
                            rel: 0,
                            modestbranding: 0,
                            origin: '$YOUTUBE_EMBED_BASE_URL'
                        },
                        events: {
                            onReady: function(event) {
                                if (window.MixPocketYouTubeBridge) {
                                    window.MixPocketYouTubeBridge.onPlayerReady(currentRequestedVideoId);
                                }
                                event.target.playVideo();
                            },
                            onStateChange: function(event) {
                                var vid = activeVideoId(event);
                                if (vid !== currentRequestedVideoId) {
                                    return;
                                }
                                if (event.data === YT.PlayerState.PLAYING || event.data === 1) {
                                    if (window.MixPocketYouTubeBridge) {
                                        window.MixPocketYouTubeBridge.onVideoPlaying(vid);
                                    }
                                } else if (event.data === YT.PlayerState.BUFFERING || event.data === 3) {
                                    if (window.MixPocketYouTubeBridge) {
                                        window.MixPocketYouTubeBridge.onVideoBuffering(vid);
                                    }
                                } else if (event.data === YT.PlayerState.ENDED || event.data === 0) {
                                    if (endedReportedForId === vid) return;
                                    endedReportedForId = vid;
                                    if (window.MixPocketYouTubeBridge) {
                                        window.MixPocketYouTubeBridge.onVideoEnded(vid);
                                    }
                                }
                            },
                            onError: function(event) {
                                var vid = activeVideoId(event);
                                if (vid !== currentRequestedVideoId) {
                                    return;
                                }
                                if (window.MixPocketYouTubeBridge) {
                                    window.MixPocketYouTubeBridge.onPlayerError(vid, event.data);
                                }
                            }
                        }
                    });
                }
            </script>
        </body>
        </html>
    """.trimIndent()
}

private fun mapYouTubeError(code: Int): String = when (code) {
    2 -> "Invalid video request."
    5 -> "This video could not be played in the embedded player."
    100 -> "This video was not found or is private."
    101, 150 -> "The video owner does not allow embedded playback or it is unavailable in your region."
    153 -> "Embedded player configuration error (HTTP Referer / client identity)."
    else -> "Playback error (code $code). Please try another video."
}

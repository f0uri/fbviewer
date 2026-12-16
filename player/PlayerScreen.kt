package com.youssef.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val YouTubeRed = Color(0xFFFF0000)

class PlayerScreen : ComponentActivity() {

    companion object {

        const val EXTRA_URL = "url"
        const val EXTRA_FALLBACK = "fallback"
        const val EXTRA_TITLE = "title"
        const val EXTRA_HEADERS = "headers"

        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36"

        const val FACEBOOK_REFERER = "https://www.facebook.com/"

        fun dataSaving(url: String): String? {
            val trimmed = url.trim()
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = trimmed.substring(0, schemeEnd)
            if (!scheme.equals("https", true) && !scheme.equals("http", true)) return null
            val afterScheme = trimmed.substring(schemeEnd + 3)
            val pathStart = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
            val authority = if (pathStart >= 0) afterScheme.substring(0, pathStart) else afterScheme
            val rest = if (pathStart >= 0) afterScheme.substring(pathStart) else ""
            if (authority.contains('@') || authority.contains(':')) return null
            val host = authority.lowercase()
            if (!host.endsWith(".fbcdn.net")) return null
            if (!host.startsWith("video")) return null
            val tail = host.substring("video".length)
            if (tail.isNotEmpty() && tail[0] != '.' && tail[0] != '-') return null
            return "$scheme://z-m-video$tail$rest"
        }

        internal fun defaultHeadersFor(url: String): Map<String, String> {
            val host = extractHost(url) ?: return emptyMap()
            return if (host == "facebook.com" || host.endsWith(".facebook.com") || host.endsWith(".fbcdn.net")) {
                mapOf("Referer" to FACEBOOK_REFERER)
            } else {
                emptyMap()
            }
        }

        private fun extractHost(url: String): String? {
            val trimmed = url.trim()
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) return null
            val afterScheme = trimmed.substring(schemeEnd + 3)
            val pathStart = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
            val authority = if (pathStart >= 0) afterScheme.substring(0, pathStart) else afterScheme
            return authority.substringAfterLast('@').substringBefore(':').lowercase().takeIf { it.isNotBlank() }
        }

        fun intent(
            context: Context,
            url: String,
            title: String = "",
            headers: Map<String, String> = emptyMap()
        ): Intent =
            Intent(context, PlayerScreen::class.java)
                .putExtra(EXTRA_URL, dataSaving(url) ?: url)
                .putExtra(EXTRA_FALLBACK, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_HEADERS, HashMap(headers))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (url.isBlank()) {
            finish()
            return
        }
        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        val customHeaders = (intent.getSerializableExtra(EXTRA_HEADERS) as? Map<String, String>).orEmpty()

        setContent {
            MaterialTheme {
                YouTubeStylePlayerScreen(
                    url = url,
                    fallback = intent.getStringExtra(EXTRA_FALLBACK).orEmpty(),
                    title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
                    customHeaders = customHeaders,
                    onBack = { finish() }
                )
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun YouTubeStylePlayerScreen(
    url: String,
    fallback: String = "",
    title: String = "",
    customHeaders: Map<String, String> = emptyMap(),
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val hostActivity = LocalContext.current as? ComponentActivity
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var source by remember { mutableStateOf(url) }
    var retried by remember { mutableStateOf(false) }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_BUFFERING) }

    var currentPosition by remember { mutableLongStateOf(0L) }
    var bufferedPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }

    var speed by remember { mutableFloatStateOf(1f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    // Double-tap visual feedback ("-10s" left / "+10s" right)
    var doubleTapSide by remember { mutableIntStateOf(0) } // -1 = left, 1 = right, 0 = none
    var doubleTapTick by remember { mutableIntStateOf(0) }

    val player = remember {
        val mergedHeaders = PlayerScreen.defaultHeadersFor(url) + customHeaders
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(PlayerScreen.USER_AGENT)
            .setDefaultRequestProperties(mergedHeaders)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(source))
                prepare()
                playWhenReady = true
            }
    }

    // Hide system bars cleanly in landscape / fullscreen
    LaunchedEffect(isLandscape) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (isLandscape) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Player & Lifecycle listeners
    DisposableEffect(hostActivity, player) {
        val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (player.duration > 0L) duration = player.duration
                if (state == Player.STATE_ENDED) {
                    controlsVisible = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val other = fallback.ifBlank { url }
                if (!retried && other != source) {
                    retried = true
                    val resumePosition = player.currentPosition.coerceAtLeast(0L)
                    source = other
                    player.setMediaItem(MediaItem.fromUri(other), resumePosition)
                    player.prepare()
                    player.playWhenReady = true
                } else {
                    Toast.makeText(context, "تعذّر تشغيل هذا الفيديو", Toast.LENGTH_LONG).show()
                }
            }
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                player.pause()
            }
        }

        player.addListener(playerListener)
        hostActivity?.lifecycle?.addObserver(lifecycleObserver)

        onDispose {
            hostActivity?.lifecycle?.removeObserver(lifecycleObserver)
            player.removeListener(playerListener)
            player.release()
        }
    }

    // Progress polling loop
    LaunchedEffect(player, isPlaying, isScrubbing) {
        while (true) {
            if (!isScrubbing) {
                currentPosition = player.currentPosition.coerceAtLeast(0L)
                bufferedPosition = player.bufferedPosition.coerceAtLeast(0L)
                if (player.duration > 0L) duration = player.duration
            }
            delay(250L)
        }
    }

    // Auto-hide controls after 3.5s while playing (like YouTube)
    LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showSpeedMenu, interactionTick) {
        if (controlsVisible && isPlaying && !isScrubbing && !showSpeedMenu) {
            delay(3500L)
            controlsVisible = false
        }
    }

    // Hide double-tap indicator after 650ms
    LaunchedEffect(doubleTapTick) {
        if (doubleTapSide != 0) {
            delay(650L)
            doubleTapSide = 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Video Surface (default ExoPlayer UI disabled)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                    this.resizeMode = resizeMode
                }
            },
            update = { view ->
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Tap & Double-Tap Gesture Layer
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (showSpeedMenu) {
                                showSpeedMenu = false
                            } else {
                                controlsVisible = !controlsVisible
                                if (controlsVisible) interactionTick++
                            }
                        },
                        onDoubleTap = { offset ->
                            val isLeft = offset.x < size.width / 2f
                            if (isLeft) {
                                player.seekBack()
                                doubleTapSide = -1
                            } else {
                                player.seekForward()
                                doubleTapSide = 1
                            }
                            currentPosition = player.currentPosition.coerceAtLeast(0L)
                            doubleTapTick++
                        }
                    )
                }
        ) {
            // Double-tap feedback pill on Left or Right
            AnimatedVisibility(
                visible = doubleTapSide == -1,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 36.dp)
            ) {
                DoubleTapBadge(text = "« 10s")
            }

            AnimatedVisibility(
                visible = doubleTapSide == 1,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 36.dp)
            ) {
                DoubleTapBadge(text = "10s »")
            }
        }

        // 3. YouTube-style Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            ) {
                // Top Bar (Gradient + Back + Title + Speed Chip)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        BackChevronIcon()
                    }

                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )

                    // Speed Pill
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                showSpeedMenu = !showSpeedMenu
                                interactionTick++
                            }
                    ) {
                        Text(
                            text = formatSpeed(speed),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Center Controls (-10s | Play/Pause/Buffering | +10s)
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(42.dp)
                ) {
                    // Rewind 10s
                    CircleControlButton(
                        size = 48.dp,
                        onClick = {
                            player.seekBack()
                            currentPosition = player.currentPosition.coerceAtLeast(0L)
                            interactionTick++
                        }
                    ) {
                        Text(
                            text = "-10",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Main Play / Pause / Replay / Loading
                    CircleControlButton(
                        size = 64.dp,
                        backgroundAlpha = 0.55f,
                        onClick = {
                            when {
                                playbackState == Player.STATE_ENDED -> {
                                    player.seekTo(0L)
                                    player.play()
                                }
                                player.isPlaying -> player.pause()
                                else -> player.play()
                            }
                            interactionTick++
                        }
                    ) {
                        when {
                            playbackState == Player.STATE_BUFFERING -> {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            playbackState == Player.STATE_ENDED -> ReplayIcon()
                            isPlaying -> PauseIcon()
                            else -> PlayIcon()
                        }
                    }

                    // Forward 10s
                    CircleControlButton(
                        size = 48.dp,
                        onClick = {
                            player.seekForward()
                            currentPosition = player.currentPosition.coerceAtLeast(0L)
                            interactionTick++
                        }
                    ) {
                        Text(
                            text = "+10",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Bottom Bar (Gradient + Timestamps + Zoom/Fullscreen + Red Scrubber)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Timestamp: 01:24 / 12:05
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = formatTime(currentPosition),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = " / ${formatTime(duration)}",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }

                        // Right Actions: Fit/Zoom & Fullscreen
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        resizeMode = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        } else {
                                            AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        }
                                        interactionTick++
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                ZoomToggleIcon(
                                    isZoomed = resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        activity?.requestedOrientation = if (isLandscape) {
                                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        }
                                        interactionTick++
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                FullscreenIcon(isFullscreen = isLandscape)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Signature YouTube Red Progress Scrubber
                    YouTubeScrubber(
                        currentPosition = currentPosition,
                        bufferedPosition = bufferedPosition,
                        duration = duration,
                        onSeekStarted = {
                            isScrubbing = true
                        },
                        onSeekChanged = { previewMs ->
                            currentPosition = previewMs
                        },
                        onSeekFinished = { targetMs ->
                            player.seekTo(targetMs)
                            currentPosition = targetMs
                            isScrubbing = false
                            interactionTick++
                        }
                    )
                }
            }
        }

        // 4. Playback Speed Picker Popup
        if (showSpeedMenu) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showSpeedMenu = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = Color(0xFF1E1E1E),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.width(220.dp)
                ) {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = "سرعة التشغيل",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        speeds.forEach { option ->
                            val selected = option == speed
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        speed = option
                                        player.setPlaybackSpeed(option)
                                        showSpeedMenu = false
                                        interactionTick++
                                    }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (option == 1f) "1x (عادي)" else formatSpeed(option),
                                    color = if (selected) YouTubeRed else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                                if (selected) {
                                    Text(text = "✓", color = YouTubeRed, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeScrubber(
    currentPosition: Long,
    bufferedPosition: Long,
    duration: Long,
    onSeekStarted: () -> Unit,
    onSeekChanged: (Long) -> Unit,
    onSeekFinished: (Long) -> Unit
) {
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val playedFraction = if (duration > 0L) {
        if (isDragging) dragFraction
        else (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val bufferedFraction = if (duration > 0L) {
        (bufferedPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(duration) {
                if (duration <= 0L) return@pointerInput
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeekFinished((fraction * duration).toLong())
                }
            }
            .pointerInput(duration) {
                if (duration <= 0L) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeekStarted()
                        onSeekChanged((dragFraction * duration).toLong())
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeekChanged((dragFraction * duration).toLong())
                    },
                    onDragEnd = {
                        val target = (dragFraction * duration).toLong()
                        isDragging = false
                        onSeekFinished(target)
                    },
                    onDragCancel = {
                        isDragging = false
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val thumbX = (playedFraction * widthPx).coerceIn(0f, widthPx)

        // Floating timestamp bubble while dragging
        if (isDragging && duration > 0L) {
            Surface(
                color = Color(0xE6181818),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.offset {
                    IntOffset(
                        x = (thumbX - with(density) { 24.dp.toPx() }).roundToInt()
                            .coerceIn(0, (widthPx - with(density) { 48.dp.toPx() }).roundToInt().coerceAtLeast(0)),
                        y = -with(density) { 28.dp.toPx() }.roundToInt()
                    )
                }
            ) {
                Text(
                    text = formatTime((dragFraction * duration).toLong()),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val barHeight = if (isDragging) 4.5.dp.toPx() else 3.dp.toPx()
            val centerY = size.height / 2f
            val thumbRadius = if (isDragging) 8.dp.toPx() else 6.dp.toPx()

            // Base track
            drawLine(
                color = Color.White.copy(alpha = 0.25f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = barHeight,
                cap = StrokeCap.Round
            )

            // Buffered progress
            if (bufferedFraction > 0f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.5f),
                    start = Offset(0f, centerY),
                    end = Offset(size.width * bufferedFraction, centerY),
                    strokeWidth = barHeight,
                    cap = StrokeCap.Round
                )
            }

            // YouTube Red played progress
            drawLine(
                color = YouTubeRed,
                start = Offset(0f, centerY),
                end = Offset(size.width * playedFraction, centerY),
                strokeWidth = barHeight,
                cap = StrokeCap.Round
            )

            // Red scrubber thumb
            drawCircle(
                color = YouTubeRed,
                radius = thumbRadius,
                center = Offset(size.width * playedFraction, centerY)
            )
        }
    }
}

@Composable
private fun CircleControlButton(
    size: androidx.compose.ui.unit.Dp,
    backgroundAlpha: Float = 0.42f,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = backgroundAlpha))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun DoubleTapBadge(text: String) {
    Surface(
        color = Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(24.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun PlayIcon() {
    Canvas(modifier = Modifier.size(28.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.25f, size.height * 0.15f)
            lineTo(size.width * 0.85f, size.height * 0.50f)
            lineTo(size.width * 0.25f, size.height * 0.85f)
            close()
        }
        drawPath(path, color = Color.White)
    }
}

@Composable
private fun PauseIcon() {
    Canvas(modifier = Modifier.size(28.dp)) {
        val barWidth = size.width * 0.22f
        val barHeight = size.height * 0.68f
        val top = (size.height - barHeight) / 2f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(size.width * 0.22f, top),
            size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(size.width * 0.56f, top),
            size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f)
        )
    }
}

@Composable
private fun ReplayIcon() {
    Canvas(modifier = Modifier.size(28.dp)) {
        val stroke = 2.5.dp.toPx()
        drawArc(
            color = Color.White,
            startAngle = -60f,
            sweepAngle = 290f,
            useCenter = false,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        val arrow = Path().apply {
            moveTo(size.width * 0.50f, size.height * 0.04f)
            lineTo(size.width * 0.72f, size.height * 0.18f)
            lineTo(size.width * 0.50f, size.height * 0.30f)
            close()
        }
        drawPath(arrow, color = Color.White)
    }
}

@Composable
private fun BackChevronIcon() {
    Canvas(modifier = Modifier.size(22.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.65f, size.height * 0.20f)
            lineTo(size.width * 0.32f, size.height * 0.50f)
            lineTo(size.width * 0.65f, size.height * 0.80f)
        }
        drawPath(
            path = path,
            color = Color.White,
            style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun FullscreenIcon(isFullscreen: Boolean) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        val len = size.width * 0.26f
        val pad = size.width * 0.16f
        val right = size.width - pad
        val bottom = size.height - pad

        if (!isFullscreen) {
            // Top-left corner
            drawLine(Color.White, Offset(pad, pad), Offset(pad + len, pad), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(pad, pad), Offset(pad, pad + len), stroke, StrokeCap.Round)
            // Top-right corner
            drawLine(Color.White, Offset(right, pad), Offset(right - len, pad), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(right, pad), Offset(right, pad + len), stroke, StrokeCap.Round)
            // Bottom-left corner
            drawLine(Color.White, Offset(pad, bottom), Offset(pad + len, bottom), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(pad, bottom), Offset(pad, bottom - len), stroke, StrokeCap.Round)
            // Bottom-right corner
            drawLine(Color.White, Offset(right, bottom), Offset(right - len, bottom), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(right, bottom), Offset(right, bottom - len), stroke, StrokeCap.Round)
        } else {
            // Inward corners
            val mid = size.width * 0.38f
            val midFar = size.width - mid
            drawLine(Color.White, Offset(pad, mid), Offset(mid, mid), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(mid, pad), Offset(mid, mid), stroke, StrokeCap.Round)

            drawLine(Color.White, Offset(right, mid), Offset(midFar, mid), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(midFar, pad), Offset(midFar, mid), stroke, StrokeCap.Round)

            drawLine(Color.White, Offset(pad, midFar), Offset(mid, midFar), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(mid, bottom), Offset(mid, midFar), stroke, StrokeCap.Round)

            drawLine(Color.White, Offset(right, midFar), Offset(midFar, midFar), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(midFar, bottom), Offset(midFar, midFar), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun ZoomToggleIcon(isZoomed: Boolean) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val stroke = 1.8.dp.toPx()
        val pad = size.width * 0.18f
        drawRoundRect(
            color = if (isZoomed) YouTubeRed else Color.White,
            topLeft = Offset(pad, pad * 1.3f),
            size = androidx.compose.ui.geometry.Size(size.width - pad * 2, size.height - pad * 2.6f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
            style = Stroke(width = stroke)
        )
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

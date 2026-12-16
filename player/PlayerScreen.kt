package com.youssef.player

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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

/**
 * A video player you can drop into any project.
 *
 * Give it a URL and it plays it: ExoPlayer with the request headers the CDN expects, a retry on
 * the original address when the first one fails, ±10s, and playback speed.
 *
 * Dependencies you actually need (app/build.gradle.kts), nothing more:
 *   implementation("androidx.media3:media3-exoplayer:1.5.1")
 *   implementation("androidx.media3:media3-datasource:1.5.1")   // DefaultHttpDataSource
 *   implementation("androidx.media3:media3-ui:1.5.1")           // PlayerView
 *   implementation("androidx.activity:activity-compose:1.9.3")  // ComponentActivity + setContent
 *   implementation(platform("androidx.compose:compose-bom:2024.10.01"))
 *   implementation("androidx.compose.material3:material3")
 *   implementation("androidx.compose.ui:ui")
 * Lifecycle is read from the activity itself, so lifecycle-runtime-compose is NOT required.
 *
 * Manifest:
 *   <activity android:name=".PlayerScreen"
 *             android:exported="false"
 *             android:configChanges="orientation|screenSize|keyboardHidden"
 *             android:theme="@android:style/Theme.Material.NoActionBar" />
 *
 * Open it with:
 *   startActivity(PlayerScreen.intent(context, url))
 */
class PlayerScreen : ComponentActivity() {

    companion object {

        const val EXTRA_URL = "url"
        const val EXTRA_FALLBACK = "fallback"
        const val EXTRA_TITLE = "title"

        /**
         * The user agent the player presents. Some CDNs hand back a different (or no) stream to a
         * plain client, so this is set on every request the player makes.
         */
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Version/4.0 Chrome/88.0.4324.93 Mobile Safari/537.36"

        /** Sent with every request: these hosts expect the page they came from. */
        const val REFERER = "https://www.facebook.com/"

        /**
         * The carrier-friendly twin of an fbcdn stream: the host's leading "video" becomes
         * "z-m-video", path and query untouched. On carriers that bundle Facebook this host can be
         * the one that is not charged. Returns null when the address is not one of those hosts.
         */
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
            if (!host.endsWith("fbcdn.net")) return null
            if (!host.startsWith("video")) return null
            val tail = host.substring("video".length)
            if (tail.isNotEmpty() && tail[0] != '.' && tail[0] != '-') return null
            return "$scheme://z-m-video$tail$rest"
        }

        fun intent(context: android.content.Context, url: String, title: String = ""): android.content.Intent =
            android.content.Intent(context, PlayerScreen::class.java)
                .putExtra(EXTRA_URL, dataSaving(url) ?: url)
                .putExtra(EXTRA_FALLBACK, url)
                .putExtra(EXTRA_TITLE, title)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (url.isBlank()) {
            finish()
            return
        }
        setContent {
            MaterialTheme {
                PlayerScreenContent(
                    url = url,
                    fallback = intent.getStringExtra(EXTRA_FALLBACK).orEmpty(),
                    title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                )
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PlayerScreenContent(url: String, fallback: String = "", title: String = "") {
    val context = LocalContext.current
    var source by remember { mutableStateOf(url) }
    var retried by remember { mutableStateOf(false) }

    val player = remember {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(PlayerScreen.USER_AGENT)
            .setDefaultRequestProperties(mapOf("Referer" to PlayerScreen.REFERER))
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
        val mediaSource = DefaultMediaSourceFactory(http)
        ExoPlayer.Builder(context, mediaSource).build().apply {
            // Media playback: the player takes audio focus itself (pausing what was playing) and
            // gives it back when it is done, and stops when headphones are unplugged.
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
            setMediaItem(MediaItem.fromUri(source))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val other = fallback.ifBlank { url }
                if (!retried && other != source) {
                    retried = true
                    source = other
                    val resumeAt = player.currentPosition.coerceAtLeast(0L)
                    player.setMediaItem(MediaItem.fromUri(other))
                    player.prepare()
                    player.seekTo(resumeAt)
                    player.playWhenReady = true
                } else {
                    Toast.makeText(context, "تعذّر تشغيل هذا الفيديو", Toast.LENGTH_LONG).show()
                }
            }
        }
        player.addListener(listener)
        player.play()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Pause when the screen goes away, carry on when it comes back. Read from the activity
    // itself, so no lifecycle-compose dependency is needed.
    val activity = context as? ComponentActivity
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> player.play()
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    var speed by remember { mutableStateOf(1f) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { view ->
                PlayerView(view).apply {
                    this.player = player
                    useController = true
                    keepScreenOn = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (title.isNotBlank()) {
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 12.sp,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { player.seekBack() }) {
                Text("-10", color = Color.White, fontSize = 13.sp)
            }
            TextButton(onClick = { player.seekForward() }) {
                Text("+10", color = Color.White, fontSize = 13.sp)
            }
            TextButton(onClick = {
                speed = nextSpeed(speed)
                player.setPlaybackSpeed(speed)
            }) {
                Text(formatSpeed(speed), color = Color.White, fontSize = 13.sp)
            }
        }
    }
}

private fun nextSpeed(current: Float): Float {
    val steps = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    val index = steps.indexOfFirst { it == current }
    return steps[(index + 1) % steps.size]
}

private fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

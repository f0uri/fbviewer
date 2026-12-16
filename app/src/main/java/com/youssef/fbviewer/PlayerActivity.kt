package com.youssef.fbviewer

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Our own player.
 *
 * It is handed one URL: the fbcdn stream the page was already playing, with the host changed to
 * the one carriers bundle when that applies. No cookie of his goes with the request; if the CDN
 * refuses an anonymous fetch, the app says so and the video stays in the Facebook page.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_FALLBACK = "fallback"
        const val EXTRA_TITLE = "title"
        private const val PREFS = "player"
        private const val SEEN_NOTE = "seen_data_note"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferred = intent.getStringExtra(EXTRA_URL).orEmpty()
        val fallback = intent.getStringExtra(EXTRA_FALLBACK).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (preferred.isBlank()) {
            finish()
            return
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val firstPlay = !prefs.getBoolean(SEEN_NOTE, false)
        prefs.edit().putBoolean(SEEN_NOTE, true).apply()

        setContent {
            FbTheme {
                val context = LocalContext.current
                var source by remember { mutableStateOf(preferred) }
                var retried by remember { mutableStateOf(false) }
                var noteVisible by remember { mutableStateOf(firstPlay) }
                val player = remember {
                    val http = DefaultHttpDataSource.Factory()
                        .setUserAgent(Facebook.USER_AGENT)
                        .setDefaultRequestProperties(mapOf("Referer" to Facebook.REFERER))
                        .setConnectTimeoutMs(20_000)
                        .setReadTimeoutMs(20_000)
                        .setAllowCrossProtocolRedirects(true)
                    val mediaSource = DefaultMediaSourceFactory(context, http)
                    ExoPlayer.Builder(context, mediaSource).build().apply {
                        setMediaItem(MediaItem.fromUri(preferred))
                        prepare()
                        playWhenReady = true
                    }
                }
                DisposableEffect(Unit) {
                    val listener = object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            val other = fallback.ifBlank { preferred }
                            if (!retried && other != source) {
                                retried = true
                                source = other
                                player.setMediaItem(MediaItem.fromUri(other))
                                player.prepare()
                                player.playWhenReady = true
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.play_error),
                                    Toast.LENGTH_LONG
                                ).show()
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
                LaunchedEffect(noteVisible) {
                    if (noteVisible) {
                        delay(6500)
                        noteVisible = false
                    }
                }
                var speed by remember { mutableStateOf(1f) }
                Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(
                        factory = { view ->
                            PlayerView(view).apply {
                                this.player = player
                                useController = true
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (noteVisible) {
                        Text(
                            text = context.getString(R.string.data_note),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontFamily = PlexArabic,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 28.dp, start = 16.dp, end = 16.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.6f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            fontFamily = PlexArabic,
                            maxLines = 1,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(top = 84.dp, start = 16.dp, end = 16.dp)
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
        }
    }

    private fun nextSpeed(current: Float): Float {
        val steps = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val index = steps.indexOfFirst { it == current }
        return steps[(index + 1) % steps.size]
    }

    private fun formatSpeed(speed: Float): String =
        if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"
}

package com.youssef.fbviewer

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The three tabs. The first two are pages; the third is our own list. */
private enum class Tab(val labelRes: Int, val icon: ImageVector) {
    HOME(R.string.tab_home, Icons.Filled.Home),
    REELS(R.string.tab_reels, Icons.Filled.Movie),
    RECENT(R.string.tab_recent, Icons.Filled.History)
}

class MainActivity : ComponentActivity() {

    companion object {
        /** A link handed to us by Facebook's share sheet, or opened from elsewhere. */
        @Volatile
        var incomingLink: String? = null
    }

    private fun readIncoming(intent: Intent?) {
        if (intent == null) return
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }.orEmpty()
        val match = Regex("https?://[^\\s]+").find(text)?.value
        if (match != null && Facebook.isFacebook(match)) incomingLink = match
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIncoming(intent)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            FbTheme {
                Root()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIncoming(intent)
        recreate()
    }
}

@Composable
private fun Root() {
    val context = LocalContext.current
    var signedIn by remember { mutableStateOf(hasFacebookCookie()) }
    var started by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var message by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var inReels by remember { mutableStateOf(false) }
    var viewport by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    var xhrCount by remember { mutableStateOf(0) }
    var xhrHits by remember { mutableStateOf(0) }
    var xhrStatuses by remember { mutableStateOf("") }
    var xhrUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var showDiag by remember { mutableStateOf(false) }
    var lastStep by remember { mutableStateOf("—") }
    var expanded by remember { mutableStateOf(false) }
    var overlayUrl by remember { mutableStateOf<String?>(null) }
    var overlayFallback by remember { mutableStateOf("") }
    var overlayTitle by remember { mutableStateOf("") }
    var autoPlayPending by remember { mutableStateOf(false) }
    var lastShareAt by remember { mutableStateOf(0L) }
    var autoOpen by remember { mutableStateOf(prefsAutoOpen(context)) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var recent by remember { mutableStateOf(Recent.all(context)) }
    val web = remember { mutableStateOf<WebView?>(null) }
    val pendingUrl = remember { mutableStateOf<String?>(null) }

    fun open(target: Tab) {
        tab = target
        val view = web.value ?: return
        when (target) {
            Tab.HOME -> view.loadUrl(Facebook.HOME_URL)
            Tab.REELS -> view.loadUrl(Facebook.REELS_URL)
            Tab.RECENT -> Unit
        }
    }

    fun play(chosen: String) {
        val view = web.value
        val page = view?.url.orEmpty()
        val title = Facebook.titleOf(view?.title, page.ifBlank { chosen })
        Recent.add(context, Watched(url = chosen, title = title, at = System.currentTimeMillis()))
        recent = Recent.all(context)
        overlayFallback = chosen
        overlayTitle = title
        overlayUrl = Facebook.dataSaving(chosen) ?: chosen
        // The page keeps its state underneath: it is paused, never torn down.
        view?.onPause()
        view?.evaluateJavascript(
            "(function(){var v=document.querySelectorAll('video');" +
                "for(var i=0;i<v.length;i++){try{v[i].pause();}catch(e){}}})()"
        ) { }
        expanded = false
    }

    fun closeOverlay() {
        overlayUrl = null
        web.value?.onResume()
    }

    fun waitForRequestThenPlay(count: Int, asked: Boolean) {
        scope.launch {
            var late: String? = null
            var waited = 0
            while (waited < 2500 && late == null) {
                delay(150)
                waited += 150
                late = Facebook.MediaTap.best()
            }
            val arrived = late
            if (arrived != null) {
                play(arrived)
            } else {
                message = when {
                    count <= 0 -> context.getString(R.string.fail_no_source)
                    asked -> context.getString(R.string.fail_played_no_request)
                    else -> context.getString(R.string.fail_play_refused)
                }
            }
        }
    }

    fun startAndWait(view: WebView) {
        view.evaluateJavascript(Facebook.PLAY_JS) { playRaw ->
            val playInfo = runCatching { org.json.JSONObject(Facebook.unquote(playRaw)) }.getOrNull()
            waitForRequestThenPlay(
                playInfo?.optInt("n", 0) ?: 0,
                playInfo?.optBoolean("played", false) ?: false
            )
        }
    }

    fun handOff() {
        val captured = Facebook.MediaTap.best()
        if (captured != null) {
            lastStep = "شبكة"
            play(captured)
            return
        }
        val view = web.value
        if (view == null) {
            message = context.getString(R.string.no_video)
            return
        }
        // 1) what the page's own XHR/fetch answers carried
        val fromHook = xhrUrls.firstOrNull { it.contains(".mp4", ignoreCase = true) }
            ?: xhrUrls.firstOrNull()
        if (fromHook != null) {
            lastStep = "XHR"
            play(fromHook)
            return
        }
        // 2) the page as it stands: its own payload often carries the address
        view.evaluateJavascript(Facebook.EXTRACT_JS) { raw ->
            val info = runCatching { org.json.JSONObject(Facebook.unquote(raw)) }.getOrNull()
            val array = info?.optJSONArray("urls")
            val found = buildList {
                if (array != null) {
                    for (i in 0 until array.length()) {
                        val value = array.optString(i)
                        if (value.startsWith("http")) add(value)
                    }
                }
            }
            val fromPage = found.firstOrNull { it.contains(".mp4", ignoreCase = true) }
                ?: found.firstOrNull { Facebook.isStreamCandidate(it) }
                ?: found.firstOrNull()
            if (fromPage != null) {
                lastStep = "HTML"
                play(fromPage)
                return@evaluateJavascript
            }
            // 3) ask for the reel page itself, in the page's own session
            val id = Facebook.reelId(view.url.orEmpty())
            if (id == null) {
                startAndWait(view)
                return@evaluateJavascript
            }
            view.evaluateJavascript(Facebook.fetchJs(id)) { fetchedRaw ->
                val fetched = runCatching {
                    org.json.JSONObject(Facebook.unquote(fetchedRaw))
                }.getOrNull()
                val step = fetched?.optString("step").orEmpty()
                val fetchedArray = fetched?.optJSONArray("urls")
                val urls = buildList {
                    if (fetchedArray != null) {
                        for (i in 0 until fetchedArray.length()) {
                            val value = fetchedArray.optString(i)
                            if (value.startsWith("http")) add(value)
                        }
                    }
                }
                val picked = urls.firstOrNull { it.contains(".mp4", ignoreCase = true) }
                    ?: urls.firstOrNull()
                if (picked != null) {
                    lastStep = "طلب الصفحة"
                    play(picked)
                } else {
                    lastStep = "فشل: $step"
                    message = if (step == "nothing_parseable") {
                        context.getString(R.string.fail_nothing_parseable)
                    } else {
                        context.getString(R.string.fail_request_refused)
                    }
                }
            }
        }
    }

    fun currentLink(onLink: (String) -> Unit) {
        val view = web.value
        if (view == null) {
            onLink(view?.url.orEmpty())
            return
        }
        view.evaluateJavascript(Facebook.LINK_JS) { raw ->
            val link = Facebook.unquote(raw)
            onLink(if (link.startsWith("http")) link else view.url.orEmpty())
        }
    }

    fun copyLink() {
        currentLink { link ->
            if (link.isBlank()) {
                message = context.getString(R.string.fail_no_link)
                return@currentLink
            }
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("link", link))
            message = context.getString(R.string.copied)
            expanded = false
            handOff()
        }
    }

    fun shareLink() {
        currentLink { link ->
            if (link.isBlank()) {
                message = context.getString(R.string.fail_no_link)
                return@currentLink
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, link)
            }
            context.startActivity(Intent.createChooser(send, context.getString(R.string.share)))
            expanded = false
        }
    }

    BackHandler(enabled = started) {
        if (overlayUrl != null) {
            closeOverlay()
            return@BackHandler
        }
        val view = web.value
        if (tab != Tab.HOME) {
            open(Tab.HOME)
        } else if (view != null && view.canGoBack()) {
            view.goBack()
        } else {
            started = false
        }
    }

    LaunchedEffect(tab) {
        var lastAuto = ""
        while (true) {
            val candidate = Facebook.MediaTap.best()
            ready = candidate != null
            if (autoOpen && candidate != null && candidate != lastAuto) {
                lastAuto = candidate
                if (tab != Tab.RECENT) play(candidate)
            }
            val here = web.value?.url.orEmpty()
            inReels = tab != Tab.RECENT && (here.contains("/reel", true) || here.contains("/reels", true))
            if (!inReels) {
                anchor = null
                ready = false
            }
            web.value?.evaluateJavascript(Facebook.HOOK_STATE_JS) { raw ->
                val state = runCatching { org.json.JSONObject(Facebook.unquote(raw)) }.getOrNull()
                if (state != null) {
                    xhrCount = state.optInt("count", xhrCount)
                    xhrHits = state.optInt("hits", xhrHits)
                    val urls = state.optJSONArray("urls")
                    if (urls != null) {
                        xhrUrls = buildList {
                            for (i in 0 until urls.length()) {
                                val value = urls.optString(i)
                                if (value.startsWith("http")) add(value)
                            }
                        }
                    }
                    val shareAt = state.optLong("shareAt", 0L)
                    if (shareAt > 0L && shareAt != lastShareAt) {
                        lastShareAt = shareAt
                        handOff()
                    }
                    val statuses = state.optJSONArray("statuses")
                    if (statuses != null) {
                        xhrStatuses = buildList {
                            for (i in 0 until statuses.length()) add(statuses.optString(i))
                        }.joinToString(", ")
                    }
                }
            }
            if (inReels) {
                web.value?.evaluateJavascript(Facebook.RECT_JS) { raw ->
                    val info = runCatching { org.json.JSONObject(Facebook.unquote(raw)) }.getOrNull()
                    val count = info?.optInt("n", 0) ?: 0
                    viewport = androidx.compose.ui.geometry.Size(
                        info?.optDouble("vw", 0.0)?.toFloat() ?: 0f,
                        info?.optDouble("vh", 0.0)?.toFloat() ?: 0f
                    )
                    anchor = if (count > 0) {
                        androidx.compose.ui.geometry.Rect(
                            info!!.optDouble("x", 0.0).toFloat(),
                            info.optDouble("y", 0.0).toFloat(),
                            info.optDouble("w", 0.0).toFloat(),
                            info.optDouble("h", 0.0).toFloat()
                        )
                    } else {
                        null
                    }
                }
            }
            delay(700)
        }
    }

    LaunchedEffect(started) {
        val link = MainActivity.incomingLink
        if (started && link != null) {
            MainActivity.incomingLink = null
            started = true
            pendingUrl.value = link
            autoPlayPending = true
        }
    }

    LaunchedEffect(message) {
        if (message != null) {
            delay(2600)
            message = null
        }
    }

    if (!started) {
        LoginScreen(
            onLogin = {
                signedIn = true
                started = true
                pendingUrl.value = Facebook.LOGIN_URL
            },
            onAnonymous = {
                started = true
                pendingUrl.value = Facebook.HOME_URL
            }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        FacebookPage(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            startUrl = pendingUrl.value ?: Facebook.HOME_URL,
            onReady = { view -> web.value = view; pendingUrl.value = null },
            onPageChanged = { url ->
                if (url != null && url.contains("/login", ignoreCase = true)) signedIn = false
                if (autoPlayPending) {
                    autoPlayPending = false
                    handOff()
                }
            },
            onProblem = { text -> problem = text }
        )

        overlayUrl?.let { stream ->
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                com.youssef.player.YouTubeStylePlayerScreen(
                    url = stream,
                    fallback = overlayFallback,
                    title = overlayTitle,
                    onBack = { closeOverlay() }
                )
                Text(
                    text = "إغلاق",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { closeOverlay() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        if (tab == Tab.RECENT) {
            RecentScreen(
                items = recent,
                autoOpen = autoOpen,
                onAutoOpen = { value -> autoOpen = value; saveAutoOpen(context, value) },
                onPlay = { item ->
                    val intent = Intent(context, PlayerActivity::class.java)
                        .putExtra(PlayerActivity.EXTRA_URL, Facebook.dataSaving(item.url) ?: item.url)
                        .putExtra(PlayerActivity.EXTRA_FALLBACK, item.url)
                        .putExtra(PlayerActivity.EXTRA_TITLE, item.title)
                    context.startActivity(intent)
                },
                onSignOut = {
                    signOut()
                    signedIn = false
                    started = false
                }
            )
        }

        problem?.let { text ->
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(14.dp)
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    Text(
                        text = "إعادة المحاولة",
                        style = MaterialTheme.typography.labelMedium,
                        color = Accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                problem = null
                                web.value?.let { view ->
                                    view.settings.userAgentString = null
                                    view.loadUrl(Facebook.HOME_URL)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    Text(
                        text = "m.facebook.com",
                        style = MaterialTheme.typography.labelMedium,
                        color = Accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                problem = null
                                web.value?.loadUrl("https://m.facebook.com/")
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        if (showDiag) {
            DiagnosticsDialog(
                pageUrl = web.value?.url.orEmpty(),
                reel = Facebook.reelId(web.value?.url.orEmpty()) ?: "—",
                responses = xhrCount,
                withVideo = xhrHits,
                statuses = xhrStatuses.ifBlank { "—" },
                step = lastStep,
                onDismiss = { showDiag = false }
            )
        }

        message?.let { text ->
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 108.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        if (tab != Tab.RECENT && inReels) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val statusBar = androidx.compose.foundation.layout.WindowInsets.statusBars
                .getTop(density)
            val scale = web.value?.scale ?: 1f
            val spot = anchor
            val sizePx = with(density) { 56.dp.toPx() }
            val viewW = viewport.width * scale
            val viewH = viewport.height * scale
            if (spot != null && spot.width > 0f) {
                val cx = spot.left * scale + spot.width * scale / 2f
                val cy = spot.top * scale + spot.height * scale / 2f + statusBar
                Bubble(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .graphicsLayer {
                            translationX = cx - sizePx / 2f
                            translationY = cy - sizePx / 2f
                        },
                    ready = ready,
                    onClick = { handOff() }
                )
            } else {
                // No video element to measure (a page that refuses to play has none): sit on the
                // middle of the visible area, where the reel's own play button is.
                val cx = if (viewW > 0f) viewW / 2f else 0f
                val cy = if (viewH > 0f) statusBar + viewH * 0.45f else 0f
                Bubble(
                    modifier = if (viewW > 0f) {
                        Modifier
                            .align(Alignment.TopStart)
                            .graphicsLayer {
                                translationX = cx - sizePx / 2f
                                translationY = cy - sizePx / 2f
                            }
                    } else {
                        Modifier
                            .align(Alignment.BottomStart)
                            .navigationBarsPadding()
                            .padding(start = 20.dp, bottom = 96.dp)
                    },
                    ready = ready,
                    onClick = {
                        val captured = Facebook.MediaTap.best()
                        if (captured != null) play(captured) else expanded = !expanded
                    },
                    onLongClick = { showDiag = true }
                )
            }

            if (expanded) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 20.dp, bottom = 160.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ActionChip(text = context.getString(R.string.action_copy)) { copyLink() }
                    ActionChip(text = context.getString(R.string.action_share)) { shareLink() }
                }
            }
        }

        BottomBar(
            current = tab,
            onSelect = { open(it) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        )
    }
}

@Composable
private fun LoginScreen(onLogin: () -> Unit, onAnonymous: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            text = context.getString(R.string.app_name),
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = context.getString(R.string.login_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = context.getString(R.string.login_cta),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(CircleShape)
                .background(Accent)
                .clickable { onLogin() }
                .padding(top = 17.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = context.getString(R.string.login_anonymous),
            style = MaterialTheme.typography.labelMedium,
            color = Accent,
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .clickable { onAnonymous() }
                .padding(vertical = 12.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = context.getString(R.string.privacy_head),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            PrivacyRow(R.string.privacy_session, R.string.privacy_session_value, first = true)
            PrivacyRow(R.string.privacy_password, R.string.privacy_password_value)
            PrivacyRow(R.string.privacy_links, R.string.privacy_links_value)
            PrivacyRow(R.string.privacy_data, R.string.privacy_data_value)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = context.getString(R.string.login_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(40.dp))
        Text(
            text = context.getString(
                R.string.version_line,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun PrivacyRow(label: Int, value: Int, first: Boolean = false) {
    val context = LocalContext.current
    Column {
        if (!first) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp)
                    .height(0.5.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = context.getString(label),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = context.getString(value),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun FacebookPage(
    modifier: Modifier,
    startUrl: String,
    onReady: (WebView) -> Unit,
    onPageChanged: (String?) -> Unit,
    onProblem: (String) -> Unit
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.userAgentString = Facebook.LITE_USER_AGENT
                settings.loadsImagesAutomatically = true
                settings.databaseEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.setSupportMultipleWindows(false)
                settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
                android.util.Log.i("fbviewer", "load $startUrl ua=${settings.userAgentString}")
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?
                    ): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        if (Facebook.isWebScheme(url)) return false
                        val recovered = Facebook.recoverFromDeepLink(url)
                        if (recovered != null) {
                            view?.loadUrl(recovered)
                        }
                        return true
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?
                    ): android.webkit.WebResourceResponse? {
                        val url = request?.url?.toString()
                        if (url != null && Facebook.isStreamCandidate(url)) {
                            Facebook.MediaTap.record(url)
                        }
                        if (url != null && Facebook.isPhotoCandidate(url)) {
                            Photos.intercept(url)?.let { return it }
                        }
                        return null
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        view?.evaluateJavascript(Facebook.HOOK_JS) { }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(Facebook.HOOK_JS) { }
                        android.util.Log.i("fbviewer", "finished $url title=${view?.title}")
                        onPageChanged(url)
                        view?.evaluateJavascript(
                            "(document.body ? document.body.innerText.trim().length : 0)"
                        ) { count ->
                            val text = count?.trim('"')?.toIntOrNull() ?: -1
                            if (text in 0..40) {
                                onProblem(
                                    "الصفحة خرجات خاوية.\n" +
                                        "الرابط: ${url ?: "-"}\n" +
                                        "العنوان: ${view?.title ?: "-"}\n" +
                                        "نص الصفحة: $text حرف"
                                )
                            }
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?,
                        error: android.webkit.WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            android.util.Log.e(
                                "fbviewer",
                                "error ${request.url} ${error?.errorCode} ${error?.description}"
                            )
                            onProblem(
                                "ما تحملاتش الصفحة.\n" +
                                    "الرابط: ${request.url}\n" +
                                    "الكود: ${error?.errorCode}\n" +
                                    "الوصف: ${error?.description}"
                            )
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?,
                        errorResponse: android.webkit.WebResourceResponse?
                    ) {
                        if (request?.isForMainFrame == true) {
                            android.util.Log.e(
                                "fbviewer",
                                "http ${errorResponse?.statusCode} ${request.url}"
                            )
                            onProblem(
                                "فيسبوك رجع خطأ.\n" +
                                    "الرابط: ${request.url}\n" +
                                    "الحالة: HTTP ${errorResponse?.statusCode}\n" +
                                    "السبب: ${errorResponse?.reasonPhrase ?: "-"}"
                            )
                        }
                    }
                }
                loadUrl(startUrl)
                onReady(this)
            }
        }
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    modifier: Modifier,
    ready: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(Accent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = stringRes(R.string.bubble_desc),
            tint = Color.White,
            modifier = Modifier.size(28.dp)
        )
        if (ready) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
            .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Tab.entries.forEach { entry ->
            val selected = entry == current
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        else Color.Transparent
                    )
                    .clickable { onSelect(entry) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = stringRes(entry.labelRes),
                    tint = if (selected) Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringRes(entry.labelRes),
                    color = if (selected) Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    fontFamily = PlexArabic
                )
            }
        }
    }
}

@Composable
private fun RecentScreen(
    items: List<Watched>,
    autoOpen: Boolean,
    onAutoOpen: (Boolean) -> Unit,
    onPlay: (Watched) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        Text(
            text = context.getString(R.string.tab_recent),
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(16.dp))
        if (items.isEmpty()) {
            Text(
                text = context.getString(R.string.recent_empty),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = context.getString(R.string.recent_empty_sub),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surface)
            ) {
                items.forEachIndexed { index, item ->
                    Column {
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp)
                                    .height(0.5.dp)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlay(item) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.url.substringAfter("://").take(48),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surface)
                .clickable { onAutoOpen(!autoOpen) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = context.getString(R.string.auto_open),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = context.getString(R.string.auto_open_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
            androidx.compose.material3.Switch(
                checked = autoOpen,
                onCheckedChange = { onAutoOpen(it) }
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = context.getString(R.string.sign_out),
            style = MaterialTheme.typography.labelMedium,
            color = Accent,
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .clickable { onSignOut() }
                .padding(vertical = 14.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Text(
            text = context.getString(R.string.sign_out_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth().padding(bottom = 120.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun ActionChip(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun DiagnosticsDialog(
    pageUrl: String,
    reel: String,
    responses: Int,
    withVideo: Int,
    statuses: String,
    step: String,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(text = "حسنًا", color = Accent)
            }
        },
        title = { Text(text = "التشخيص", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                DiagLine("الرابط", pageUrl.take(70))
                DiagLine("رقم الريل", reel)
                DiagLine("ردود XHR/fetch", responses.toString())
                DiagLine("فيها رابط فيديو", withVideo.toString())
                DiagLine("آخر الأكواد", statuses)
                DiagLine("آخر خطوة", step)
            }
        }
    )
}

@Composable
private fun DiagLine(label: String, value: String) {
    Column(modifier = Modifier.padding(bottom = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun stringRes(id: Int): String = LocalContext.current.getString(id)

private fun prefsAutoOpen(context: android.content.Context): Boolean =
    context.getSharedPreferences("player", android.content.Context.MODE_PRIVATE)
        .getBoolean("auto_open", false)

private fun saveAutoOpen(context: android.content.Context, value: Boolean) {
    context.getSharedPreferences("player", android.content.Context.MODE_PRIVATE)
        .edit().putBoolean("auto_open", value).apply()
}

private fun hasFacebookCookie(): Boolean {
    val cookie = CookieManager.getInstance().getCookie("https://m.facebook.com")
    return !cookie.isNullOrBlank()
}

private fun signOut() {
    val cookies = CookieManager.getInstance()
    cookies.removeAllCookies(null)
    cookies.flush()
    WebStorage.getInstance().deleteAllData()
}

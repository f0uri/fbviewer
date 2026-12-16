package com.youssef.fbviewer

/**
 * The link work, kept out of the UI so it can be tested without a device.
 *
 * Nothing here talks to Facebook: the app never sends his cookies anywhere. The one URL we read is
 * the one the page in front of him is already playing, and the player asks for it without cookies.
 */
object Facebook {

    const val LOGIN_URL = "https://www.facebook.com/login.php"
    const val HOME_URL = "https://www.facebook.com/"
    const val REELS_URL = "https://www.facebook.com/reels/"

    /**
     * The user agent the reference app uses everywhere: the page fetch, media playback and the
     * WebView itself. It reads as the Facebook app on Android rather than a browser, which is why
     * the pages it gets are the app's own pages and not the browser shell that came back blank.
     */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/88.0.4324.93 Mobile Safari/537.36 " +
            "[FBAN/EMA;FBLC/ar_AR;FB_WAB/368.0.0.5.95]"

    /**
     * What the WebView itself presents. Not the Facebook app agent: with that, Facebook answers as
     * Facebook Lite and hands back a fbblite:// deep link the WebView cannot load. A plain Chrome
     * mobile agent, with no "wv" token and no [FBAN] segment, gets the ordinary mobile web.
     */
    const val WEBVIEW_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    /**
     * The Facebook Lite identity. Facebook serves its lite pages to this rather than the heavy
     * mobile web with the "Open app" banner, which is both lighter to load and smaller to parse.
     */
    const val LITE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/88.0.4324.93 Mobile Safari/537.36 " +
            "[FBAN/FBLite;FBAV/368.0.0.5.95;FBBV/356000000;FBDM/{density=2.0,width=720,height=1440};" +
            "FBLC/ar_AR;FBMF/samsung;FBBD/samsung;FBPN/com.facebook.lite;FBDV/SM-A536B;FBSV/13;" +
            "FBOP/1;FBCA/armeabi-v7a:armeabi;]"

    const val REFERER = "https://www.facebook.com/"

    /** The id of the reel or video in an address, or null when the address carries none. */
    fun reelId(url: String): String? {
        val path = url.substringAfter("://", "").substringBefore('?').substringBefore('#')
        val segments = path.split('/').filter { it.isNotBlank() }
        for (i in segments.indices) {
            val segment = segments[i]
            if ((segment == "reel" || segment == "reels" || segment == "videos") &&
                i + 1 < segments.size && segments[i + 1].all { it.isDigit() }
            ) {
                return segments[i + 1]
            }
        }
        val query = url.substringAfter('?', "")
        for (pair in query.split('&')) {
            val name = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            if ((name == "v" || name == "video_id") && value.all { it.isDigit() } && value.isNotEmpty()) {
                return value
            }
        }
        return null
    }

    /**
     * Ask the page itself for the reel, in the page's own session, and read the address out of the
     * answer. The browser sends its own cookies here; the app never reads or holds them.
     *
     * It answers with the step it reached, so a failure says which step failed.
     */
    fun fetchJs(id: String): String = """
        (async function(){
          var keys = ["browser_native_sd_url","browser_native_hd_url","playable_url",
                      "playable_url_quality_hd","playable_url_sd","playable_url_dash",
                      "sd_src_no_ratelimit","hd_src_no_ratelimit","sd_src","hd_src",
                      "hls_playlist_url","video_hls_playlist_url","playlist_url","manifest_url"];
          function scan(html){
            var out = [];
            if (!html) { return out; }
            for (var i = 0; i < keys.length; i++) {
              var re = new RegExp('"' + keys[i] + '"\s*:\s*"([^"]+)"', 'g');
              var m;
              while ((m = re.exec(html)) !== null) {
                var v = m[1]
                  .replace(/\\//g, '/')
                  .replace(/\u0025/g, '%')
                  .replace(/\u003D/g, '=')
                  .replace(/\u0026/g, '&')
                  .replace(/\u003F/g, '?')
                  .replace(/&amp;amp;amp;/g, '&');
                if (v.indexOf('http') === 0 && out.indexOf(v) === -1) { out.push(v); }
              }
            }
            return out;
          }
          var id = '$id';
          var base = window.location.origin;
          var tries = [base + '/reel/' + id, base + '/reels/' + id];
          var statuses = [];
          for (var t = 0; t < tries.length; t++) {
            try {
              var response = await fetch(tries[t], {credentials: 'include', headers: {'Accept': 'text/html'}});
              statuses.push(response.status);
              if (response.ok) {
                var html = await response.text();
                var found = scan(html);
                if (found.length > 0) {
                  return JSON.stringify({step: 'ok', urls: found.slice(0, 6), statuses: statuses});
                }
              }
            } catch (e) {
              statuses.push('error');
            }
          }
          return JSON.stringify({step: 'nothing_parseable', urls: [], statuses: statuses});
        })()
    """.trimIndent()

    /**
     * Facebook's deep links come as fbblite://litewebview/?uri=<encoded>. When the encoded target
     * is an http(s) address, that is the page to load; anything else is dropped silently.
     */
    fun recoverFromDeepLink(url: String): String? {
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            if (pair.substringBefore('=').equals("uri", ignoreCase = true)) {
                val raw = pair.substringAfter('=', "")
                if (raw.isEmpty()) continue
                val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }
                    .getOrElse { raw }
                if (decoded.startsWith("http://", true) || decoded.startsWith("https://", true)) {
                    return decoded
                }
            }
        }
        return null
    }

    /** True for the schemes the WebView may load itself. */
    fun isWebScheme(url: String): Boolean =
        url.startsWith("http://", true) || url.startsWith("https://", true)

    /**
     * The addresses the page itself carries in its source: the JSON the app's own scripts read.
     * This is the first thing a tap tries, because a page that refuses to play (a carrier that
     * blocks video, for instance) still ships the address in its payload.
     */
    val EXTRACT_JS: String = """
        (function(){
          var keys = ["browser_native_sd_url","browser_native_hd_url","playable_url",
                      "playable_url_quality_hd","playable_url_sd","playable_url_dash",
                      "sd_src_no_ratelimit","hd_src_no_ratelimit","sd_src","hd_src",
                      "hls_playlist_url","video_hls_playlist_url","playlist_url","manifest_url"];
          var found = [];
          function scan(html){
            if (!html) { return; }
            for (var i = 0; i < keys.length; i++) {
              var re = new RegExp('"' + keys[i] + '"\\s*:\\s*"([^"]+)"', 'g');
              var m;
              while ((m = re.exec(html)) !== null) {
                var v = m[1]
                  .replace(/\\\//g, '/')
                  .replace(/\\u0025/g, '%')
                  .replace(/\\u003D/g, '=')
                  .replace(/\\u0026/g, '&')
                  .replace(/\\u003F/g, '?')
                  .replace(/&amp;amp;amp;/g, '&');
                if (v.indexOf('http') === 0 && found.indexOf(v) === -1) { found.push(v); }
              }
            }
          }
          try { scan(document.documentElement.innerHTML); } catch (e) {}
          try {
            var ifr = document.querySelectorAll('iframe');
            for (var j = 0; j < ifr.length; j++) {
              try {
                var d = ifr[j].contentDocument;
                if (d) { scan(d.documentElement.innerHTML); }
              } catch (e) {}
            }
          } catch (e) {}
          return JSON.stringify({count: found.length, urls: found.slice(0, 8)});
        })()
    """.trimIndent()

    /**
     * Where the video is on screen, in CSS pixels of the top document, frames folded in by their
     * own offset. This is what puts the bubble on the play triangle instead of in a corner.
     */
    val RECT_JS: String = """
        (function(){
          var rects = [];
          function walk(root, ox, oy, depth){
            if (!root || depth > 3) { return; }
            try {
              var vids = root.querySelectorAll('video');
              for (var i = 0; i < vids.length; i++) {
                var r = vids[i].getBoundingClientRect();
                if (r.width > 40 && r.height > 40) {
                  rects.push({x: r.left + ox, y: r.top + oy, w: r.width, h: r.height});
                }
              }
            } catch (e) {}
            try {
              var ifr = root.querySelectorAll('iframe');
              for (var j = 0; j < ifr.length; j++) {
                try {
                  var doc = ifr[j].contentDocument;
                  if (doc) {
                    var fr = ifr[j].getBoundingClientRect();
                    walk(doc, ox + fr.left, oy + fr.top, depth + 1);
                  }
                } catch (e) {}
              }
            } catch (e) {}
            try {
              var all = root.querySelectorAll('*');
              for (var k = 0; k < all.length; k++) {
                if (all[k].shadowRoot) { walk(all[k].shadowRoot, ox, oy, depth + 1); }
              }
            } catch (e) {}
          }
          walk(document, 0, 0, 0);
          var vh = window.innerHeight, vw = window.innerWidth, best = null, area = 0;
          for (var i = 0; i < rects.length; i++) {
            var r = rects[i];
            if (r.y > vh - 40 || r.y + r.h < 40) { continue; }
            if (r.x > vw || r.x + r.w < 0) { continue; }
            var a = r.w * r.h;
            if (a > area) { area = a; best = r; }
          }
          if (!best) {
            return JSON.stringify({n: 0, vw: vw, vh: vh});
          }
          return JSON.stringify({n: rects.length, x: best.x, y: best.y, w: best.w, h: best.h,
                                 vw: vw, vh: vh});
        })()
    """.trimIndent()

    /**
     * A tap that finds nothing yet: start the largest video on the page so the page itself asks for
     * its media, and answer with what happened. Muted, because a blocked autoplay would otherwise
     * be refused outright.
     */
    val PLAY_JS: String = """
        (function(){
          var found = [];
          function walk(root, depth){
            if (!root || depth > 3) { return; }
            try {
              var vids = root.querySelectorAll('video');
              for (var i = 0; i < vids.length; i++) { found.push(vids[i]); }
            } catch (e) {}
            try {
              var ifr = root.querySelectorAll('iframe');
              for (var j = 0; j < ifr.length; j++) {
                try {
                  var doc = ifr[j].contentDocument;
                  if (doc) { walk(doc, depth + 1); }
                } catch (e) {}
              }
            } catch (e) {}
            try {
              var all = root.querySelectorAll('*');
              for (var k = 0; k < all.length; k++) {
                if (all[k].shadowRoot) { walk(all[k].shadowRoot, depth + 1); }
              }
            } catch (e) {}
          }
          walk(document, 0);
          if (found.length === 0) { return JSON.stringify({n: 0, played: false}); }
          found.sort(function(a, b){
            var A = a.getBoundingClientRect(), B = b.getBoundingClientRect();
            return (B.width * B.height) - (A.width * A.height);
          });
          var best = found[0];
          var played = false;
          try {
            best.muted = true;
            var p = best.play();
            if (p && p.catch) { p.catch(function(){}); }
            played = true;
          } catch (e) { played = false; }
          return JSON.stringify({n: found.length, played: played});
        })()
    """.trimIndent()

    /**
     * Wraps XMLHttpRequest and fetch at page start, so the responses the page itself receives are
     * read as they arrive. Facebook's own GraphQL answers carry the video address in plain text,
     * and they arrive while he scrolls, whether or not his carrier lets the video play.
     *
     * It writes into window.__fbv; the app reads that object, so no bridge into the page exists.
     */
    val HOOK_JS: String = """
        (function(){
          if (window.__fbv) { return 'already'; }
          var state = {count: 0, hits: 0, urls: [], statuses: [], shareAt: 0};
          window.__fbv = state;
          var keys = ["browser_native_sd_url","browser_native_hd_url","playable_url",
                      "playable_url_quality_hd","playable_url_sd","playable_url_dash",
                      "sd_src_no_ratelimit","hd_src_no_ratelimit","sd_src","hd_src",
                      "hls_playlist_url","video_hls_playlist_url","playlist_url","manifest_url"];
          function scan(text){
            if (!text || text.length < 40) { return; }
            state.count++;
            var found = [];
            for (var i = 0; i < keys.length; i++) {
              var re = new RegExp('"' + keys[i] + '"\\s*:\\s*"([^"]+)"', 'g');
              var m;
              while ((m = re.exec(text)) !== null) {
                var v = m[1]
                  .replace(/\\\//g, '/')
                  .replace(/\\u0025/g, '%')
                  .replace(/\\u003D/g, '=')
                  .replace(/\\u0026/g, '&')
                  .replace(/\\u003F/g, '?')
                  .replace(/&amp;amp;amp;/g, '&');
                if (v.indexOf('http') === 0 && found.indexOf(v) === -1) { found.push(v); }
              }
            }
            if (found.length > 0) {
              state.hits++;
              state.urls = found.concat(state.urls).slice(0, 6);
            }
          }
          // His share tap is the trigger: catch it here, so the app plays what he is looking at
          // without him choosing anything from a sheet. Matched by label and role, never by class.
          function looksLikeShare(el){
            for (var depth = 0; el && depth < 6; depth++, el = el.parentElement) {
              try {
                var label = el.getAttribute && (el.getAttribute('aria-label') || '');
                var role = el.getAttribute && (el.getAttribute('role') || '');
                var href = el.getAttribute && (el.getAttribute('href') || '');
                if (label && /share|مشاركة|إرسال/i.test(label)) { return true; }
                if (href && href.indexOf('/share/') >= 0) { return true; }
                if (role === 'button' && /share|مشاركة/i.test(el.textContent || '')) { return true; }
              } catch (e) {}
            }
            return false;
          }
          document.addEventListener('click', function(event){
            try {
              if (looksLikeShare(event.target)) { state.shareAt = Date.now(); }
            } catch (e) {}
          }, true);

          var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function(){
            try { this.__fbvUrl = arguments[1]; } catch (e) {}
            return XO.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function(){
            var self = this;
            this.addEventListener('load', function(){
              try {
                state.statuses = [self.status].concat(state.statuses).slice(0, 3);
                var type = self.responseType;
                if (type === '' || type === 'text') { scan(self.responseText); }
                else if (type === 'json' && self.response) { scan(JSON.stringify(self.response)); }
              } catch (e) {}
            });
            return XS.apply(this, arguments);
          };
          var originalFetch = window.fetch;
          if (originalFetch) {
            window.fetch = function(){
              return originalFetch.apply(this, arguments).then(function(response){
                try {
                  state.statuses = [response.status].concat(state.statuses).slice(0, 3);
                  response.clone().text().then(scan).catch(function(){});
                } catch (e) {}
                return response;
              });
            };
          }
          return 'hooked';
        })()
    """.trimIndent()

    /**
     * The link of the reel in front of him, from the page itself: its canonical address, its
     * og:url, or the share permalink the page carries.
     */
    val LINK_JS: String = """
        (function(){
          var url = '';
          try {
            var canonical = document.querySelector('link[rel="canonical"]');
            if (canonical && canonical.href) { url = canonical.href; }
          } catch (e) {}
          if (!url) {
            try {
              var og = document.querySelector('meta[property="og:url"]');
              if (og && og.content) { url = og.content; }
            } catch (e) {}
          }
          if (!url) {
            try {
              var share = document.querySelector('a[href*="/share/"], a[href*="/reel/"]');
              if (share && share.href) { url = share.href; }
            } catch (e) {}
          }
          if (!url) { url = window.location.href; }
          return url;
        })()
    """.trimIndent()

    /** What the hook has seen so far, for the bubble and for the diagnostics panel. */
    const val HOOK_STATE_JS = "JSON.stringify(window.__fbv || {})"

    /**
     * Ask the page for the video in front of him. It walks same-origin frames and shadow roots,
     * collects every <video>, picks the largest by area, and answers with what it saw, not only
     * with an address: a playing video whose source is a blob: has no address to hand over, and
     * saying so is the difference between a fixable report and "no video".
     */
    val PROBE_JS: String = """
        (function(){
          var found = [];
          var frames = 0;
          function walk(root, depth){
            if (!root || depth > 3) { return; }
            try {
              var vids = root.querySelectorAll('video');
              for (var i = 0; i < vids.length; i++) { found.push(vids[i]); }
            } catch (e) {}
            try {
              var ifr = root.querySelectorAll('iframe');
              for (var j = 0; j < ifr.length; j++) {
                try {
                  var doc = ifr[j].contentDocument;
                  if (doc) { frames++; walk(doc, depth + 1); }
                } catch (e) {}
              }
            } catch (e) {}
            try {
              var all = root.querySelectorAll('*');
              for (var k = 0; k < all.length; k++) {
                if (all[k].shadowRoot) { walk(all[k].shadowRoot, depth + 1); }
              }
            } catch (e) {}
          }
          walk(document, 0);
          if (found.length === 0) {
            return JSON.stringify({n: 0, frames: frames, src: '', kind: 'none'});
          }
          found.sort(function(a, b){
            var A = a.getBoundingClientRect(), B = b.getBoundingClientRect();
            return (B.width * B.height) - (A.width * A.height);
          });
          var best = found[0];
          var src = best.currentSrc || best.src || '';
          if (!src) {
            var s = best.querySelector('source');
            if (s) { src = s.src || ''; }
          }
          var kind = src.indexOf('blob:') === 0 ? 'blob' : (src.indexOf('http') === 0 ? 'http' : 'other');
          var r = best.getBoundingClientRect();
          return JSON.stringify({n: found.length, frames: frames, src: src, kind: kind,
                                 w: Math.round(r.width), h: Math.round(r.height)});
        })()
    """.trimIndent()

    /** evaluateJavascript hands back a JSON string, quotes and escapes included. */
    fun unquote(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.length < 2 || !text.startsWith("\"") || !text.endsWith("\"")) return text
        val inner = text.substring(1, text.length - 1)
        val out = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                when (val n = inner[i + 1]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'r' -> out.append('\r')
                    'u' -> {
                        if (i + 5 < inner.length) {
                            val hex = inner.substring(i + 2, i + 6)
                            hex.toIntOrNull(16)?.let { out.append(it.toChar()) }
                            i += 4
                        }
                    }
                    else -> out.append(n)
                }
                i += 2
            } else {
                out.append(c)
                i += 1
            }
        }
        return out.toString()
    }

    /**
     * The keys a Facebook page carries its stream under, in the order the reference app tries
     * them, and the same unescaping it applies to each value.
     */
    private val STREAM_KEYS = listOf(
        "browser_native_sd_url", "browser_native_hd_url", "playable_url",
        "playable_url_quality_hd", "playable_url_sd", "playable_url_dash",
        "sd_src_no_ratelimit", "hd_src_no_ratelimit", "sd_src", "hd_src",
        "hls_playlist_url", "video_hls_playlist_url", "playlist_url", "manifest_url"
    )

    fun unescape(value: String): String = value
        .replace("\\/", "/")
        .replace("\\u0025", "%")
        .replace("\\u003D", "=")
        .replace("\\u0026", "&")
        .replace("\\u003F", "?")
        .replace("&amp;amp;amp;", "&")

    /** Every stream address the page carries, in the contract's order, without duplicates. */
    fun parseStreams(html: String): List<String> {
        val text = unescape(html)
        val found = LinkedHashSet<String>()
        for (key in STREAM_KEYS) {
            val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]+)\"")
            for (match in pattern.findAll(text)) {
                val value = unescape(match.groupValues[1])
                if (value.startsWith("http")) found.add(value)
            }
        }
        if (found.isEmpty()) {
            for (match in Regex("https?://[^\"'\\\\\\s<>]+").findAll(text)) {
                val value = unescape(match.value)
                if (value.contains(".mp4") || value.contains(".m3u8") || value.contains(".mpd") ||
                    value.contains("fbcdn.net/o1/v/") || value.contains("fbsbx.com/o1/v/")
                ) {
                    found.add(value)
                }
            }
        }
        return found.toList()
    }

    /** A reel, by the shapes its address takes. */
    fun isReel(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/reel/") || lower.contains("/share/r/") || lower.contains("fb.watch/r")
    }

    /** The player page Facebook serves for one video, with no chrome around it. */
    fun embedUrl(url: String): String =
        "https://www.facebook.com/plugins/video.php?href=" + java.net.URLEncoder.encode(url, "UTF-8") +
            "&show_text=false&autoplay=1&mute=1"

    /**
     * The carrier-friendly twin of an fbcdn stream: the host's leading "video" becomes
     * "z-m-video", the path and the query untouched. That host is the one bundled into Facebook
     * bundles on some carriers, so it can be the one that is not charged. It only saves data where
     * the carrier bundles Facebook; elsewhere it costs the same as any other stream.
     *
     * Returns null when the URL is not an fbcdn video host, so the caller keeps the original.
     */
    fun dataSaving(url: String): String? {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd)
        if (!scheme.equals("https", ignoreCase = true) && !scheme.equals("http", ignoreCase = true)) {
            return null
        }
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

    /**
     * The addresses the page itself asked for, remembered as they pass through the WebView.
     *
     * This is the first source, not the last: it works whichever frame the video lives in, and it
     * is how a page that plays through a blob: still exposes the real address. Nothing here adds a
     * request of ours; these are the page's own requests, observed.
     */
    object MediaTap {

        private const val MAX = 12
        private const val WINDOW_MS = 180_000L

        private data class Entry(val url: String, val at: Long)

        private val entries = ArrayDeque<Entry>()

        @Synchronized
        fun record(url: String) {
            val now = System.currentTimeMillis()
            while (entries.isNotEmpty() && now - entries.first().at > WINDOW_MS) {
                entries.removeFirst()
            }
            entries.addLast(Entry(url, now))
            while (entries.size > MAX) {
                entries.removeFirst()
            }
        }

        /** The address most worth handing to the player, or null when nothing was seen. */
        @Synchronized
        fun best(): String? {
            val now = System.currentTimeMillis()
            val live = entries.filter { now - it.at <= WINDOW_MS }
            if (live.isEmpty()) return null
            val whole = live.filter {
                it.url.contains(".mp4", ignoreCase = true) &&
                    !it.url.contains("bytestart=", ignoreCase = true)
            }
            return (whole.lastOrNull() ?: live.last()).url
        }

        @Synchronized
        fun clear() {
            entries.clear()
        }
    }

    /**
     * The carrier-friendly twin of a photo: scontent-* becomes z-m-scontent-*, path and query
     * untouched. Null when the URL is not one of those photo hosts.
     */
    fun dataSavingPhoto(url: String): String? {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd)
        if (!scheme.equals("https", ignoreCase = true) && !scheme.equals("http", ignoreCase = true)) {
            return null
        }
        val afterScheme = trimmed.substring(schemeEnd + 3)
        val pathStart = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = if (pathStart >= 0) afterScheme.substring(0, pathStart) else afterScheme
        val rest = if (pathStart >= 0) afterScheme.substring(pathStart) else ""
        if (authority.contains('@') || authority.contains(':')) return null
        val host = authority.lowercase()
        if (!host.endsWith("fbcdn.net")) return null
        if (!host.startsWith("scontent")) return null
        val tail = host.substring("scontent".length)
        if (tail.isNotEmpty() && tail[0] != '.' && tail[0] != '-') return null
        return "$scheme://z-m-scontent$tail$rest"
    }

    /**
     * A stream the page itself asked for: an fbcdn or fbsbx video host, any path under /v/. The
     * player only takes what it can play, so an .mp4 is preferred, but a candidate is remembered
     * either way.
     */
    fun isStreamCandidate(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val host = trimmed.substringAfter("://", "").substringBefore('/').lowercase()
        if (!host.endsWith("fbcdn.net") && !host.endsWith("fbsbx.com")) return false
        if (!host.startsWith("video") && !host.startsWith("z-m-video")) return false
        val path = trimmed.substringAfter("://", "").substringAfter('/', "")
        return path.startsWith("v/") || path.contains("/v/") || path.contains(".mp4", ignoreCase = true)
    }

    /** True when this is the better of two candidates: an mp4 beats anything else. */
    fun isBetterStream(candidate: String, current: String?): Boolean {
        if (current == null) return true
        val candidateMp4 = candidate.contains(".mp4", ignoreCase = true)
        val currentMp4 = current.contains(".mp4", ignoreCase = true)
        return candidateMp4 && !currentMp4
    }

    /** True for a photo on one of the scontent hosts: the shape the swap can help with. */
    fun isPhotoCandidate(url: String): Boolean {
        val host = url.trim().substringAfter("://", "").substringBefore('/').lowercase()
        if (!host.endsWith("fbcdn.net")) return false
        return host.startsWith("scontent")
    }

    /** True for the addresses this app is for: Facebook pages and the streams they serve. */
    fun isFacebook(url: String): Boolean {
        val host = url.trim().substringAfter("://", "").substringBefore('/').lowercase()
        if (host.isEmpty()) return false
        return host.endsWith("facebook.com") || host.endsWith("fb.com") ||
            host.endsWith("fb.watch") || host.endsWith("fbcdn.net") || host.endsWith("fbsbx.com")
    }

    /** A title for the list: the page's own title, trimmed, or the host. */
    fun titleOf(pageTitle: String?, url: String): String {
        val title = pageTitle?.trim().orEmpty()
        if (title.isNotEmpty()) return title.take(90)
        return url.substringAfter("://", url).substringBefore('?').take(90)
    }
}

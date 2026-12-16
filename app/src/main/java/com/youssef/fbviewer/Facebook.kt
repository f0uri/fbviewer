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
     * A plain mobile Chrome user agent, without the "; wv" marker WebView puts in. Facebook serves
     * its normal mobile pages to this, which is all we need: a browser page, not a scraper.
     */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    /**
     * Ask the page for the video in front of him: the largest one on screen, by its current source.
     * One DOM read, no network request, no credentials of ours.
     */
    val PROBE_JS: String = """
        (function(){
          var vs = Array.prototype.slice.call(document.querySelectorAll('video'));
          if (vs.length === 0) { return ''; }
          vs.sort(function(a, b){
            var A = a.getBoundingClientRect(), B = b.getBoundingClientRect();
            return (B.width * B.height) - (A.width * A.height);
          });
          var v = vs[0];
          var src = v.currentSrc || v.src || '';
          if (!src) { var s = v.querySelector('source'); if (s) { src = s.src || ''; } }
          return src || '';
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
     * The stream the page itself asked for, remembered as it passes by. When Facebook's own player
     * uses a blob: source (Media Source Extensions), the element has no playable address of its own,
     * and this is the only honest way to reach the same file: we read the address the page already
     * requested, we never add a request of our own.
     */
    object StreamTap {
        @Volatile
        var last: String? = null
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

    /** True for a plain mp4 stream on an fbcdn video host: the shape our player can take. */
    fun isStreamCandidate(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val host = trimmed.substringAfter("://", "").substringBefore('/').lowercase()
        if (!host.endsWith("fbcdn.net")) return false
        if (!host.startsWith("video") && !host.startsWith("z-m-video")) return false
        val path = trimmed.substringAfter("://", "").substringAfter('/', "").substringBefore('?')
        return path.endsWith(".mp4", ignoreCase = true)
    }

    /** The addresses we try, in order, when a page comes back empty. */
    val FALLBACK_URLS = listOf("https://m.facebook.com/", "https://www.facebook.com/")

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

package com.youssef.fbviewer

import android.webkit.WebResourceResponse
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Photos, on the host family that carriers bundle when they bundle Facebook.
 *
 * The swap mirrors the video one: scontent-* becomes z-m-scontent-*. It is tried, never assumed:
 * the image is fetched from the swapped host first, and the moment that fails the WebView is left
 * to load the ordinary URL, so a photo never breaks because of the swap. A host that fails a few
 * times is dropped for the session, so a carrier that does not allow it costs a handful of
 * attempts instead of every image.
 *
 * No cookie of his goes on these requests.
 */
object Photos {

    private const val GIVE_UP_AFTER = 3

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val failures = ConcurrentHashMap<String, Int>()

    /** The swapped image, or null when the caller should just load the original URL. */
    fun intercept(url: String): WebResourceResponse? {
        val swapped = Facebook.dataSavingPhoto(url) ?: return null
        val host = hostOf(swapped)
        if ((failures[host] ?: 0) >= GIVE_UP_AFTER) return null
        return try {
            val request = Request.Builder()
                .url(swapped)
                .header("User-Agent", Facebook.USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) {
                    note(host)
                    return null
                }
                val type = body.contentType()?.toString() ?: "image/jpeg"
                WebResourceResponse(type, null, ByteArrayInputStream(body.bytes()))
            }
        } catch (error: Exception) {
            note(host)
            null
        }
    }

    private fun note(host: String) {
        failures[host] = (failures[host] ?: 0) + 1
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", "").substringBefore('/').lowercase()
}

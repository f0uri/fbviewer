package com.youssef.fbviewer

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One video that went through our player. */
@Serializable
data class Watched(
    val url: String,
    val title: String,
    val at: Long
)

/** The "آخر ما شفت" list: what he played, newest first, kept on the device only. */
object Recent {

    private const val PREFS = "recent"
    private const val KEY = "items"
    private const val MAX = 80
    private val json = Json { ignoreUnknownKeys = true }

    fun all(context: Context): List<Watched> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return runCatching { json.decodeFromString<List<Watched>>(raw) }.getOrDefault(emptyList())
    }

    fun add(context: Context, item: Watched) {
        val kept = all(context).filterNot { it.url == item.url }
        val next = (listOf(item) + kept).take(MAX)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, json.encodeToString(ListSerializer(Watched.serializer()), next))
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}

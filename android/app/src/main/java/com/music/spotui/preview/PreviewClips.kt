/*
 * Spotishit - an open music player framework.
 * Copyright (C) 2026 Spotishit contributors. Portions are derived from the
 * upstream projects listed in NOTICE.md, whose authors retain their copyright.
 *
 * This file is part of Spotishit and is distributed under the terms of the
 * GNU Affero General Public License version 3. See LICENSE and NOTICE.md in
 * the project root. Spotishit is not affiliated with, endorsed by, or
 * sponsored by any music streaming service.
 */
package com.music.spotui.preview

import android.content.Context
import android.net.Uri
import android.util.Log
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.net.SharedHttp
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Finds the 30-second preview clip of a song in public music catalogues: Apple's iTunes Search
 * API first, then Deezer's public search. Both answer without an account. Spotishit plays the
 * clip's address directly; only the song's title and artist are sent, never anything about the
 * listener.
 *
 * Results are kept in `files/preview-clips.json`: iTunes clips for 7 days, Deezer clips for 2
 * hours (their addresses carry an expiry), and songs without a clip for 1 day.
 */
object PreviewClips {
    private const val TAG = "SpotishitPreview"
    private const val FILE = "preview-clips.json"
    private const val MAX_ENTRIES = 600
    private const val ITUNES_KEEP_MS = 7L * 24 * 60 * 60 * 1000
    private const val DEEZER_KEEP_MS = 2L * 60 * 60 * 1000
    private const val MISS_KEEP_MS = 24L * 60 * 60 * 1000

    /** A clip: its address and the catalogue it came from. */
    data class Clip(val url: String, val source: String)

    private data class Entry(val url: String, val source: String, val savedAt: Long)

    private val client by lazy {
        SharedHttp.base.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val memory = ConcurrentHashMap<String, Entry>()

    @Volatile
    private var loaded = false

    /** The preview clip of [song], or null when neither catalogue has one. */
    suspend fun find(context: Context, song: SongsModel): Clip? = withContext(Dispatchers.IO) {
        load(context)
        val key = keyOf(song)
        val now = System.currentTimeMillis()
        memory[key]?.let { entry ->
            val keep = when (entry.source) {
                "" -> MISS_KEEP_MS
                "Deezer" -> DEEZER_KEEP_MS
                else -> ITUNES_KEEP_MS
            }
            if (now - entry.savedAt < keep) return@withContext entry.takeIf { it.url.isNotEmpty() }?.let { Clip(it.url, it.source) }
        }
        val found = runCatching { iTunes(song) }.onFailure { Log.d(TAG, "iTunes search failed: ${it.message}") }.getOrNull()
            ?: runCatching { deezer(song) }.onFailure { Log.d(TAG, "Deezer search failed: ${it.message}") }.getOrNull()
        memory[key] = Entry(found?.url.orEmpty(), found?.source.orEmpty(), now)
        save(context)
        found
    }

    private fun iTunes(song: SongsModel): Clip? {
        val country = Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"
        val url = Uri.parse("https://itunes.apple.com/search").buildUpon()
            .appendQueryParameter("term", "${PreviewMatch.leadArtist(song.singer)} ${PreviewMatch.core(song.title)}")
            .appendQueryParameter("media", "music")
            .appendQueryParameter("entity", "song")
            .appendQueryParameter("limit", "15")
            .appendQueryParameter("country", country)
            .build().toString()
        val json = get(url) ?: return null
        val results = json.optJSONArray("results") ?: return null
        val candidates = (0 until results.length()).mapNotNull { i ->
            val item = results.optJSONObject(i) ?: return@mapNotNull null
            PreviewMatch.Candidate(
                title = item.optString("trackName"),
                artist = item.optString("artistName"),
                durationMs = item.optLong("trackTimeMillis"),
                url = item.optString("previewUrl").takeIf { it.startsWith("https://") }.orEmpty(),
            )
        }
        return PreviewMatch.best(candidates, song.title, song.singer, song.durationMs.toLong())?.let { Clip(it.url, "iTunes") }
    }

    private fun deezer(song: SongsModel): Clip? {
        val query = "artist:\"${PreviewMatch.leadArtist(song.singer)}\" track:\"${PreviewMatch.core(song.title)}\""
        val url = Uri.parse("https://api.deezer.com/search").buildUpon()
            .appendQueryParameter("q", query)
            .appendQueryParameter("limit", "15")
            .build().toString()
        val json = get(url) ?: return null
        val data = json.optJSONArray("data") ?: return null
        val candidates = (0 until data.length()).mapNotNull { i ->
            val item = data.optJSONObject(i) ?: return@mapNotNull null
            PreviewMatch.Candidate(
                title = item.optString("title"),
                artist = item.optJSONObject("artist")?.optString("name").orEmpty(),
                durationMs = item.optLong("duration") * 1000L,
                url = item.optString("preview").takeIf { it.startsWith("https://") }.orEmpty(),
            )
        }
        return PreviewMatch.best(candidates, song.title, song.singer, song.durationMs.toLong())?.let { Clip(it.url, "Deezer") }
    }

    private fun get(url: String): JSONObject? {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val text = response.body.string()
            return runCatching { JSONObject(text) }.getOrNull()
        }
    }

    private fun keyOf(song: SongsModel): String =
        song.spotifyTrackId.ifBlank { PreviewMatch.words(song.singer + " " + song.title) }

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.filesDir, FILE)
        if (!file.isFile) return
        runCatching {
            val root = JSONObject(file.readText())
            for (key in root.keys()) {
                val item = root.optJSONObject(key) ?: continue
                memory[key] = Entry(item.optString("u"), item.optString("s"), item.optLong("t"))
            }
        }
    }

    @Synchronized
    private fun save(context: Context) {
        runCatching {
            val newest = memory.entries.sortedByDescending { it.value.savedAt }.take(MAX_ENTRIES)
            val root = JSONObject()
            newest.forEach { (key, entry) -> root.put(key, JSONObject().put("u", entry.url).put("s", entry.source).put("t", entry.savedAt)) }
            val file = File(context.filesDir, FILE)
            val temp = File(context.filesDir, "$FILE.tmp")
            temp.writeText(root.toString())
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }
}

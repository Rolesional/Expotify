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

package com.music.spotui.lossless

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.music.spotui.cache.PlaybackCache
import com.music.spotui.di.SongPlayer
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Checks whether the lossless file that is playing holds lossless audio (see [SpectrumCheck] and
 * [LosslessVerdict]). It understands FLAC files and ALAC in an MP4 container. Some sources offer
 * files that were decoded from MP3 or AAC, or
 * "hi-res" files resampled from CD-quality audio; the format alone cannot show this, the audio can.
 *
 * About six seconds after a lossless track starts on the active player, the check reads the file's
 * bytes without any network request: for streams, the part of the file that the playback cache
 * already holds under the item's cache key; for files on the phone, a stretch from the first
 * quarter of the file (or from the start for ALAC). It decodes up to 40 seconds of audio on a
 * background thread (well under a second on current phones), stores the result by cache key or
 * file, and publishes it as [current] for Now Playing and Stats for nerds. Results are kept in
 * `files/lossless-checks.json`, so a file is checked once.
 */
object LosslessCheck {
    private const val TAG = "SpotishitLossless"
    private const val FIRST_CHECK_MS = 6_000L
    private const val RETRY_MS = 5_000L
    private const val MAX_ATTEMPTS = 10
    private const val SKIP_SECONDS = 5.0
    private const val MEASURE_SECONDS = 40.0
    private const val MAX_READ_BYTES = 40 * 1024 * 1024
    private const val MAX_STORED = 400
    private const val STORE_FILE = "lossless-checks.json"

    /** A stored result with the source that served the file. */
    class Entry(val verdict: LosslessVerdict, val source: String)

    /** The result for the item that is playing, or null while it is unchecked or not FLAC. */
    val current = mutableStateOf<LosslessVerdict?>(null)

    /** True while the playing item is being checked. */
    val checking = mutableStateOf(false)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "lossless-check").apply { isDaemon = true }
    }
    private val results = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > MAX_STORED
    }
    @Volatile private var appContext: Context? = null
    @Volatile private var loaded = false
    private var currentKey: String? = null
    private var inFlight: String? = null
    // One pending check per player: background and standby players must not cancel the check of
    // the active player. Weak keys, so a released player does not keep its entry.
    private val pending = java.util.WeakHashMap<ExoPlayer, Runnable>()

    /** Starts watching [player]; called for every player the app builds. */
    fun attach(context: Context, player: ExoPlayer) {
        appContext = context.applicationContext
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (player === SongPlayer.activeExoPlayer()) clearCurrent()
                schedule(player, FIRST_CHECK_MS, 0)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) schedule(player, FIRST_CHECK_MS, 0)
            }
        })
    }

    /** Stored results for [source], as counts by kind. */
    fun tally(source: String): Map<LosslessVerdict.Kind, Int> {
        if (source.isBlank()) return emptyMap()
        val counts = HashMap<LosslessVerdict.Kind, Int>()
        synchronized(results) {
            for (entry in results.values) if (entry.source == source) counts.merge(entry.verdict.kind, 1, Int::plus)
        }
        return counts
    }

    private fun clearCurrent() {
        currentKey = null
        current.value = null
        checking.value = false
    }

    private fun schedule(player: ExoPlayer, delayMs: Long, attempt: Int) {
        pending.remove(player)?.let(main::removeCallbacks)
        val task = Runnable {
            pending.remove(player)
            consider(player, attempt)
        }
        pending[player] = task
        main.postDelayed(task, delayMs)
    }

    @OptIn(UnstableApi::class)
    private fun consider(player: ExoPlayer, attempt: Int) {
        val context = appContext ?: return
        if (player !== SongPlayer.activeExoPlayer() || SongPlayer.webPlaybackActive()) return
        val item = player.currentMediaItem
        val config = item?.localConfiguration
        val format = player.audioFormat
        val mime = format?.sampleMimeType
        val supported = mime == MimeTypes.AUDIO_FLAC ||
            mime == MimeTypes.AUDIO_ALAC ||
            (format != null && format.codecs.equals("alac", ignoreCase = true))
        if (config == null || format == null || !supported) {
            clearCurrent()
            return
        }
        val cacheKey = config.customCacheKey
        val uri = config.uri
        val local = uri.scheme == null || uri.scheme == "file" || uri.scheme == "content"
        if (cacheKey == null && !local) {
            // A stream outside the playback cache: checking it would mean downloading it again.
            clearCurrent()
            return
        }
        val key = cacheKey ?: "file:$uri"
        currentKey = key
        // Now Playing shows "Checking" from here until the result arrives.
        if (current.value == null) checking.value = true
        ensureLoaded(context)
        synchronized(results) { results[key] }?.let {
            current.value = it.verdict
            checking.value = false
            return
        }
        if (inFlight == key) return
        inFlight = key
        checking.value = true
        val source = SongPlayer.currentSource
        val title = player.mediaMetadata.title?.toString().orEmpty()
        worker.execute {
            val outcome = runCatching {
                if (cacheKey != null) checkCached(context, cacheKey) else checkLocal(context, uri)
            }.onFailure { Log.w(TAG, "check failed for '$title': ${it.message}") }.getOrNull()
            main.post {
                inFlight = null
                when {
                    outcome == null -> if (currentKey == key) checking.value = false
                    outcome.retry && attempt + 1 < MAX_ATTEMPTS && currentKey == key ->
                        schedule(player, RETRY_MS, attempt + 1)
                    else -> {
                        val result = outcome.result
                        if (result != null) {
                            val verdict = result.verdict
                            if (verdict.kind != LosslessVerdict.Kind.TOO_QUIET || !outcome.retry) {
                                remember(context, key, Entry(verdict, source))
                            }
                            Log.i(
                                TAG,
                                "'$title' from ${source.ifBlank { "?" }}: ${verdict.kind} cutoff=${verdict.cutoffHz} " +
                                    "top=${verdict.topHz} bits=${verdict.usedBits}/${result.report?.bitsPerSample} " +
                                    "(${outcome.bytes / 1024} KB, ${outcome.ms} ms)",
                            )
                            if (currentKey == key) {
                                current.value = verdict
                                checking.value = false
                            }
                        } else if (currentKey == key) {
                            checking.value = false
                        }
                    }
                }
            }
        }
    }

    /** What one check found; [retry] asks for another try once more of the stream is cached. */
    internal class Outcome(val result: LosslessAnalysis.Result?, val retry: Boolean, val bytes: Int, val ms: Long)

    @OptIn(UnstableApi::class)
    private fun checkCached(context: Context, key: String): Outcome =
        checkCache(PlaybackCache.cache(context), key, SKIP_SECONDS)

    /** Reads the cached beginning of the stream stored under [key] in [cache] and checks it. */
    @OptIn(UnstableApi::class)
    internal fun checkCache(cache: androidx.media3.datasource.cache.Cache, key: String, skipSeconds: Double): Outcome {
        val cached = cache.getCachedLength(key, 0L, Long.MAX_VALUE)
        if (cached <= 0L) return Outcome(null, retry = true, bytes = 0, ms = 0)
        val total = runCatching {
            androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(key))
        }.getOrDefault(-1L)
        val headerLength = minOf(cached, 64 * 1024L).toInt()
        val header = readSpans(cache, key, headerLength) ?: return Outcome(null, retry = true, bytes = 0, ms = 0)
        val flacInfo = FlacReader.streamInfo(header, header.size)
        val alacInfo = if (flacInfo == null) AlacReader.streamInfo(header, header.size) else null
        val info = flacInfo ?: alacInfo
        val wanted = wantedBytes(info, skipSeconds + MEASURE_SECONDS, if (alacInfo != null) 1.0 else 0.8)
        val length = minOf(cached, wanted.toLong()).toInt()
        val bytes = if (length <= header.size) header else readSpans(cache, key, length) ?: return Outcome(null, true, 0, 0)
        val started = System.nanoTime()
        val result = if (alacInfo != null && flacInfo == null) {
            LosslessAnalysis.analyseAlac(bytes, 0, bytes.size, skipSeconds, MEASURE_SECONDS, alacInfo)
        } else {
            LosslessAnalysis.analyse(bytes, bytes.size, skipSeconds, MEASURE_SECONDS, flacInfo)
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        // More of the file may arrive while it plays: try again when the cached part was too short.
        val stillLoading = total <= 0L || cached < total
        val tooShort = cached < wanted && stillLoading &&
            (result.verdict.kind == LosslessVerdict.Kind.TOO_QUIET || result.verdict.kind == LosslessVerdict.Kind.UNREADABLE)
        return Outcome(result, retry = tooShort, bytes = bytes.size, ms = ms)
    }

    /** Reads the first [length] bytes of [key] from the cache, or null when they are not all cached. */
    @OptIn(UnstableApi::class)
    internal fun readSpans(cache: androidx.media3.datasource.cache.Cache, key: String, length: Int): ByteArray? {
        val out = ByteArray(length)
        var filled = 0
        for (span in cache.getCachedSpans(key)) {
            if (filled >= length) break
            if (!span.isCached || span.position > filled) break
            val file = span.file ?: break
            val skip = filled - span.position
            if (skip >= span.length) continue
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(skip)
                val take = minOf((span.length - skip).toInt(), length - filled)
                raf.readFully(out, filled, take)
                filled += take
            }
        }
        return if (filled >= length) out else null
    }

    /**
     * Checks a saved lossless file at [path] (a file path or a `content://` address) and returns
     * the verdict, or null when the file cannot be read. Used for downloads; reads only the file.
     */
    fun checkSavedFile(context: Context, path: String): LosslessVerdict? = runCatching {
        val uri = if (path.startsWith("content://")) Uri.parse(path) else Uri.fromFile(File(path))
        checkLocal(context, uri).result?.verdict
    }.onFailure { Log.w(TAG, "saved file check failed: ${it.javaClass.simpleName}") }.getOrNull()

    /** Reads a stretch of a file on the phone and checks it: from the start for ALAC, from a quarter of the way in for FLAC. */
    private fun checkLocal(context: Context, uri: Uri): Outcome {
        val started = System.nanoTime()
        val descriptor = if (uri.scheme == "content") {
            context.contentResolver.openFileDescriptor(uri, "r") ?: return Outcome(null, false, 0, 0)
        } else {
            android.os.ParcelFileDescriptor.open(File(uri.path ?: return Outcome(null, false, 0, 0)), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        }
        descriptor.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { input ->
                val channel = input.channel
                val size = channel.size()
                val header = ByteArray(minOf(size, 64 * 1024L).toInt())
                channel.position(0)
                readFully(channel, header)
                val flacInfo = FlacReader.streamInfo(header, header.size)
                val alacInfo = if (flacInfo == null) AlacReader.streamInfo(header, header.size) else null
                if (alacInfo != null) {
                    // ALAC lives in MP4 fragments, so the stretch is read from the start after a short intro.
                    val wanted = wantedBytes(alacInfo, MEASURE_SECONDS + SKIP_SECONDS, 1.0).toLong()
                    val length = minOf(size, wanted).toInt()
                    val bytes = ByteArray(length)
                    channel.position(0)
                    readFully(channel, bytes)
                    val result = LosslessAnalysis.analyseAlac(bytes, 0, bytes.size, SKIP_SECONDS, MEASURE_SECONDS, alacInfo)
                    return Outcome(result, retry = false, bytes = length, ms = (System.nanoTime() - started) / 1_000_000)
                } else {
                    val wanted = wantedBytes(flacInfo, MEASURE_SECONDS).toLong()
                    val from = if (size > wanted * 2) size / 4 else 0L
                    val length = minOf(size - from, wanted).toInt()
                    val bytes = ByteArray(length)
                    channel.position(from)
                    readFully(channel, bytes)
                    val result = LosslessAnalysis.analyse(bytes, bytes.size, 0.0, MEASURE_SECONDS, flacInfo)
                    return Outcome(result, retry = false, bytes = length, ms = (System.nanoTime() - started) / 1_000_000)
                }
            }
        }
    }

    private fun readFully(channel: java.nio.channels.FileChannel, into: ByteArray) {
        val buffer = java.nio.ByteBuffer.wrap(into)
        while (buffer.hasRemaining()) if (channel.read(buffer) < 0) break
    }

    /**
     * Bytes that hold about [seconds] of the stream. [ratio] is the share of PCM size the codec
     * keeps: FLAC usually keeps 50 to 70 %, ALAC a little more of the PCM size.
     */
    private fun wantedBytes(info: FlacReader.StreamInfo?, seconds: Double, ratio: Double = 0.8): Int {
        val rate = info?.sampleRate?.takeIf { it > 0 } ?: 48_000
        val channels = info?.channels?.takeIf { it > 0 } ?: 2
        val bits = info?.bitsPerSample?.takeIf { it > 0 } ?: 24
        val pcmPerSecond = rate.toLong() * channels * bits / 8
        return (pcmPerSecond * ratio * seconds).toLong().coerceIn(2L * 1024 * 1024, MAX_READ_BYTES.toLong()).toInt()
    }

    private fun remember(context: Context, key: String, entry: Entry) {
        synchronized(results) { results[key] = entry }
        val snapshot = synchronized(results) { results.toList() }
        worker.execute { runCatching { save(context, snapshot) } }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.filesDir, STORE_FILE)
        if (!file.isFile) return
        runCatching {
            val root = JSONObject(file.readText())
            val items = root.optJSONObject("items") ?: return
            synchronized(results) {
                for (key in items.keys()) {
                    val o = items.optJSONObject(key) ?: continue
                    val kind = runCatching { LosslessVerdict.Kind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
                    results[key] = Entry(
                        LosslessVerdict(
                            kind = kind,
                            label = o.optString("label"),
                            detail = o.optString("detail"),
                            cutoffHz = o.optInt("cutoff", 0).takeIf { it > 0 },
                            topHz = o.optInt("top", 0),
                            usedBits = o.optInt("bits", 0),
                        ),
                        o.optString("source"),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "stored results could not be read: ${it.message}") }
    }

    private fun save(context: Context, entries: List<Pair<String, Entry>>) {
        val items = JSONObject()
        for ((key, entry) in entries) {
            val v = entry.verdict
            items.put(
                key,
                JSONObject()
                    .put("kind", v.kind.name)
                    .put("label", v.label)
                    .put("detail", v.detail)
                    .put("cutoff", v.cutoffHz ?: 0)
                    .put("top", v.topHz)
                    .put("bits", v.usedBits)
                    .put("source", entry.source),
            )
        }
        val file = File(context.filesDir, STORE_FILE)
        val temp = File(context.filesDir, "$STORE_FILE.tmp")
        temp.writeText(JSONObject().put("version", 1).put("items", items).toString())
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }
}

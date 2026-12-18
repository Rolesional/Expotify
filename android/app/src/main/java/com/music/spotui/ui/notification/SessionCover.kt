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

package com.music.spotui.ui.notification

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.music.spotui.lyrics.SpicyArt
import com.music.spotui.stream.NowArtwork
import com.music.spotui.stream.PlaybackArtwork
import com.music.spotui.update.NetworkNotice
import java.util.concurrent.TimeUnit

/**
 * Loads the cover of a track for the media session, the lock screen and the home screen
 * widgets. Copies already on the device are used first: the pinned artwork store, the image
 * cache entries of the same album image in any size, and the lyrics screen's cover. Only when
 * none exists is the image downloaded, with a socket timeout long enough for slow mobile
 * networks.
 */
object SessionCover {
    private const val TAG = "SessionCover"

    /** Socket timeout for a cover download. */
    private const val SOCKET_TIMEOUT_MS = 15_000

    /** Longest wait for a cover that is read from a cache. */
    private const val CACHE_WAIT_S = 3L

    /** Longest wait for a cover that is downloaded. */
    private const val NETWORK_WAIT_S = 20L

    /**
     * The cover at [uri] as a bitmap no larger than [px] on its longest edge, or null when no
     * copy exists and [allowNetwork] is false, the connection is not usable or the download
     * failed. Blocks, so it runs on a worker thread.
     */
    fun load(context: Context, manager: RequestManager, uri: String, px: Int, allowNetwork: Boolean = true): Bitmap? {
        // A paused request manager holds every load below until it is resumed, which used to
        // happen only when the app was opened. The cover is shown on the lock screen while the
        // app is closed, so a paused manager is resumed first.
        if (manager.isPaused) {
            Log.i(TAG, "image requests were paused; resuming them for the session cover")
            manager.resumeRequests()
        }
        PlaybackArtwork.existingArtwork(uri)?.let { file ->
            decode(manager, file, cacheOnly = false, px)?.let { return it }
        }
        for (candidate in NowArtwork.cacheUrls(uri)) {
            val source = PlaybackArtwork.cachedSource(context, candidate)
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val cached = source ?: SpicyArt.cachedCover(context, candidate)
            if (cached != null) {
                decode(manager, cached, cacheOnly = false, px)?.let { return it }
            }
            decode(manager, candidate, cacheOnly = true, px)?.let { return it }
        }
        if (!allowNetwork || NetworkNotice.isUnvalidatedOrOffline(context)) return null
        return decode(manager, uri, cacheOnly = false, px)
    }

    private fun decode(manager: RequestManager, model: Any, cacheOnly: Boolean, px: Int): Bitmap? {
        // A software bitmap: a hardware one would need the graphics renderer for its upload and
        // for the copy below, which starts a GPU context in a process whose screen is hidden.
        // The caller keeps its own copy, so the decoded image is not added to the memory cache,
        // where each 720 px cover held 2 MB that no screen showed.
        val target = manager.asBitmap()
            .load(model)
            .disallowHardwareConfig()
            .skipMemoryCache(true)
            .diskCacheStrategy(if (model is ByteArray) DiskCacheStrategy.NONE else DiskCacheStrategy.ALL)
            .onlyRetrieveFromCache(cacheOnly)
            .timeout(SOCKET_TIMEOUT_MS)
            .submit(px, px)
        return try {
            val bitmap = target.get(if (cacheOnly) CACHE_WAIT_S else NETWORK_WAIT_S, TimeUnit.SECONDS)
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } catch (interrupted: InterruptedException) {
            throw interrupted
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { manager.clear(target) }
        }
    }
}

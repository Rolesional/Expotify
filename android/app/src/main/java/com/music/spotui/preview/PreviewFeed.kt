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

import android.util.Log
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SongsModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The songs of the preview reel: recommendations from the catalogue seeded by the song that is
 * playing and a few of the listener's Liked Songs. Songs already in Liked Songs are left out, so
 * the reel shows music the listener has not saved yet, and the same artist does not appear twice
 * in a row.
 */
object PreviewFeed {
    private const val TAG = "SpotishitPreview"
    private const val LIKED_SEEDS = 4
    private const val MAX_SONGS = 80

    /** Builds the reel's songs. [playingTrackId] is the Spotify id of the song that is playing, if any. */
    suspend fun build(api: Api, playingTrackId: String?, exclude: Set<String> = emptySet()): List<SongsModel> = coroutineScope {
        val liked = withTimeoutOrNull(15_000L) {
            api.getLikedSongs().first { it !is Response.Loading<*> }
        }
        val likedSongs = (liked as? Response.Success<List<SongsModel>>)?.data.orEmpty()
        val likedIds = likedSongs.mapNotNull { it.spotifyTrackId.takeIf { id -> id.isNotBlank() } }.toHashSet()
        // Recent likes say most about the listener's taste now; a few older ones add variety.
        val recent = likedSongs.take(40).shuffled().take(LIKED_SEEDS - 1)
        val older = likedSongs.drop(40).shuffled().take(1)
        val seeds = (listOfNotNull(playingTrackId?.takeIf { it.isNotBlank() }) + (recent + older).map { it.spotifyTrackId })
            .filter { it.isNotBlank() }
            .distinct()
        if (seeds.isEmpty()) {
            Log.i(TAG, "no seeds for the preview reel")
            return@coroutineScope emptyList()
        }
        val lists = seeds.map { seed ->
            async { runCatching { api.getRecommendations(listOf(seed)) }.getOrDefault(emptyList()) }
        }.map { it.await() }
        val merged = interleave(lists)
            .filter { it.spotifyTrackId.isNotBlank() && it.spotifyTrackId !in likedIds && it.spotifyTrackId !in exclude }
            .distinctBy { it.spotifyTrackId }
        spread(merged).take(MAX_SONGS)
    }

    /** Takes one song from each list in turn, so every seed is represented early in the reel. */
    internal fun <T> interleave(lists: List<List<T>>): List<T> {
        val out = ArrayList<T>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) lists.forEach { list -> list.getOrNull(i)?.let(out::add) }
        return out
    }

    /** Moves songs so that the same lead artist does not appear twice in a row where it can be avoided. */
    internal fun spread(songs: List<SongsModel>): List<SongsModel> {
        val pending = songs.toMutableList()
        val out = ArrayList<SongsModel>(songs.size)
        while (pending.isNotEmpty()) {
            val last = out.lastOrNull()?.let { PreviewMatch.leadArtist(it.singer) }
            val index = pending.indexOfFirst { PreviewMatch.leadArtist(it.singer) != last }.takeIf { it >= 0 } ?: 0
            out += pending.removeAt(index)
        }
        return out
    }
}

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

package com.music.spotui.playlistedit

/** What the signed-in listener may change on a playlist. */
enum class PlaylistRole {
    /** The listener owns the playlist: songs, details, picture and invitations. */
    OWNER,

    /** The playlist is shared with the listener, who may add songs to it. */
    CONTRIBUTOR,

    /** The playlist belongs to someone else and is read only. */
    NONE;

    /** Whether songs may be added. */
    val canAdd: Boolean get() = this != NONE

    /** Whether the name, description and picture may be changed, and others invited. */
    val canEdit: Boolean get() = this == OWNER
}

/** Who may open a playlist without being invited, from its base permission. */
enum class PlaylistVisibility {
    /** Anyone with the link can open it. */
    PUBLIC,

    /** Only the owner and its members can open it. */
    PRIVATE,

    /** Anyone with the link can add songs; it is changed from the collaboration tools instead. */
    COLLABORATIVE,
}

/** One song offered on the Add songs page. */
data class AddCandidate(
    val id: String,
    val title: String,
    val artists: String,
    val cover: String,
    val durationMs: Int,
    val explicit: Boolean,
) {
    /** The address the playlist service uses for this song. */
    val uri: String get() = "spotify:track:$id"
}

/** The adding user shown under a song of a shared playlist. */
data class AddedBy(val name: String, val image: String, val userUri: String)

/**
 * Pure rules of the playlist editing pages, kept apart from the interface so they can be tested
 * on the JVM.
 */
object PlaylistEditLogic {
    /** Side length of an uploaded playlist picture, in pixels. */
    const val COVER_SIZE = 640

    /** Largest picture the upload accepts, in bytes. Pictures are compressed until they fit. */
    const val COVER_MAX_BYTES = 256 * 1024

    /** JPEG qualities tried in order until a picture fits [COVER_MAX_BYTES]. */
    val COVER_QUALITIES = intArrayOf(90, 82, 74, 66, 58, 50)

    /** How many playlist songs seed the suggestions. */
    const val SEED_COUNT = 5

    /** How many suggestions the page shows at most. */
    const val SUGGESTION_LIMIT = 40

    /** The visibility for a playlist-permission base level, or null for an unknown level. */
    fun visibility(basePermission: String?): PlaylistVisibility? = when (basePermission) {
        "VIEWER" -> PlaylistVisibility.PUBLIC
        "BLOCKED" -> PlaylistVisibility.PRIVATE
        "CONTRIBUTOR" -> PlaylistVisibility.COLLABORATIVE
        else -> null
    }

    /**
     * Whether the Library menu offers "Make public" or "Make private": only to the owner, once the
     * playlist's visibility is known, and not for collaborative playlists.
     */
    fun offersVisibilityChange(role: PlaylistRole?, visibility: PlaylistVisibility?): Boolean =
        role == PlaylistRole.OWNER && (visibility == PlaylistVisibility.PUBLIC || visibility == PlaylistVisibility.PRIVATE)

    /**
     * Whether a change to [wantPublic] took effect, from the base permission read back afterwards
     * ([readBack]). An answer without a permission is taken as applied, since the request itself
     * succeeded.
     */
    fun visibilityApplied(wantPublic: Boolean, readBack: String?): Boolean = when (visibility(readBack)) {
        null -> true
        PlaylistVisibility.PUBLIC -> wantPublic
        PlaylistVisibility.PRIVATE -> !wantPublic
        PlaylistVisibility.COLLABORATIVE -> false
    }

    /**
     * The listener's role from the playlist's reported capabilities. The owner check by user id is
     * kept as a fallback for answers that carry no capabilities.
     */
    fun role(ownerId: String?, myId: String?, canEditItems: Boolean, canEditMetadata: Boolean): PlaylistRole = when {
        canEditMetadata -> PlaylistRole.OWNER
        !ownerId.isNullOrBlank() && !myId.isNullOrBlank() && ownerId == myId -> PlaylistRole.OWNER
        canEditItems -> PlaylistRole.CONTRIBUTOR
        else -> PlaylistRole.NONE
    }

    /**
     * The centred square of a [width] by [height] picture, as left, top and side length. A picture
     * that is already square is used whole.
     */
    fun centreSquare(width: Int, height: Int): Triple<Int, Int, Int> {
        val side = minOf(width, height).coerceAtLeast(0)
        return Triple((width - side) / 2, (height - side) / 2, side)
    }

    /**
     * The sample size to decode a picture of [width] by [height] so its shorter side stays at or
     * above [target]: the largest power of two that keeps it there.
     */
    fun sampleSize(width: Int, height: Int, target: Int = COVER_SIZE): Int {
        var sample = 1
        val shorter = minOf(width, height)
        while (shorter / (sample * 2) >= target) sample *= 2
        return sample
    }

    /**
     * Seed songs for suggestions: up to [count] ids from [trackIds]. The first round spreads them
     * evenly from start to end, so a long playlist is represented by more than its first songs;
     * each later [round] picks a different mix. Blank ids and repeats are skipped.
     */
    fun seeds(trackIds: List<String>, count: Int = SEED_COUNT, round: Int = 0): List<String> {
        val ids = trackIds.filter { it.isNotBlank() }.distinct()
        if (count <= 0) return emptyList()
        if (round > 0) return ids.shuffled(java.util.Random(round.toLong())).take(count)
        if (ids.size <= count) return ids
        if (count == 1) return ids.take(1)
        val step = (ids.size - 1).toDouble() / (count - 1)
        return (0 until count).map { ids[Math.round(it * step).toInt()] }.distinct()
    }

    /**
     * Interleaves suggestion lists (one per seed) so each seed contributes in turn, drops songs that
     * are already in the playlist ([exclude]) or repeated, and keeps at most [limit].
     */
    fun mergeSuggestions(
        lists: List<List<AddCandidate>>,
        exclude: Set<String>,
        limit: Int = SUGGESTION_LIMIT,
    ): List<AddCandidate> {
        val out = ArrayList<AddCandidate>()
        val seen = HashSet<String>(exclude)
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (round in 0 until longest) {
            for (list in lists) {
                val item = list.getOrNull(round) ?: continue
                if (item.id.isBlank() || !seen.add(item.id)) continue
                out += item
                if (out.size >= limit) return out
            }
        }
        return out
    }

    /**
     * Who added each song, keyed by track id. Only returned when at least two different people
     * added songs, since a name repeated on every row of a one-person playlist tells nothing.
     * [entries] pairs an item address (such as `spotify:track:<id>`) with its adder; the first
     * entry for a track wins.
     */
    fun addersByTrack(entries: List<Pair<String, AddedBy>>): Map<String, AddedBy> {
        if (entries.map { it.second.userUri.ifBlank { it.second.name } }.distinct().size < 2) return emptyMap()
        val out = LinkedHashMap<String, AddedBy>()
        for ((uri, adder) in entries) {
            if (!uri.startsWith("spotify:track:")) continue
            val id = uri.removePrefix("spotify:track:")
            if (id.isNotBlank() && id !in out) out[id] = adder
        }
        return out
    }

    /** The text sent with an invitation link. */
    fun inviteText(playlistName: String, link: String): String =
        if (playlistName.isBlank()) link else "“${playlistName.trim()}”\n$link"
}

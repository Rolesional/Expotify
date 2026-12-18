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

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.media.ExifInterface
import com.metrolist.spotify.Spotify
import com.metrolist.spotify.models.SpotifyTrack
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.SpotifyTokenProvider
import com.music.spotui.stream.Lang
import com.music.spotui.update.AppNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Playlist editing: which playlists the listener may change, the pages that change them, and the
 * requests behind those pages (adding songs, the picture, name and description, and invitation
 * links). The pages themselves are drawn by [PlaylistEditHost].
 */
object PlaylistEdit {
    private const val TAG = "SpotishitPlaylistEdit"

    /**
     * The playlist a page works on. [trackIds] are the songs it already holds and [artwork] the
     * artwork addresses of its first songs, offered by the cover art editor.
     */
    data class Target(
        val id: String,
        val name: String,
        val description: String,
        val cover: String,
        val trackIds: List<String>,
        val artwork: List<String> = emptyList(),
    )

    /** The playlist whose Add songs page is open, or null. */
    var adding by mutableStateOf<Target?>(null)
        private set

    /** The playlist whose Edit page is open, or null. */
    var editing by mutableStateOf<Target?>(null)
        private set

    /** The playlist whose cover art editor is open on its own, without the Edit page, or null. */
    var designing by mutableStateOf<Target?>(null)
        private set

    private val revisions = mutableStateMapOf<String, Int>()
    private val renamed = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)

    /** Playlist ids with their new names, sent after a rename was saved. */
    val renames: SharedFlow<Pair<String, String>> = renamed.asSharedFlow()
    private val roles = ConcurrentHashMap<String, PlaylistRole>()
    private val adders = ConcurrentHashMap<String, Map<String, AddedBy>>()
    private val visibilities = ConcurrentHashMap<String, PlaylistVisibility>()

    init {
        // Roles and adders were read with the signed-in account's token; another account can have
        // other rights on the same playlist, so both are read again after an account change.
        Api.HomeCache.addRetireListener(Runnable {
            synchronized(roles) {
                roles.clear()
                adders.clear()
                visibilities.clear()
            }
        })
    }

    /**
     * Keeps [role] for [playlistId] when no account change happened since [generation] was read
     * from `Api.HomeCache.generation()`. The check and the store share the lock the retirement
     * listener clears under, so a role read for a replaced account is never kept. Returns false
     * when it was not kept; the caller then does not use it either (M44).
     */
    internal fun rememberRole(playlistId: String, role: PlaylistRole, generation: Long): Boolean =
        synchronized(roles) {
            (Api.HomeCache.generation() == generation).also { if (it) roles[playlistId] = role }
        }

    /** Keeps [byTrack] as the adders of [playlistId] under the same rule as [rememberRole]. */
    private fun rememberAdders(playlistId: String, byTrack: Map<String, AddedBy>, generation: Long): Boolean =
        synchronized(roles) {
            (Api.HomeCache.generation() == generation).also { if (it) adders[playlistId] = byTrack }
        }

    /** Opens the Add songs page for [target]. */
    fun openAdd(target: Target) {
        editing = null
        adding = target
    }

    /** Opens the Edit page for [target]. */
    fun openEdit(target: Target) {
        adding = null
        editing = target
    }

    internal fun closeAdd() {
        adding = null
    }

    internal fun closeEdit() {
        editing = null
    }

    /**
     * Opens the cover art editor for [target] on its own. Its Save uploads the cover directly;
     * used right after a playlist is created.
     */
    fun openCoverEditor(target: Target) {
        adding = null
        editing = null
        designing = target
    }

    internal fun closeCoverEditor() {
        designing = null
    }

    /**
     * A number that grows each time [playlistId] is changed from these pages. The playlist page
     * reloads when it changes.
     */
    fun revision(playlistId: String): Int = revisions[playlistId] ?: 0

    /** Records a change to [playlistId]: its saved copy is marked stale and open pages reload. */
    internal fun changed(context: Context, playlistId: String) {
        Api.HomeCache.invalidatePlaylist(context.applicationContext, playlistId)
        adders.remove(playlistId)
        revisions[playlistId] = revision(playlistId) + 1
    }

    /** The role remembered for [playlistId] in this session, or null before it was read. */
    fun knownRole(playlistId: String): PlaylistRole? = roles[playlistId]

    /**
     * Reads what the listener may change on [playlistId]. A failed lookup (no connection, signed
     * out) gives [PlaylistRole.NONE] and is not remembered, so a later visit asks again. A role
     * read for an account that was replaced during the lookup gives [PlaylistRole.NONE] too.
     */
    suspend fun role(context: Context, playlistId: String): PlaylistRole {
        roles[playlistId]?.let { return it }
        val generation = Api.HomeCache.generation()
        return withContext(Dispatchers.IO) {
            runCatching {
                if (!SpotifyTokenProvider.ensureToken(context.applicationContext)) return@runCatching null
                val access = Spotify.playlistAccess(playlistId).getOrThrow()
                val me = if (access.canEditMetadata) null else Spotify.userId().getOrNull()
                PlaylistEditLogic.role(access.ownerId, me, access.canEditItems, access.canEditMetadata)
                    .takeIf { rememberRole(playlistId, it, generation) }
            }.onFailure { Log.w(TAG, "role lookup failed for $playlistId: ${it.message}") }
                .getOrNull() ?: PlaylistRole.NONE
        }
    }

    /**
     * Who added each song of [playlistId], keyed by track id. Empty when one person added every
     * song, when the lookup fails or when the account was replaced during it. The answer is kept
     * for the session until the playlist changes.
     */
    suspend fun adders(context: Context, playlistId: String): Map<String, AddedBy> {
        adders[playlistId]?.let { return it }
        val generation = Api.HomeCache.generation()
        return withContext(Dispatchers.IO) {
            runCatching {
                if (!SpotifyTokenProvider.ensureToken(context.applicationContext)) return@runCatching null
                val list = Spotify.playlistAdders(playlistId).getOrThrow()
                PlaylistEditLogic.addersByTrack(list.map { it.itemUri to AddedBy(it.name, it.image, it.userUri) })
                    .takeIf { rememberAdders(playlistId, it, generation) }
            }.onFailure { Log.w(TAG, "adder lookup failed for $playlistId: ${it.message}") }
                .getOrNull().orEmpty()
        }
    }

    /** Converts a catalog track to an Add songs row, or null for a track without an id. */
    internal fun candidate(track: SpotifyTrack): AddCandidate? {
        if (track.id.isBlank()) return null
        val images = track.album?.images.orEmpty()
        val cover = images.filter { (it.width ?: 300) >= 120 }.minByOrNull { it.width ?: 300 }?.url
            ?: images.firstOrNull()?.url.orEmpty()
        return AddCandidate(
            id = track.id,
            title = track.name,
            artists = track.artists.joinToString(", ") { it.name },
            cover = cover,
            durationMs = track.durationMs,
            explicit = track.explicit,
        )
    }

    /** Searches the catalog for songs matching [query]. */
    internal suspend fun search(query: String): Result<List<AddCandidate>> = withContext(Dispatchers.IO) {
        Spotify.search(query, types = listOf("track"), limit = 30)
            .map { result -> result.tracks?.items.orEmpty().mapNotNull { candidate(it) } }
    }

    /**
     * The songs suggestions start from: the playlist's songs and those added on the page, or, for
     * an empty playlist, the listener's most recent liked songs. The flag tells which was used.
     */
    internal fun seedPool(target: Target, added: List<String>): Pair<List<String>, Boolean> {
        val own = (target.trackIds + added).filter { it.isNotBlank() }
        if (own.isNotEmpty()) return own to false
        val liked = Api.HomeCache.likedSongs.orEmpty().map { it.spotifyTrackId }.filter { it.isNotBlank() }.take(50)
        return liked to true
    }

    /**
     * Songs suggested from [seedPool]: catalog recommendations for a few of its songs, interleaved,
     * without the songs in [exclude]. Each [round] starts from other seed songs. Fails only when
     * every seed lookup fails.
     */
    internal suspend fun suggestions(
        context: Context,
        seedPool: List<String>,
        exclude: Set<String>,
        round: Int,
    ): Result<List<AddCandidate>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val seeds = PlaylistEditLogic.seeds(seedPool, round = round)
                if (seeds.isEmpty()) return@runCatching emptyList()
                SpotifyTokenProvider.ensureToken(context.applicationContext)
                val answers = seeds.map { seed -> Spotify.recommendedTracks(seed) }
                if (answers.all { it.isFailure }) throw answers.first().exceptionOrNull() ?: IllegalStateException()
                val lists = answers.map { answer -> answer.getOrNull().orEmpty().mapNotNull { candidate(it) } }
                PlaylistEditLogic.mergeSuggestions(lists, exclude)
            }
        }

    /** Adds one song to the end of [playlistId]. */
    internal suspend fun add(context: Context, playlistId: String, song: AddCandidate): Boolean =
        withContext(Dispatchers.IO) {
            SpotifyTokenProvider.ensureToken(context.applicationContext) &&
                Spotify.addTracksToPlaylist(playlistId, listOf(song.uri))
                    .onFailure { Log.w(TAG, "add failed for $playlistId: ${it.message}") }
                    .isSuccess
        }

    /**
     * Prepares the picture at [uri] for upload: decoded at a reduced size, turned upright from its
     * camera orientation, cut to its centred square, scaled to [PlaylistEditLogic.COVER_SIZE] and
     * compressed to JPEG within [PlaylistEditLogic.COVER_MAX_BYTES]. Returns the bytes and a preview
     * bitmap, or null when the picture cannot be read.
     */
    internal suspend fun prepareCover(context: Context, uri: Uri): Pair<ByteArray, Bitmap>? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val options = BitmapFactory.Options().apply {
                inSampleSize = PlaylistEditLogic.sampleSize(bounds.outWidth, bounds.outHeight)
            }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@runCatching null
            val rotation = resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            val (left, top, side) = PlaylistEditLogic.centreSquare(decoded.width, decoded.height)
            val matrix = Matrix().apply {
                val scale = PlaylistEditLogic.COVER_SIZE.toFloat() / side
                postScale(scale, scale)
                if (rotation != 0f) postRotate(rotation)
            }
            val square = Bitmap.createBitmap(decoded, left, top, side, side, matrix, true)
            if (square !== decoded) decoded.recycle()
            encodeCover(square) to square
        }.onFailure { Log.w(TAG, "cover preparation failed: ${it.message}") }.getOrNull()
    }

    /**
     * Compresses a square cover [bitmap] to JPEG, trying [PlaylistEditLogic.COVER_QUALITIES] in turn
     * until the file fits [PlaylistEditLogic.COVER_MAX_BYTES]. Returns the last attempt when none fits.
     */
    fun encodeCover(bitmap: Bitmap): ByteArray {
        var bytes = ByteArray(0)
        for (quality in PlaylistEditLogic.COVER_QUALITIES) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            if (bytes.size <= PlaylistEditLogic.COVER_MAX_BYTES) break
        }
        return bytes
    }

    /**
     * Saves the Edit page: [cover] when a new picture was chosen, then the name and description
     * when they differ from [target]. Returns null on success, else a message for the listener.
     */
    internal suspend fun save(
        context: Context,
        target: Target,
        name: String,
        description: String,
        cover: ByteArray?,
    ): String? = withContext(Dispatchers.IO) {
        // The account is read before the requests, so the in-memory library is changed only for
        // the account the edit was made on.
        val account = Api.HomeCache.scope(context.applicationContext)
        if (!SpotifyTokenProvider.ensureToken(context.applicationContext)) {
            return@withContext "Sign in to change this playlist"
        }
        var pictureFailed = false
        if (cover != null) {
            Spotify.setPlaylistCover(target.id, cover).onFailure {
                Log.w(TAG, "cover upload failed for ${target.id}: ${it.message}")
                pictureFailed = true
            }
        }
        val newName = name.takeIf { it != target.name }
        val newDescription = description.takeIf { it != target.description }
        var detailsFailed = false
        if (newName != null || newDescription != null) {
            Spotify.editPlaylistAttributes(target.id, newName = newName, newDescription = newDescription).onFailure {
                Log.w(TAG, "details change failed for ${target.id}: ${it.message}")
                detailsFailed = true
            }
            if (!detailsFailed && newName != null) {
                Api.HomeCache.editLibrary(context.applicationContext, account) { entries ->
                    entries.map { entry ->
                        if (entry.isPlaylist && entry.spotifyId == target.id) entry.copy(name = newName) else entry
                    }
                }
                // The rename is announced only for the account it was made on.
                if (Api.HomeCache.isCurrent(context.applicationContext, account.key, account.generation)) {
                    renamed.tryEmit(target.id to newName)
                }
            }
        }
        if (!pictureFailed || !detailsFailed) changed(context, target.id)
        when {
            pictureFailed && detailsFailed -> "Couldn't save the changes"
            pictureFailed -> "Couldn't change the picture"
            detailsFailed -> "Couldn't change the name or description"
            else -> null
        }
    }

    /** The visibility remembered for [playlistId] in this session, or null before it was read. */
    fun knownVisibility(playlistId: String): PlaylistVisibility? = visibilities[playlistId]

    /**
     * Reads whether [playlistId] is public, private or collaborative with the listener's account.
     * Null when it cannot be read (no connection, signed out, no answer); that is not remembered.
     */
    suspend fun visibility(context: Context, playlistId: String): PlaylistVisibility? {
        visibilities[playlistId]?.let { return it }
        val generation = Api.HomeCache.generation()
        return withContext(Dispatchers.IO) {
            runCatching {
                if (!SpotifyTokenProvider.ensureToken(context.applicationContext)) return@runCatching null
                PlaylistEditLogic.visibility(Spotify.playlistBasePermission(playlistId).getOrThrow())
            }.onFailure { Log.w(TAG, "visibility lookup failed for $playlistId: ${it.message}") }
                .getOrNull()
                ?.also { found ->
                    synchronized(roles) { if (Api.HomeCache.generation() == generation) visibilities[playlistId] = found }
                }
        }
    }

    /**
     * Makes [playlistId] public or private on the listener's account and reports the result in
     * the notice pill. The base permission is read back afterwards; a change the account did not
     * apply counts as failed. Returns true when it was applied.
     */
    suspend fun setPublic(context: Context, playlistId: String, public: Boolean): Boolean {
        val app = context.applicationContext
        val applied = withContext(Dispatchers.IO) {
            if (!SpotifyTokenProvider.ensureToken(app)) return@withContext false
            val sent = Spotify.setPlaylistPublic(playlistId, public)
                .onFailure { Log.w(TAG, "visibility change failed for $playlistId: ${it.message}") }
                .isSuccess
            if (!sent) return@withContext false
            // The playlist answer can trail the change by a moment, so a stale answer is read once more.
            var readBack = Spotify.playlistAccess(playlistId).getOrNull()?.basePermission
            if (!PlaylistEditLogic.visibilityApplied(public, readBack)) {
                kotlinx.coroutines.delay(1_500)
                readBack = Spotify.playlistAccess(playlistId).getOrNull()?.basePermission
            }
            PlaylistEditLogic.visibilityApplied(public, readBack).also {
                if (!it) Log.w(TAG, "visibility change for $playlistId not applied, account reports $readBack")
            }
        }
        if (applied) {
            visibilities[playlistId] = if (public) PlaylistVisibility.PUBLIC else PlaylistVisibility.PRIVATE
            changed(app, playlistId)
            AppNotice.success(Lang.t(if (public) "Playlist made public" else "Playlist made private"))
        } else {
            AppNotice.error(Lang.t("Couldn't change who can see this playlist"))
        }
        return applied
    }

    /**
     * Creates a link that lets others add songs to [playlistId] and opens the share sheet with it.
     * Failures are reported in the notice pill.
     */
    internal suspend fun invite(context: Context, playlistId: String, name: String) {
        AppNotice.show(Lang.t("Creating an invite link…"))
        val link = withContext(Dispatchers.IO) {
            if (!SpotifyTokenProvider.ensureToken(context.applicationContext)) return@withContext null
            Spotify.playlistInviteLink(playlistId)
                .onFailure { Log.w(TAG, "invite link failed for $playlistId: ${it.message}") }
                .getOrNull()
        }
        if (link == null) {
            AppNotice.error(Lang.t("Couldn't create an invite link"))
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, PlaylistEditLogic.inviteText(name, link))
            putExtra(Intent.EXTRA_SUBJECT, name)
        }
        val chooser = Intent.createChooser(send, Lang.t("Invite collaborators")).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
            .onFailure { AppNotice.error(Lang.t("No app can share this link")) }
    }
}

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
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.CurrentSongState
import com.music.spotui.di.SongPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * State and players of the preview reel. The clip of the song on screen plays; the next song's
 * clip is prepared at the same time, so a swipe starts it at once. The song the listener was
 * playing is paused while the reel is open and resumed when it closes, unless a song was started
 * from the reel.
 */
@HiltViewModel
class PreviewViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: Api,
    private val currentSongState: CurrentSongState,
) : ViewModel() {

    /** What the reel shows. */
    sealed class Page {
        object Loading : Page()
        data class Failed(val message: String) : Page()
        data class Ready(val songs: List<SongsModel>) : Page()
    }

    /** The clip of one song: still being looked up, missing, or found. */
    sealed class ClipState {
        object Looking : ClipState()
        object Missing : ClipState()
        data class Found(val clip: PreviewClips.Clip) : ClipState()
    }

    private val _page = MutableStateFlow<Page>(Page.Loading)
    val page: StateFlow<Page> = _page

    private val _clips = MutableStateFlow<Map<String, ClipState>>(emptyMap())
    val clips: StateFlow<Map<String, ClipState>> = _clips

    private val _canvas = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Canvas video addresses by Spotify track id, for songs that have one. */
    val canvas: StateFlow<Map<String, String>> = _canvas

    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val liked: StateFlow<Set<String>> = _liked

    private val _playing = MutableStateFlow(true)
    /** True while the clip on screen plays; a tap on the page pauses and resumes it. */
    val playing: StateFlow<Boolean> = _playing

    private val _progress = MutableStateFlow(0f)
    /** How far the clip on screen has played, from 0 to 1. */
    val progress: StateFlow<Float> = _progress

    private var resumeOnClose = false
    private var startedSong = false
    private var started = false
    private var current = -1
    private var hidden = false
    private val players = HashMap<String, ExoPlayer>()
    private var progressJob: Job? = null
    private val lookups = HashSet<String>()

    /** Builds the reel once and pauses the song that is playing. */
    fun start() {
        if (started) return
        started = true
        resumeOnClose = SongPlayer.isPlaying()
        if (resumeOnClose) SongPlayer.pause()
        val playingId = currentSongState.queue.value.firstOrNull { it.id == currentSongState.songId.value }?.spotifyTrackId
        viewModelScope.launch {
            val songs = runCatching { PreviewFeed.build(api, playingId) }.getOrDefault(emptyList())
            _page.value = if (songs.isEmpty()) {
                Page.Failed("Couldn't find songs to preview. Check your connection and try again.")
            } else {
                Page.Ready(songs)
            }
            if (songs.isNotEmpty()) show(0)
        }
    }

    /** Builds the reel again after a failure. */
    fun retry() {
        started = false
        _page.value = Page.Loading
        start()
    }

    /** Makes [index] the page on screen: its clip plays, the clips around it are looked up and the next one is prepared. */
    fun show(index: Int) {
        val songs = (page.value as? Page.Ready)?.songs ?: return
        if (index !in songs.indices) return
        current = index
        _playing.value = true
        for (i in index..minOf(index + 3, songs.lastIndex)) lookUp(songs[i])
        lookCanvas(songs[index])
        arrange(songs)
    }

    /** Pauses or resumes the clip on screen. */
    fun togglePlaying() {
        _playing.value = !_playing.value
        activePlayer()?.playWhenReady = _playing.value && !hidden
    }

    /** Pauses the clip while the app is hidden and resumes it when the app is shown again. */
    fun setHidden(value: Boolean) {
        hidden = value
        activePlayer()?.playWhenReady = _playing.value && !hidden
    }

    /** Saves [song] to Liked Songs. */
    fun like(song: SongsModel) {
        if (song.spotifyTrackId in _liked.value) return
        _liked.value = _liked.value + song.spotifyTrackId
        com.music.spotui.data.api.SpotifySync.setLiked(context, song.id, song.spotifyTrackId, true) { ok ->
            if (!ok) _liked.value = _liked.value - song.spotifyTrackId
        }
    }

    /** Plays the whole of [song], with the reel's later songs after it, and closes the reel's players. */
    fun playFull(song: SongsModel) {
        val songs = (page.value as? Page.Ready)?.songs ?: return
        val start = songs.indexOfFirst { it.spotifyTrackId == song.spotifyTrackId }.coerceAtLeast(0)
        val queue = songs.drop(start)
        startedSong = true
        releasePlayers()
        SongPlayer.registerSongs(queue)
        currentSongState.replaceQueueByUser(queue)
        currentSongState.updateSongState(song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
        SongPlayer.playSong(song.url, context)
    }

    private fun lookUp(song: SongsModel) {
        val key = song.spotifyTrackId
        if (!lookups.add(key)) return
        _clips.value = _clips.value + (key to ClipState.Looking)
        viewModelScope.launch {
            val clip = runCatching { PreviewClips.find(context, song) }.getOrNull()
            _clips.value = _clips.value + (key to (clip?.let { ClipState.Found(it) } ?: ClipState.Missing))
            if (clip == null) dropMissing(key)
            val songs = (page.value as? Page.Ready)?.songs ?: return@launch
            arrange(songs)
        }
    }

    private fun lookCanvas(song: SongsModel) {
        val key = song.spotifyTrackId
        if (key in _canvas.value) return
        viewModelScope.launch {
            val url = runCatching { api.getCanvasUrl(key) }.getOrNull()
            if (!url.isNullOrBlank()) _canvas.value = _canvas.value + (key to url)
        }
    }

    /**
     * Leaves out a song without a clip that is still ahead of the page on screen, so the reel does
     * not stop on it. A song already on screen or behind stays and shows its cover instead.
     */
    private fun dropMissing(key: String) {
        val songs = (page.value as? Page.Ready)?.songs ?: return
        val index = songs.indexOfFirst { it.spotifyTrackId == key }
        if (index <= current) return
        val kept = songs.toMutableList().also { it.removeAt(index) }
        _page.value = Page.Ready(kept)
        kept.getOrNull(minOf(current + 3, kept.lastIndex))?.let(::lookUp)
    }

    /** Keeps a player for the song on screen and the next one, and releases the rest. */
    private fun arrange(songs: List<SongsModel>) {
        val wanted = listOfNotNull(songs.getOrNull(current), songs.getOrNull(current + 1))
            .mapNotNull { song -> (clips.value[song.spotifyTrackId] as? ClipState.Found)?.let { song.spotifyTrackId to it.clip.url } }
            .toMap()
        players.keys.filter { it !in wanted }.forEach { key -> players.remove(key)?.release() }
        wanted.forEach { (key, url) -> if (key !in players) players[key] = newPlayer(url) }
        val activeKey = songs.getOrNull(current)?.spotifyTrackId
        players.forEach { (key, player) ->
            if (key == activeKey) {
                if (player.playWhenReady != (_playing.value && !hidden)) {
                    player.seekTo(0L)
                    player.playWhenReady = _playing.value && !hidden
                }
            } else {
                player.playWhenReady = false
                if (player.currentPosition > 0L) player.seekTo(0L)
            }
        }
        watchProgress()
    }

    private fun newPlayer(url: String): ExoPlayer = ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            true,
        )
        repeatMode = Player.REPEAT_MODE_ONE
        setMediaItem(MediaItem.fromUri(url))
        addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Log.w("SpotishitPreview", "clip failed: ${error.errorCodeName}")
            }
        })
        prepare()
    }

    private fun activePlayer(): ExoPlayer? {
        val songs = (page.value as? Page.Ready)?.songs ?: return null
        return songs.getOrNull(current)?.spotifyTrackId?.let(players::get)
    }

    private fun watchProgress() {
        if (progressJob?.isActive == true) return
        progressJob = viewModelScope.launch {
            while (isActive) {
                val player = activePlayer()
                val duration = player?.duration?.takeIf { it > 0L } ?: 30_000L
                _progress.value = ((player?.currentPosition ?: 0L).toFloat() / duration).coerceIn(0f, 1f)
                delay(100L)
            }
        }
    }

    private fun releasePlayers() {
        progressJob?.cancel()
        players.values.forEach { it.release() }
        players.clear()
    }

    override fun onCleared() {
        releasePlayers()
        if (resumeOnClose && !startedSong) SongPlayer.play()
        super.onCleared()
    }
}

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

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.playlistedit.cover.CoverEditor
import com.music.spotui.playlistedit.cover.CoverIcons
import com.music.spotui.playlistedit.cover.CoverSession
import com.music.spotui.stream.Lang
import com.music.spotui.ui.components.ResilientArtworkImage
import com.music.spotui.ui.create.EdgeToEdgeWindow
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.ZiroSurfaceRaised
import com.music.spotui.ui.theme.ZiroTextPrimary
import com.music.spotui.ui.theme.ZiroTextSecondary
import com.music.spotui.update.AppNotice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Green used for songs that were added. */
private val AddedGreen = Color(0xFF1ED760)

/** A person with a plus sign, for invitations. Drawn here because the core icon set lacks one. */
private val InviteIcon: ImageVector by lazy {
    ImageVector.Builder("Invite", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.White)) {
            // Head.
            moveTo(9f, 4f)
            arcToRelative(4f, 4f, 0f, true, true, 0f, 8f)
            arcToRelative(4f, 4f, 0f, true, true, 0f, -8f)
            close()
            // Shoulders.
            moveTo(1.5f, 20f)
            curveTo(1.5f, 16.2f, 5f, 14f, 9f, 14f)
            curveTo(13f, 14f, 16.5f, 16.2f, 16.5f, 20f)
            close()
        }
        path(stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(19.5f, 7f)
            lineTo(19.5f, 13f)
            moveTo(16.5f, 10f)
            lineTo(22.5f, 10f)
        }
    }.build()
}

/** Draws the playlist editing pages over the app while one is open. Placed once in the app shell. */
@Composable
fun PlaylistEditHost() {
    PlaylistEdit.adding?.let { AddSongsPage(it) }
    PlaylistEdit.editing?.let { PlaylistEditorPage(it) }
    PlaylistEdit.designing?.let { StandaloneCoverEditor(it) }
}

/**
 * The cover art editor opened on its own for [target], for example right after the playlist was
 * created. Save uploads the cover at once and closes the editor when the upload succeeds.
 */
@Composable
private fun StandaloneCoverEditor(target: PlaylistEdit.Target) {
    val context = LocalContext.current
    CoverEditor(
        title = target.name,
        coverUrl = target.cover,
        artwork = target.artwork,
        resume = null,
        onCancel = { PlaylistEdit.closeCoverEditor() },
        onSave = { result ->
            val problem = PlaylistEdit.save(context, target, target.name, target.description, result.jpeg)
            if (problem == null) {
                AppNotice.success(Lang.t("Cover saved"))
                PlaylistEdit.closeCoverEditor()
                true
            } else {
                AppNotice.error(Lang.t(problem))
                false
            }
        },
    )
}

/**
 * The row of editing buttons under a playlist's header: Add songs for anyone who may add songs,
 * and Edit and Invite for the owner. Nothing is shown for read-only playlists or while the
 * listener's role is being read.
 */
@Composable
fun PlaylistEditTools(playlistId: String, playlist: AlbumsModel, title: String, songs: List<SongsModel>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The role belongs to the account it was read for: after an account change the page shows
    // the next account's rows, and the role is read again for that account (M44).
    val generation = com.music.spotui.data.api.Api.HomeCache.generation()
    var role by remember(playlistId, generation) { mutableStateOf(PlaylistEdit.knownRole(playlistId)) }
    LaunchedEffect(playlistId, generation) {
        if (role == null) role = PlaylistEdit.role(context, playlistId)
    }
    val current = role ?: PlaylistRole.NONE
    fun target() = PlaylistEdit.Target(
        id = playlistId,
        name = title,
        description = playlist.time,
        cover = playlist.coverUri,
        trackIds = songs.map { it.spotifyTrackId },
        artwork = songs.asSequence().map { it.coverUri }.filter { it.isNotBlank() }.distinct().take(12).toList(),
    )
    AnimatedVisibility(visible = current.canAdd, enter = fadeIn() + expandVertically()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp),
        ) {
            ToolPill(Icons.Filled.Add, Lang.t("Add songs"), filled = true) { PlaylistEdit.openAdd(target()) }
            if (current.canEdit) {
                ToolPill(Icons.Filled.Edit, Lang.t("Edit")) { PlaylistEdit.openEdit(target()) }
                ToolPill(InviteIcon, Lang.t("Invite")) { scope.launch { PlaylistEdit.invite(context, playlistId, title) } }
            }
        }
    }
}

@Composable
private fun ToolPill(icon: ImageVector, label: String, filled: Boolean = false, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) ZiroTextPrimary else Color.Transparent)
            .border(1.dp, if (filled) Color.Transparent else ZiroTextSecondary.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (filled) Color.Black else ZiroTextPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (filled) Color.Black else ZiroTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** The small "Added by" line under a song of a shared playlist. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun AddedByLine(adder: AddedBy, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.padding(top = 3.dp)) {
        Box(
            Modifier.size(15.dp).clip(CircleShape).background(ZiroSurfaceRaised),
            contentAlignment = Alignment.Center,
        ) {
            if (adder.image.isNotBlank()) {
                GlideImage(model = adder.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(adder.name.take(1).uppercase(), color = ZiroTextPrimary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            Lang.t("Added by {}").replace("{}", adder.name),
            modifier = Modifier.padding(start = 5.dp),
            color = ZiroTextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ── Add songs ────────────────────────────────────────────────────────

/** Where a song on the Add songs page stands. */
private enum class AddState { NEW, ADDING, ADDED, IN_PLAYLIST }

/** What a list on the Add songs page currently shows. */
private sealed class Listing {
    data object Loading : Listing()
    data class Ready(val songs: List<AddCandidate>) : Listing()
    data object Failed : Listing()
}

/**
 * Full-screen page that adds songs to a playlist: a search field over the catalog and, while the
 * field is empty, suggestions drawn from the playlist's own songs. Each song is added with one tap
 * and stays marked; leaving the page reloads the playlist and reports how many songs were added.
 */
@Composable
private fun AddSongsPage(target: PlaylistEdit.Target) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by remember { mutableStateOf("") }
    var suggestionRound by remember { mutableIntStateOf(0) }
    var suggestions by remember { mutableStateOf<Listing>(Listing.Loading) }
    var results by remember { mutableStateOf<Listing>(Listing.Ready(emptyList())) }
    var searchAttempt by remember { mutableIntStateOf(0) }
    val added = remember { mutableStateListOf<String>() }
    val adding = remember { mutableStateMapOf<String, Boolean>() }
    val inPlaylist = remember(target) { target.trackIds.filter { it.isNotBlank() }.toSet() }

    // Suggestions are loaded when the page opens, on refresh, and when the listener comes back
    // from a search after adding songs, so the songs just added steer the next suggestions.
    var loadedFor by remember { mutableStateOf<Pair<Int, List<String>>?>(null) }
    var fromLiked by remember { mutableStateOf(false) }
    val searching = query.isNotBlank()
    LaunchedEffect(suggestionRound, searching) {
        if (searching) return@LaunchedEffect
        val addedNow = added.toList()
        val key = suggestionRound to addedNow
        if (loadedFor == key) return@LaunchedEffect
        val refreshing = loadedFor != null && loadedFor?.first != suggestionRound
        val (pool, liked) = PlaylistEdit.seedPool(target, addedNow)
        fromLiked = liked
        val shownBefore = if (refreshing) {
            (suggestions as? Listing.Ready)?.songs.orEmpty().map { it.id }.toSet()
        } else {
            emptySet()
        }
        val exclude = inPlaylist + addedNow
        suggestions = Listing.Loading
        var answer = PlaylistEdit.suggestions(context, pool, exclude + shownBefore, suggestionRound)
        // A refresh prefers songs not shown before, but never leaves the list empty for it.
        if (shownBefore.isNotEmpty() && answer.getOrNull()?.isEmpty() == true) {
            answer = PlaylistEdit.suggestions(context, pool, exclude, suggestionRound)
        }
        suggestions = answer.fold({ Listing.Ready(it) }, { Listing.Failed })
        loadedFor = key
    }
    LaunchedEffect(query, searchAttempt) {
        val text = query.trim()
        if (text.isEmpty()) {
            results = Listing.Ready(emptyList())
            return@LaunchedEffect
        }
        delay(350)
        results = Listing.Loading
        results = PlaylistEdit.search(text).fold({ Listing.Ready(it) }, { Listing.Failed })
    }

    fun finish() {
        keyboard?.hide()
        if (added.isNotEmpty()) {
            PlaylistEdit.changed(context, target.id)
            val name = target.name.ifBlank { Lang.t("the playlist") }
            AppNotice.success(
                if (added.size == 1) {
                    Lang.t("Added 1 song to {}").replace("{}", name)
                } else {
                    Lang.t("Added {} songs to {}").replaceFirst("{}", added.size.toString()).replaceFirst("{}", name)
                },
            )
        }
        PlaylistEdit.closeAdd()
    }

    fun stateOf(song: AddCandidate): AddState = when {
        song.id in added -> AddState.ADDED
        adding[song.id] == true -> AddState.ADDING
        song.id in inPlaylist -> AddState.IN_PLAYLIST
        else -> AddState.NEW
    }

    fun tap(song: AddCandidate) {
        when (stateOf(song)) {
            AddState.IN_PLAYLIST -> AppNotice.show(Lang.t("Already in this playlist"))
            AddState.ADDED, AddState.ADDING -> Unit
            AddState.NEW -> {
                adding[song.id] = true
                scope.launch {
                    val ok = PlaylistEdit.add(context, target.id, song)
                    adding.remove(song.id)
                    if (ok) added += song.id else AppNotice.error(Lang.t("Couldn't add {}").replace("{}", song.title))
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { finish() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        EdgeToEdgeWindow(resize = true)
        Column(
            Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { finish() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Close, contentDescription = Lang.t("Close"), tint = ZiroTextPrimary)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Lang.t("Add to playlist"), color = ZiroTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    if (target.name.isNotBlank()) {
                        Text(target.name, color = ZiroTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(onClick = { finish() }) {
                    Text(Lang.t("Done"), color = ZiroTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            SearchField(query = query, onChange = { query = it }, onSearch = { keyboard?.hide() })
            Crossfade(targetState = searching, label = "add-songs-list", modifier = Modifier.weight(1f)) { showResults ->
                if (showResults) {
                    SongListing(
                        listing = results,
                        header = null,
                        empty = Lang.t("No songs found for “{}”").replace("{}", query.trim()),
                        failed = Lang.t("Couldn't search. Check your connection and try again."),
                        onRetry = { searchAttempt++ },
                        stateOf = ::stateOf,
                        onTap = ::tap,
                    )
                } else {
                    SongListing(
                        listing = suggestions,
                        header = {
                            SuggestedHeader(
                                fromLiked = fromLiked,
                                refreshing = suggestions is Listing.Loading,
                                canRefresh = suggestions is Listing.Ready && (suggestions as Listing.Ready).songs.isNotEmpty(),
                                onRefresh = { suggestionRound++ },
                            )
                        },
                        empty = if (inPlaylist.isEmpty() && added.isEmpty()) {
                            Lang.t("Search for songs to start this playlist.")
                        } else {
                            Lang.t("No suggestions right now. Search for songs to add.")
                        },
                        failed = Lang.t("Couldn't load suggestions. Check your connection and try again."),
                        onRetry = { suggestionRound++ },
                        stateOf = ::stateOf,
                        onTap = ::tap,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ZiroSurfaceRaised)
            .padding(horizontal = 12.dp),
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = ZiroTextSecondary, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = query,
            onValueChange = { if (it.length <= 120) onChange(it) },
            singleLine = true,
            cursorBrush = SolidColor(ZiroTextPrimary),
            textStyle = TextStyle(color = ZiroTextPrimary, fontSize = 15.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 13.dp),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) Text(Lang.t("Search for songs"), color = ZiroTextSecondary, fontSize = 15.sp)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable { onChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, contentDescription = Lang.t("Clear"), tint = ZiroTextSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SuggestedHeader(fromLiked: Boolean, refreshing: Boolean, canRefresh: Boolean, onRefresh: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(Lang.t("Suggested"), color = ZiroTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                if (fromLiked) Lang.t("Based on your Liked Songs") else Lang.t("Based on the songs in this playlist"),
                color = ZiroTextSecondary,
                fontSize = 12.sp,
            )
        }
        if (canRefresh) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(enabled = !refreshing, onClick = onRefresh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = Lang.t("More suggestions"),
                    tint = if (refreshing) ZiroTextSecondary.copy(alpha = 0.4f) else ZiroTextPrimary,
                )
            }
        }
    }
}

@Composable
private fun SongListing(
    listing: Listing,
    header: (@Composable () -> Unit)?,
    empty: String,
    failed: String,
    onRetry: () -> Unit,
    stateOf: (AddCandidate) -> AddState,
    onTap: (AddCandidate) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (header != null) item(key = "header") { header() }
        when (listing) {
            Listing.Loading -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ZiroTextPrimary, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                }
            }
            Listing.Failed -> item(key = "failed") { Message(failed, Lang.t("Try again"), onRetry) }
            is Listing.Ready -> if (listing.songs.isEmpty()) {
                item(key = "empty") { Message(empty, null, null) }
            } else {
                items(listing.songs, key = { it.id }) { song -> CandidateRow(song, stateOf(song)) { onTap(song) } }
            }
        }
    }
}

@Composable
private fun Message(text: String, action: String?, onAction: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = ZiroTextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 20.sp)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, ZiroTextSecondary.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                Text(action, color = ZiroTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CandidateRow(song: AddCandidate, state: AddState, onTap: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 7.dp),
    ) {
        ResilientArtworkImage(url = song.cover, compact = true, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 10.dp)) {
            Text(song.title, color = ZiroTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                if (song.explicit) {
                    Box(
                        Modifier.padding(end = 5.dp).clip(RoundedCornerShape(2.dp)).background(ZiroTextSecondary).padding(horizontal = 3.dp),
                    ) {
                        Text("E", color = AppBackground, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    if (state == AddState.IN_PLAYLIST) Lang.t("In this playlist") + " · " + song.artists else song.artists,
                    color = ZiroTextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            when (state) {
                AddState.ADDING -> CircularProgressIndicator(color = ZiroTextPrimary, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                AddState.ADDED, AddState.IN_PLAYLIST -> Box(
                    Modifier.size(26.dp).clip(CircleShape).background(AddedGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, contentDescription = Lang.t("Added"), tint = Color.Black, modifier = Modifier.size(18.dp))
                }
                AddState.NEW -> Box(
                    Modifier.size(26.dp).clip(CircleShape).border(1.5.dp, ZiroTextSecondary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = Lang.t("Add"), tint = ZiroTextPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

// ── Edit ─────────────────────────────────────────────────────────────

/**
 * Full-screen editor for a playlist the listener owns: its picture (a photo cut to a square, or a
 * cover made in the cover art editor), name and description, plus an invitation link for
 * collaborators.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun PlaylistEditorPage(target: PlaylistEdit.Target) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var title by remember { mutableStateOf(TextFieldValue(target.name, TextRange(target.name.length))) }
    var about by remember { mutableStateOf(target.description) }
    var picture by remember { mutableStateOf<Pair<ByteArray, Bitmap>?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var choosingCover by remember { mutableStateOf(false) }
    var designingCover by remember { mutableStateOf(false) }
    var coverDesign by remember { mutableStateOf<CoverSession?>(null) }
    var saving by remember { mutableStateOf(false) }
    val name = title.text.trim()
    val changed = name.isNotEmpty() && (picture != null || name != target.name || about.trim() != target.description.trim())

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            preparing = true
            scope.launch {
                val prepared = PlaylistEdit.prepareCover(context, uri)
                preparing = false
                if (prepared == null) AppNotice.error(Lang.t("Couldn't read that picture")) else picture = prepared
            }
        }
    }

    fun close() {
        keyboard?.hide()
        PlaylistEdit.closeEdit()
    }

    Dialog(
        onDismissRequest = { if (!saving) close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        EdgeToEdgeWindow(resize = true)
        Column(
            Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = !saving, onClick = { close() }) {
                    Text(Lang.t("Cancel"), color = ZiroTextPrimary, fontSize = 16.sp)
                }
                Text(
                    Lang.t("Edit playlist"),
                    color = ZiroTextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.heightIn(min = 40.dp).width(72.dp), contentAlignment = Alignment.Center) {
                    if (saving) {
                        CircularProgressIndicator(color = ZiroTextPrimary, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        TextButton(
                            enabled = changed && !preparing,
                            onClick = {
                                keyboard?.hide()
                                saving = true
                                scope.launch {
                                    val problem = PlaylistEdit.save(context, target, name, about.trim(), picture?.first)
                                    saving = false
                                    if (problem == null) {
                                        AppNotice.success(Lang.t("Playlist updated"))
                                        PlaylistEdit.closeEdit()
                                    } else {
                                        AppNotice.error(Lang.t(problem))
                                    }
                                }
                            },
                        ) {
                            Text(
                                Lang.t("Save"),
                                color = if (changed && !preparing) ZiroTextPrimary else ZiroTextSecondary.copy(alpha = 0.5f),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier
                        .size(170.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ZiroSurfaceRaised)
                        .clickable(enabled = !saving && !preparing) { choosingCover = true },
                    contentAlignment = Alignment.Center,
                ) {
                    val chosen = picture?.second
                    when {
                        chosen != null -> Image(chosen.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        target.cover.isNotBlank() -> GlideImage(model = target.cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (preparing) 0.55f else 0.25f)))
                    if (preparing) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                    } else {
                        Icon(Icons.Filled.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
                TextButton(
                    enabled = !saving && !preparing,
                    onClick = { choosingCover = true },
                ) {
                    Text(Lang.t("Change picture"), color = ZiroTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(14.dp))
                BasicTextField(
                    value = title,
                    onValueChange = { if (it.text.length <= 100) title = it },
                    singleLine = true,
                    enabled = !saving,
                    cursorBrush = SolidColor(ZiroTextPrimary),
                    textStyle = TextStyle(color = ZiroTextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    decorationBox = { inner ->
                        Column {
                            Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) { inner() }
                            Box(Modifier.fillMaxWidth().height(1.dp).background(ZiroTextSecondary.copy(alpha = 0.5f)))
                        }
                    },
                )
                if (name.isEmpty()) {
                    Text(Lang.t("A playlist needs a name"), color = ZiroTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(24.dp))
                BasicTextField(
                    value = about,
                    onValueChange = { if (it.length <= 300) about = it },
                    enabled = !saving,
                    cursorBrush = SolidColor(ZiroTextPrimary),
                    textStyle = TextStyle(color = ZiroTextPrimary, fontSize = 15.sp, lineHeight = 21.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 96.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ZiroSurfaceRaised)
                                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                                .padding(14.dp),
                        ) {
                            if (about.isEmpty()) Text(Lang.t("Add an optional description"), color = ZiroTextSecondary, fontSize = 15.sp)
                            inner()
                        }
                    },
                )
                Spacer(Modifier.height(22.dp))
                InviteCard(enabled = !saving) { scope.launch { PlaylistEdit.invite(context, target.id, target.name) } }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    if (choosingCover) {
        CoverChoiceSheet(
            onPhoto = {
                choosingCover = false
                runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    .onFailure { AppNotice.error(Lang.t("No photo picker is available on this device.")) }
            },
            onDesign = {
                choosingCover = false
                keyboard?.hide()
                designingCover = true
            },
            onDismiss = { choosingCover = false },
        )
    }
    if (designingCover) {
        CoverEditor(
            title = name.ifBlank { target.name },
            coverUrl = target.cover,
            artwork = target.artwork,
            resume = coverDesign,
            onCancel = { designingCover = false },
            onSave = { result ->
                picture = result.jpeg to result.preview
                coverDesign = result.session
                designingCover = false
                true
            },
        )
    }
}

/**
 * The choice shown when the playlist picture is tapped: a photo from the device or a cover made in
 * the cover art editor. A card slides up from the bottom; a tap outside it closes it.
 */
@Composable
private fun CoverChoiceSheet(onPhoto: () -> Unit, onDesign: () -> Unit, onDismiss: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scrim by animateFloatAsState(if (shown) 0.5f else 0f, tween(180), label = "cover-choice-scrim")
    LaunchedEffect(Unit) { shown = true }
    fun close(then: () -> Unit) {
        if (!shown) return
        shown = false
        scope.launch {
            delay(170)
            then()
        }
    }
    Dialog(
        onDismissRequest = { close(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        EdgeToEdgeWindow(resize = false)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrim))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close(onDismiss) },
        ) {
            AnimatedVisibility(
                visible = shown,
                enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = 520f)) { it / 2 } + fadeIn(tween(140)),
                exit = slideOutVertically(tween(170)) { it / 2 } + fadeOut(tween(140)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                        .shadow(24.dp, RoundedCornerShape(22.dp))
                        .clip(RoundedCornerShape(22.dp))
                        .background(ZiroSurfaceRaised)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(22.dp))
                        // Taps on the card itself do not close it.
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(vertical = 10.dp),
                ) {
                    Text(
                        Lang.t("Playlist picture"),
                        color = ZiroTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 22.dp, top = 6.dp, bottom = 4.dp),
                    )
                    CoverChoiceRow(CoverIcons.Image, Lang.t("Choose photo"), Lang.t("Pick a picture from your phone")) { close(onPhoto) }
                    CoverChoiceRow(CoverIcons.Sticker, Lang.t("Create cover art"), Lang.t("Design one with colours, text, pictures and stickers")) { close(onDesign) }
                }
            }
        }
    }
}

@Composable
private fun CoverChoiceRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(ZiroTextPrimary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = ZiroTextPrimary, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, color = ZiroTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = ZiroTextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun InviteCard(enabled: Boolean, onInvite: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ZiroSurfaceRaised)
            .clickable(enabled = enabled, onClick = onInvite)
            .padding(14.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(ZiroTextPrimary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InviteIcon, contentDescription = null, tint = ZiroTextPrimary, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(Lang.t("Invite collaborators"), color = ZiroTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                Lang.t("Anyone with the link can add songs for the next 7 days."),
                color = ZiroTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

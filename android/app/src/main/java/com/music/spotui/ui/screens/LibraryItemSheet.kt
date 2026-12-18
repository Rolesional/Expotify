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

package com.music.spotui.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.metrolist.spotify.Spotify
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.SpotifyTokenProvider
import com.music.spotui.data.api.SpotifySync
import com.music.spotui.stream.Lang
import com.music.spotui.playlistedit.PlaylistEdit
import com.music.spotui.playlistedit.PlaylistEditLogic
import com.music.spotui.playlistedit.PlaylistVisibility
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.theme.ZiroRed
import com.music.spotui.ui.theme.ZiroSurface
import com.music.spotui.ui.theme.ZiroSurfaceRaised
import com.music.spotui.ui.theme.ZiroTextPrimary
import com.music.spotui.ui.theme.ZiroTextSecondary
import com.music.spotui.ui.viewmodel.LibraryViewModel
import com.music.spotui.ui.extensions.DragHandle
import com.music.spotui.update.showPlaylistDeletedNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a Library row is, for choosing the actions its menu offers. */
private enum class RowKind { SHORTCUT, PLAYLIST, ALBUM, ARTIST }

private fun kindOf(item: LibraryUiItem): RowKind = when (item) {
    is LibraryUiItem.Artist -> RowKind.ARTIST
    is LibraryUiItem.Entry -> when {
        canTogglePin(item) || item.value.spotifyId == DJ_ENTRY_ID -> RowKind.SHORTCUT
        item.value.isPlaylist -> RowKind.PLAYLIST
        else -> RowKind.ALBUM
    }
}

/** Id of the DJ row that the DJ adds to the Library. */
private const val DJ_ENTRY_ID = "spotishit-dj"

/** The owner name in a playlist subtitle such as "Playlist • Name". */
private fun ownerOf(item: LibraryUiItem.Entry): String =
    item.value.subtitle.substringAfter('•', "").trim()

/**
 * Long-press menu of a Library row, in the layout of the official app's item menu: the row's
 * artwork and name, then the actions that apply to it. Playlists the listener owns can be renamed,
 * described and deleted; other playlists and albums can be removed from the Library; artists can be
 * unfollowed; these rows can be pinned to the top of the Library.
 *
 * Changes are sent to the account through [scope], which outlives the sheet, and shown in the list
 * at once through [viewModel]. [onMessage] receives a short confirmation for the snackbar.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun LibraryItemSheet(
    item: LibraryUiItem,
    accountName: String,
    viewModel: LibraryViewModel,
    navController: NavController,
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
    onReorder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val kind = kindOf(item)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val entry = item as? LibraryUiItem.Entry
    val playlistId = entry?.value?.spotifyId?.takeIf { kind == RowKind.PLAYLIST }

    // Ownership is first guessed from the subtitle, then confirmed from the playlist itself.
    var owned by remember(item.stableKey) {
        mutableStateOf(entry != null && accountName.isNotBlank() && ownerOf(entry).equals(accountName, ignoreCase = true))
    }
    var description by remember(item.stableKey) { mutableStateOf<String?>(null) }
    var ownerName by remember(item.stableKey) { mutableStateOf(entry?.let { ownerOf(it) }.orEmpty()) }
    LaunchedEffect(playlistId) {
        if (playlistId == null) return@LaunchedEffect
        runCatching {
            if (!SpotifyTokenProvider.ensureToken(context.applicationContext)) return@runCatching
            val playlist = async { Spotify.playlist(playlistId).getOrNull() }
            val me = async { Spotify.userId().getOrNull() }
            val details = playlist.await() ?: return@runCatching
            description = details.description.orEmpty()
            details.owner?.displayName?.takeIf { it.isNotBlank() }?.let { ownerName = it }
            val myId = me.await()
            if (!myId.isNullOrBlank() && !details.owner?.id.isNullOrBlank()) owned = details.owner?.id == myId
        }
    }

    // The playlist page's editing tools decide from the same lookup, so a playlist that offers
    // Edit there offers it here too, even when the subtitle does not name the account.
    var role by remember(item.stableKey) { mutableStateOf(playlistId?.let { PlaylistEdit.knownRole(it) }) }
    LaunchedEffect(playlistId, "role") {
        if (playlistId == null) return@LaunchedEffect
        val found = PlaylistEdit.role(context, playlistId)
        role = found
        if (found.canEdit) owned = true
    }
    // Public or private, read with the listener's account; the row appears once it is known.
    var visibility by remember(item.stableKey) { mutableStateOf(playlistId?.let { PlaylistEdit.knownVisibility(it) }) }
    LaunchedEffect(playlistId, "visibility") {
        if (playlistId == null) return@LaunchedEffect
        PlaylistEdit.visibility(context, playlistId)?.let { visibility = it }
    }
    val canEdit = kind == RowKind.PLAYLIST && (owned || role?.canEdit == true)
    val canAdd = kind == RowKind.PLAYLIST && (canEdit || role?.canAdd == true)

    // Opens Add songs or Edit playlist for this row. The playlist's first songs are read first, so
    // Add songs can mark the songs already in it and the cover art editor can offer their artwork.
    fun openEditing(edit: Boolean) {
        val id = playlistId ?: return
        val current = entry ?: return
        onDismiss()
        scope.launch {
            val details = if (description == null) Spotify.playlist(id).getOrNull() else null
            val tracks = Spotify.playlistTracks(id, limit = 50).getOrNull()?.items.orEmpty().mapNotNull { it.track }
            val target = PlaylistEdit.Target(
                id = id,
                name = current.value.name,
                description = description ?: details?.description.orEmpty(),
                cover = current.value.coverUri,
                trackIds = tracks.map { it.id }.filter { it.isNotBlank() },
                artwork = tracks.asSequence()
                    .mapNotNull { track -> track.album?.images?.maxByOrNull { it.width ?: 0 }?.url }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(12)
                    .toList(),
            )
            if (edit) PlaylistEdit.openEdit(target) else PlaylistEdit.openAdd(target)
        }
    }

    var confirmRemove by remember { mutableStateOf(false) }

    if (confirmRemove) {
        val deleting = kind == RowKind.PLAYLIST && canEdit
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            containerColor = ZiroSurfaceRaised,
            title = {
                Text(
                    if (deleting) "Are you sure you want to delete ${item.title}?" else "Unfollow ${item.title}?",
                    color = ZiroTextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = if (deleting) null else ({
                Text(
                    "${item.title} will be removed from Your Library.",
                    color = ZiroTextSecondary,
                )
            }),
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    onDismiss()
                    remove(context, item, kind, viewModel, scope, onMessage, deleting)
                }) { Text(if (deleting) "Delete" else "Unfollow", color = ZiroRed, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Cancel", color = ZiroTextPrimary) }
            },
        )
        return
    }

    com.music.spotui.ui.components.AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZiroSurface,
    ) {
        // The rows scroll when the screen is too short for all of them (car head units).
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 10.dp)) {
            SheetHeader(item, kind, ownerName, canEdit)
            HorizontalDivider(color = ZiroSurfaceRaised)
            Spacer(Modifier.height(6.dp))

            val link = shareLink(item, kind)
            if (link != null) {
                MenuRow(icon = { Icon(Icons.Outlined.Share, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp)) }, label = "Share") {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, link)
                    }
                    context.startActivity(Intent.createChooser(send, "Share"))
                    onDismiss()
                }
            }
            if (canAdd) {
                MenuRow(icon = { Icon(Icons.Filled.Add, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp)) }, label = Lang.t("Add songs")) {
                    openEditing(edit = false)
                }
            }
            if (canEdit) {
                MenuRow(icon = { Icon(Icons.Outlined.Edit, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp)) }, label = Lang.t("Edit playlist")) {
                    openEditing(edit = true)
                }
            }
            if (kind == RowKind.PLAYLIST && playlistId != null && PlaylistEditLogic.offersVisibilityChange(role, visibility)) {
                val makePublic = visibility == PlaylistVisibility.PRIVATE
                MenuRow(
                    icon = {
                        if (makePublic) {
                            GlobeGlyph(Modifier.size(24.dp), ZiroTextPrimary)
                        } else {
                            Icon(Icons.Outlined.Lock, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp))
                        }
                    },
                    label = Lang.t(if (makePublic) "Make public" else "Make private"),
                ) {
                    onDismiss()
                    // The sheet's scope outlives the sheet, so the change finishes after it closes.
                    scope.launch { PlaylistEdit.setPublic(context, playlistId, makePublic) }
                }
            }
            val pinned = isPinnedItem(item)
            MenuRow(
                icon = { DragHandle(ZiroTextPrimary, Modifier.size(26.dp)) },
                label = "Reorder",
                onClick = onReorder,
            )
            if (LibraryPins.canPin(item)) {
                MenuRow(
                    icon = { PinGlyph(Modifier.size(26.dp), if (pinned) AppPalette else ZiroTextPrimary, filled = pinned) },
                    label = (if (pinned) "Unpin " else "Pin ") + when (kind) {
                        RowKind.ARTIST -> "artist"
                        RowKind.ALBUM -> "album"
                        else -> "playlist"
                    },
                ) {
                    LibraryPins.togglePin(context, item)?.let(onMessage)
                    onDismiss()
                }
            }
            if (kind == RowKind.ALBUM && entry != null && entry.value.artists.isNotBlank()) {
                MenuRow(icon = { Icon(Icons.Outlined.Person, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp)) }, label = "Go to artist") {
                    navController.navigate(artistRoute(entry.value.artists.substringBefore(',').trim(), ""))
                    onDismiss()
                }
            }
            when (kind) {
                RowKind.PLAYLIST -> if (canEdit) {
                    MenuRow(icon = { Icon(Icons.Outlined.Delete, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp)) }, label = "Delete playlist") {
                        confirmRemove = true
                    }
                } else {
                    MenuRow(
                        icon = { Icon(Icons.Filled.CheckCircle, null, tint = AppPalette, modifier = Modifier.size(26.dp)) },
                        label = "Remove from Your Library",
                    ) {
                        onDismiss()
                        remove(context, item, kind, viewModel, scope, onMessage, deleting = false)
                    }
                }
                RowKind.ALBUM -> MenuRow(
                    icon = { Icon(Icons.Filled.CheckCircle, null, tint = AppPalette, modifier = Modifier.size(26.dp)) },
                    label = "Remove from Your Library",
                ) {
                    onDismiss()
                    remove(context, item, kind, viewModel, scope, onMessage, deleting = false)
                }
                RowKind.ARTIST -> MenuRow(
                    icon = { Icon(Icons.Outlined.Person, null, tint = ZiroTextPrimary, modifier = Modifier.size(26.dp)) },
                    label = "Unfollow",
                ) { confirmRemove = true }
                RowKind.SHORTCUT -> Unit
            }
            val extensionKind = when (kind) {
                RowKind.PLAYLIST -> "playlist"
                RowKind.ALBUM -> "album"
                RowKind.ARTIST -> "artist"
                RowKind.SHORTCUT -> null
            }
            val extensionId = when (item) {
                is LibraryUiItem.Entry -> item.value.spotifyId
                is LibraryUiItem.Artist -> item.value.id
            }
            if (extensionKind != null && extensionId.isNotBlank()) {
                com.music.spotui.ui.extensions.OrpheonMenuEntries(
                    kind = extensionKind,
                    uri = "spotify:$extensionKind:$extensionId",
                    title = item.title,
                    subtitle = item.subtitle,
                    onDone = onDismiss,
                )
            }
        }
    }
}

/** Removes a row from the Library at once and sends the change to the account. */
private fun remove(
    context: Context,
    item: LibraryUiItem,
    kind: RowKind,
    viewModel: LibraryViewModel,
    scope: CoroutineScope,
    onMessage: (String) -> Unit,
    deleting: Boolean,
) {
    val app = context.applicationContext
    if (!deleting) LibraryPins.forget(app, item.stableKey)
    when (item) {
        is LibraryUiItem.Artist -> {
            viewModel.removeArtistLocally(item.value.id)
            SpotifySync.setArtistFollowed(app, item.value.id, false)
            onMessage("Unfollowed ${item.title}")
        }
        is LibraryUiItem.Entry -> {
            val id = item.value.spotifyId
            if (!deleting) viewModel.removeEntryLocally(id)
            scope.launch {
                // Read before the request: the in-memory library changes only for this account.
                val account = Api.HomeCache.scope(app)
                val ok = SpotifyTokenProvider.ensureToken(app) && when (kind) {
                    RowKind.PLAYLIST -> Spotify.removePlaylist(id).isSuccess
                    else -> Spotify.removeFromLibrary(listOf("spotify:album:$id")).isSuccess
                }
                if (ok) {
                    Api.HomeCache.editLibrary(app, account) { entries -> entries.filterNot { it.spotifyId == id } }
                    if (deleting) {
                        viewModel.removeEntryLocally(id)
                        LibraryPins.forget(app, item.stableKey)
                        showPlaylistDeletedNotice()
                    } else {
                        onMessage("Removed ${item.title} from Your Library")
                    }
                } else {
                    onMessage("Couldn't remove ${item.title}. Try again.")
                    delay(300)
                    viewModel.refresh()
                }
            }
        }
    }
}

private fun shareLink(item: LibraryUiItem, kind: RowKind): String? = when {
    kind == RowKind.SHORTCUT -> null
    item is LibraryUiItem.Artist -> item.value.id.takeIf { it.isNotBlank() }?.let { "https://open.spotify.com/artist/$it" }
    item is LibraryUiItem.Entry -> item.value.spotifyId.let { id ->
        if (kind == RowKind.PLAYLIST) "https://open.spotify.com/playlist/$id" else "https://open.spotify.com/album/$id"
    }
    else -> null
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SheetHeader(item: LibraryUiItem, kind: RowKind, ownerName: String, owned: Boolean) {
    val cover = when (item) {
        is LibraryUiItem.Entry -> item.value.coverUri
        is LibraryUiItem.Artist -> item.value.coverUri
    }
    val subtitle = when (kind) {
        RowKind.PLAYLIST -> buildString {
            if (ownerName.isNotBlank()) append("by ").append(ownerName)
            if (owned) {
                if (isNotEmpty()) append(" • ")
                append("Your playlist")
            }
        }.ifBlank { "Playlist" }
        RowKind.ALBUM -> (item as LibraryUiItem.Entry).value.subtitle
        RowKind.ARTIST -> "Artist"
        RowKind.SHORTCUT -> item.subtitle
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = if (kind == RowKind.ARTIST) CircleShape else RoundedCornerShape(6.dp)
        Box(Modifier.size(58.dp).clip(shape).background(ZiroSurfaceRaised), contentAlignment = Alignment.Center) {
            if (cover.isNotBlank()) {
                GlideImage(model = cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = ZiroTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = ZiroTextSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MenuRow(icon: @Composable () -> Unit, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(20.dp))
        Text(label, color = ZiroTextPrimary, fontSize = 17.sp)
    }
}

/** A globe outline, for the "Make public" action. */
@Composable
private fun GlobeGlyph(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width
        val stroke = Stroke(width = (w * 0.08f).coerceAtLeast(1.2f))
        val r = w * 0.42f
        val c = Offset(w / 2f, size.height / 2f)
        drawCircle(color, r, c, style = stroke)
        // Two meridians and the equator.
        drawOval(color, Offset(c.x - r * 0.45f, c.y - r), androidx.compose.ui.geometry.Size(r * 0.9f, r * 2f), style = stroke)
        drawLine(color, Offset(c.x - r, c.y), Offset(c.x + r, c.y), stroke.width)
        drawLine(color, Offset(c.x, c.y - r), Offset(c.x, c.y + r), stroke.width)
    }
}

/** A push pin, outlined or filled, for the pin and unpin actions and pinned rows. */
@Composable
fun PinGlyph(modifier: Modifier, color: Color, filled: Boolean = true) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = (w * 0.085f).coerceAtLeast(1.2f)
        // The pin leans to the right, like the official pin mark.
        val head = Path().apply {
            moveTo(w * 0.56f, h * 0.08f)
            lineTo(w * 0.92f, h * 0.44f)
            lineTo(w * 0.80f, h * 0.52f)
            lineTo(w * 0.64f, h * 0.50f)
            lineTo(w * 0.50f, h * 0.64f)
            lineTo(w * 0.52f, h * 0.82f)
            lineTo(w * 0.44f, h * 0.88f)
            lineTo(w * 0.12f, h * 0.56f)
            lineTo(w * 0.18f, h * 0.48f)
            lineTo(w * 0.36f, h * 0.50f)
            lineTo(w * 0.50f, h * 0.36f)
            lineTo(w * 0.48f, h * 0.20f)
            close()
        }
        if (filled) drawPath(head, color) else drawPath(head, color, style = Stroke(stroke, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.30f, h * 0.70f), Offset(w * 0.08f, h * 0.92f), stroke * 1.1f, StrokeCap.Round)
    }
}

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

import android.app.Activity
import android.app.RecoverableSecurityException
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.getDownloadedEntries
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.data.preferences.recognitionRevision
import com.music.spotui.di.ArtworkBackfill
import com.music.spotui.di.SongPlayer
import com.music.spotui.downloads.ButtonStyle
import com.music.spotui.downloads.DownloadButton
import com.music.spotui.downloads.DownloadColors
import com.music.spotui.downloads.DownloadDeletion
import com.music.spotui.downloads.DownloadSources
import com.music.spotui.downloads.DownloadText
import com.music.spotui.downloads.GroupDivider
import com.music.spotui.downloads.SourceTally
import com.music.spotui.downloads.ThinBar
import com.music.spotui.downloads.formatBytes
import com.music.spotui.downloads.losslessLine
import com.music.spotui.downloads.sourceLine
import com.music.spotui.local.LocalLibraryStore
import com.music.spotui.stream.DownloadRecognition
import com.music.spotui.stream.DownloadRecognitionRules
import com.music.spotui.stream.Lang
import com.music.spotui.ui.components.BeatReactiveTrackTitle
import com.music.spotui.ui.components.ResilientArtworkImage
import com.music.spotui.ui.navigation.bottomChromeInset
import com.music.spotui.ui.viewmodel.PlayerViewModel
import com.music.spotui.update.AppNotice
import com.music.spotui.update.AppNoticeKind
import com.music.spotui.update.NetworkNoticeStore
import com.music.spotui.update.NetworkSavedSongs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/*
 * The Downloads page. It uses the fixed true-black palette and grouped rows of the Settings
 * screens (SettingsKit), whose layout follows BitChord (GPL-3.0, credited in NOTICE.md): a large
 * title that moves into the top bar on scroll, Play and Shuffle, the songs being saved, a group
 * naming the extension that saved each file (each row filters the list), the songs, and a Manage
 * group. Holding a song, or tapping Select, starts choosing songs to remove; a bar at the bottom
 * removes them after a second tap.
 */

/** The saved songs and their total size on disk. */
private class SavedLibrary(val entries: List<Pair<SongsModel, String>>, val bytes: Long)

/** Filter value for songs saved before sources were recorded. */
private const val EARLIER = "\u0000earlier"

/** The Downloads page: every saved song, which extension saved it, and ways to remove them. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(navController: NavController) {
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Saved songs, read off the main thread and again when the recognised files change, a
    // download finishes or songs are removed. The previous list stays on screen meanwhile.
    val recognitionRev = recognitionRevision().collectAsState().value
    var reload by remember { mutableIntStateOf(0) }
    val library by produceState<SavedLibrary?>(null, recognitionRev, reload) {
        value = withContext(Dispatchers.IO) {
            val entries = getDownloadedEntries(context)
            SavedLibrary(entries, entries.sumOf { File(it.second).let { f -> if (f.isFile) f.length() else 0L } })
        }
    }
    val downloads = library?.entries.orEmpty()
    val localCovers by produceState(emptyMap<String, String>(), downloads) {
        val entries = downloads
        value = withContext(Dispatchers.IO) {
            val history by lazy { getListeningHistory(context) }
            buildMap {
                for ((song, path) in entries) {
                    ensureActive()
                    if (song.coverUri.isBlank()) {
                        ArtworkBackfill.localDownloadCover(context, song, path) { history }?.let { put(path, it) }
                    }
                }
            }
        }
    }
    // Which source saved each file, read again when a record or a file check arrives.
    val sourcesRevision = DownloadSources.revision.intValue
    val sources by produceState(emptyMap<String, DownloadSources.Source>(), sourcesRevision) {
        value = withContext(Dispatchers.IO) { DownloadSources.all(context) }
    }
    var inProgress by remember { mutableStateOf(SongPlayer.downloadingSnapshot()) }
    LaunchedEffect(Unit) {
        DownloadRecognition.ensureStarted(context)
        while (true) {
            val snap = SongPlayer.downloadingSnapshot()
            // A download leaving the list means it finished, so the saved list is read again.
            if (snap.size != inProgress.size) reload++
            inProgress = snap
            com.music.spotui.ui.components.visibleDelay(400)
        }
    }

    val tally = remember(downloads, sources) { SourceTally.of(downloads.map { it.first.url }, sources) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = remember(downloads, sources, filter) {
        when (val f = filter) {
            null -> downloads
            EARLIER -> downloads.filter { sources[it.first.url] == null }
            else -> downloads.filter { sources[it.first.url]?.name == f }
        }
    }
    // A filter whose songs were all removed falls back to every download.
    LaunchedEffect(shown.isEmpty(), filter) { if (shown.isEmpty() && filter != null && downloads.isNotEmpty()) filter = null }
    val shownSongs = remember(shown) { shown.map { it.first } }

    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var removing by remember { mutableStateOf(false) }
    fun endSelection() {
        selecting = false
        selected.clear()
    }
    BackHandler(enabled = selecting) { endSelection() }

    fun removeSongs(targets: List<DownloadDeletion.Target>, after: () -> Unit = {}) {
        if (removing || targets.isEmpty()) return
        removing = true
        DownloadDeletion.remove(context, { targets.filterNot { it.path.startsWith("content://") } }) { removed ->
            removing = false
            reload++
            after()
            AppNotice.show(
                if (removed == 0) Lang.t("No downloads removed")
                else if (removed == 1) Lang.t("Removed 1 download")
                else Lang.t("Removed {} downloads").replace("{}", removed.toString()),
                if (removed == 0) AppNoticeKind.INFO else AppNoticeKind.SUCCESS,
            )
        }
    }

    // ── Duplicate finder (unchanged behaviour, restyled dialog) ──
    var scanningDuplicates by remember { mutableStateOf(false) }
    var duplicateGroups by remember { mutableStateOf<List<DownloadRecognitionRules.DuplicateGroup>?>(null) }
    var pendingRemoveGroups by remember { mutableStateOf<List<DownloadRecognitionRules.DuplicateGroup>>(emptyList()) }
    var pendingApi29Uris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    fun finishConfirmedDuplicateRemoval(groups: List<DownloadRecognitionRules.DuplicateGroup>) {
        val extras = groups.flatMap { it.remove }
        scope.launch {
            withContext(Dispatchers.IO) {
                DownloadRecognition.deleteConfirmedPrivateDuplicates(extras)
                DownloadRecognition.onDuplicatesDeleted(context, groups)
            }
            reload++
            pendingRemoveGroups = emptyList()
            pendingApi29Uris = emptyList()
            duplicateGroups = null
            AppNotice.success(Lang.t("Removed duplicates"))
        }
    }

    lateinit var processApi29Queue: (List<Uri>, List<DownloadRecognitionRules.DuplicateGroup>) -> Unit
    val deleteRequestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            pendingRemoveGroups = emptyList()
            pendingApi29Uris = emptyList()
            AppNotice.show(Lang.t("No duplicates removed"), AppNoticeKind.INFO)
            return@rememberLauncherForActivityResult
        }
        val activeGroups = pendingRemoveGroups
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            finishConfirmedDuplicateRemoval(activeGroups)
        } else {
            val currentUris = pendingApi29Uris
            val head = currentUris.firstOrNull()
            val tail = if (currentUris.size > 1) currentUris.drop(1) else emptyList()
            scope.launch {
                if (head != null) {
                    withContext(Dispatchers.IO) { runCatching { context.contentResolver.delete(head, null, null) } }
                }
                if (tail.isEmpty()) finishConfirmedDuplicateRemoval(activeGroups) else processApi29Queue(tail, activeGroups)
            }
        }
    }

    processApi29Queue = { uris, groups ->
        scope.launch {
            var idx = 0
            while (idx < uris.size) {
                val uri = uris[idx]
                val recoverable = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.delete(uri, null, null)
                        null
                    } catch (sec: RecoverableSecurityException) {
                        sec
                    } catch (_: Throwable) {
                        null
                    }
                }
                if (recoverable != null) {
                    pendingApi29Uris = uris.subList(idx, uris.size)
                    deleteRequestLauncher.launch(IntentSenderRequest.Builder(recoverable.userAction.actionIntent.intentSender).build())
                    return@launch
                }
                idx++
            }
            finishConfirmedDuplicateRemoval(groups)
        }
    }

    fun startDuplicateScan() {
        if (scanningDuplicates) return
        scanningDuplicates = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { DownloadRecognition.scanDuplicates(context) }
            // An empty result needs no decision, so it is reported on the notice pill.
            if (found.isEmpty()) {
                duplicateGroups = null
                AppNotice.show(Lang.t("No duplicate downloads found"), AppNoticeKind.SUCCESS)
            } else {
                duplicateGroups = found
            }
            scanningDuplicates = false
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startDuplicateScan()
        else AppNotice.show(Lang.t("Permission needed to inspect saved audio files"), AppNoticeKind.INFO)
    }

    fun requestConfirmedDelete(groups: List<DownloadRecognitionRules.DuplicateGroup>) {
        if (groups.isEmpty()) {
            duplicateGroups = null
            return
        }
        val uris = DownloadRecognition.externalDeleteUris(groups.flatMap { it.remove })
        if (uris.isEmpty()) {
            finishConfirmedDuplicateRemoval(groups)
            return
        }
        pendingRemoveGroups = groups
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, uris)
            deleteRequestLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
        } else {
            processApi29Queue(uris, groups)
        }
    }

    duplicateGroups?.let { groups -> DuplicateDialog(groups, onDismiss = { duplicateGroups = null }, onRemove = { requestConfirmedDelete(groups) }) }

    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    menuSong?.let { sel ->
        com.music.spotui.ui.components.SongOptionsSheet(
            song = sel,
            navController = navController,
            context = context,
            onDismiss = {
                menuSong = null
                reload++
            },
        )
    }

    fun coverOf(song: SongsModel, path: String): String = song.coverUri.ifBlank {
        localCovers[path].orEmpty().ifBlank {
            if (song.id == playerViewModel.currentSongId.value) playerViewModel.currentSongCoverUri.value else ""
        }
    }

    fun playFrom(index: Int) {
        val (song, path) = shown.getOrNull(index) ?: return
        playerViewModel.updateQueue(shownSongs)
        SongPlayer.playSong(song.url, context)
        playerViewModel.updateSongState(coverOf(song, path), song.title, song.singer, true, song.id, index, "Downloaded")
    }

    fun shufflePlay() {
        val first = playerViewModel.startShuffled(shownSongs) ?: return
        val path = shown.firstOrNull { it.first.id == first.id }?.second.orEmpty()
        SongPlayer.playSong(first.url, context)
        playerViewModel.updateSongState(coverOf(first, path), first.title, first.singer, true, first.id, 0, "Downloaded")
    }

    val connection by NetworkNoticeStore.state.collectAsState()
    var loadingSavedQueue by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val collapsed by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                listState.firstVisibleItemScrollOffset > with(density) { 46.dp.toPx() }
        }
    }
    val bottomInset = bottomChromeInset()

    Box(Modifier.fillMaxSize().background(DownloadColors.Background)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomInset + if (selecting) 84.dp else 24.dp),
        ) {
            item(key = "title") {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 52.dp, start = 20.dp, end = 20.dp)) {
                    DownloadText("Downloads", 34.sp, weight = FontWeight.Bold)
                    val loaded = library
                    if (loaded != null && downloads.isNotEmpty()) {
                        val count = if (downloads.size == 1) Lang.t("1 song") else Lang.t("{} songs").replace("{}", downloads.size.toString())
                        DownloadText(
                            "$count · ${formatBytes(loaded.bytes)} · ${Lang.t("on this phone")}",
                            14.sp,
                            color = DownloadColors.Muted,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            if (shown.isNotEmpty()) {
                item(key = "play") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DownloadButton("Play", ButtonStyle.PRIMARY, Modifier.weight(1f), enabled = !selecting) { playFrom(0) }
                        DownloadButton("Shuffle", ButtonStyle.SECONDARY, Modifier.weight(1f), enabled = !selecting) { shufflePlay() }
                    }
                }
            } else if (library != null && connection.hasSavedSongs) {
                item(key = "play-saved") {
                    DownloadButton(
                        if (loadingSavedQueue) "Checking…" else "Play songs saved for offline",
                        ButtonStyle.SECONDARY,
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp),
                        enabled = !loadingSavedQueue,
                    ) {
                        loadingSavedQueue = true
                        scope.launch {
                            try {
                                NetworkSavedSongs.playSavedSongs(context, playerViewModel)
                            } finally {
                                loadingSavedQueue = false
                            }
                        }
                    }
                }
            }

            if (inProgress.isNotEmpty()) {
                item(key = "downloading-header") { GroupHeader("Downloading") }
                itemsIndexed(inProgress, key = { _, it -> "dl:" + it.first.url }) { index, (song, pct) ->
                    Box(Modifier.groupCell(index == 0, index == inProgress.lastIndex)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            ResilientArtworkImage(
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)),
                                url = song.coverUri,
                                compact = true,
                            )
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                DownloadText(song.title, 15.sp, weight = FontWeight.Medium)
                                Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ThinBar(pct.coerceIn(0, 100) / 100f, Modifier.weight(1f))
                                    DownloadText(
                                        if (pct in 1..100) "$pct%" else Lang.t("Starting"),
                                        12.sp,
                                        color = DownloadColors.Muted,
                                        modifier = Modifier.padding(start = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (index != inProgress.lastIndex) Box(Modifier.padding(horizontal = 16.dp).background(DownloadColors.Group)) { GroupDivider(68.dp) }
                }
            }

            if (!tally.isEmpty) {
                item(key = "sources-header") { GroupHeader("Saved by") }
                val rows = buildList {
                    add(Triple<String?, String, Int>(null, Lang.t("All downloads"), downloads.size))
                    tally.bySource.forEach { (name, count) -> add(Triple(name, name, count)) }
                    if (tally.unknown > 0) add(Triple(EARLIER, Lang.t("Earlier"), tally.unknown))
                }
                itemsIndexed(rows, key = { _, it -> "src:" + (it.first ?: "all") }) { index, (value, label, count) ->
                    val detail = when (value) {
                        null -> null
                        EARLIER -> Lang.t("Saved before sources were recorded")
                        else -> sourceDetail(value, downloads, sources)
                    }
                    FilterRow(
                        label = label,
                        detail = detail,
                        count = count,
                        selected = filter == value,
                        first = index == 0,
                        last = index == rows.lastIndex,
                    ) {
                        filter = value
                        endSelection()
                    }
                }
                if (tally.lossless > 0 || tally.lossy > 0) {
                    item(key = "sources-note") {
                        DownloadText(
                            losslessLine(tally),
                            12.5.sp,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                        )
                    }
                }
            }

            if (shown.isNotEmpty()) {
                item(key = "songs-header") {
                    val title = when (val f = filter) {
                        null -> Lang.t("Songs")
                        EARLIER -> Lang.t("Earlier")
                        else -> f
                    }
                    GroupHeader(title)
                }
                itemsIndexed(shown, key = { _, it -> "song:" + it.second }) { index, (song, path) ->
                    val isSelected = path in selected
                    SongRow(
                        song = song,
                        cover = coverOf(song, path),
                        source = sources[song.url],
                        path = path,
                        isCurrent = song.id == playerViewModel.currentSongId.value,
                        isPlaying = playerViewModel.currentSongPlayingState.value,
                        selecting = selecting,
                        selected = isSelected,
                        first = index == 0,
                        last = index == shown.lastIndex,
                        onClick = {
                            if (selecting) {
                                if (isSelected) selected.remove(path) else selected.add(path)
                            } else {
                                playFrom(index)
                            }
                        },
                        onLongClick = {
                            if (!selecting) selecting = true
                            if (!isSelected) selected.add(path)
                        },
                        onMore = { menuSong = song },
                    )
                }
            }

            if (library != null && downloads.isEmpty() && inProgress.isEmpty()) {
                item(key = "empty") { EmptyDownloads() }
            }

            if (library != null) {
                item(key = "manage") {
                    Column {
                        GroupHeader("Manage")
                        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(DownloadColors.Group)) {
                            ActionRow(
                                title = if (scanningDuplicates) "Looking for duplicates…" else "Find duplicate downloads",
                                detail = "Keeps the best copy of each song",
                                color = DownloadColors.Text,
                                enabled = !scanningDuplicates,
                            ) {
                                if (LocalLibraryStore.hasAudioPermission(context)) startDuplicateScan()
                                else audioPermissionLauncher.launch(LocalLibraryStore.audioPermission())
                            }
                            if (downloads.isNotEmpty()) {
                                GroupDivider(16.dp)
                                ConfirmActionRow(
                                    title = "Delete all downloads",
                                    confirm = Lang.t("Tap again to delete {} songs").replace("{}", downloads.size.toString()),
                                    busy = removing,
                                ) {
                                    removeSongs(downloads.map { DownloadDeletion.Target(it.first, it.second) }) { endSelection() }
                                }
                            }
                        }
                        DownloadText(
                            "Removing a download deletes the file from this phone. Your playlists and Liked Songs stay as they are.",
                            12.5.sp,
                            color = DownloadColors.Muted,
                            maxLines = 3,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                        )
                    }
                }
            }
        }

        TopBar(
            collapsed = collapsed,
            selecting = selecting,
            canSelect = shown.isNotEmpty(),
            onBack = { if (selecting) endSelection() else navController.navigateUp() },
            onSelect = { if (selecting) endSelection() else selecting = true },
        )

        AnimatedVisibility(
            visible = selecting,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset - 4.dp),
            enter = slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(160)),
        ) {
            SelectionBar(
                count = selected.size,
                allSelected = selected.size == shown.size && shown.isNotEmpty(),
                busy = removing,
                onSelectAll = {
                    if (selected.size == shown.size) {
                        selected.clear()
                    } else {
                        selected.clear()
                        selected.addAll(shown.map { it.second })
                    }
                },
                onDelete = {
                    val chosen = selected.toSet()
                    removeSongs(shown.filter { it.second in chosen }.map { DownloadDeletion.Target(it.first, it.second) }) { endSelection() }
                },
                onCancel = { endSelection() },
            )
        }
    }
}

/** "SpotiFLAC" source detail: how many of its files are lossless, for example "12 lossless · 2 lossy". */
private fun sourceDetail(
    name: String,
    downloads: List<Pair<SongsModel, String>>,
    sources: Map<String, DownloadSources.Source>,
): String? {
    var lossless = 0
    var lossy = 0
    for ((song, _) in downloads) {
        val source = sources[song.url] ?: continue
        if (source.name != name) continue
        if (source.trueLossless) lossless++ else lossy++
    }
    return when {
        lossless > 0 && lossy > 0 -> "$lossless ${Lang.t("lossless")} · $lossy ${Lang.t("lossy")}"
        lossless > 0 -> Lang.t("Lossless")
        lossy > 0 -> Lang.t("Lossy")
        else -> null
    }
}

/** One cell of a rounded group in the list: the top cell rounds its top corners, the last its bottom. */
private fun Modifier.groupCell(first: Boolean, last: Boolean): Modifier {
    val r = 12.dp
    val shape = RoundedCornerShape(
        topStart = if (first) r else 0.dp,
        topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp,
        bottomEnd = if (last) r else 0.dp,
    )
    return this.fillMaxWidth().padding(horizontal = 16.dp).clip(shape).background(DownloadColors.Group)
}

/** A heading in small capitals above a group, with an optional green action on the right. */
@Composable
private fun GroupHeader(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 26.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadText(Lang.t(text).uppercase(), 12.5.sp, color = DownloadColors.Muted, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (action != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                DownloadText(Lang.t(action), 14.sp, color = DownloadColors.Accent, weight = FontWeight.SemiBold)
            }
        }
    }
}

/** The pinned top bar: back, the title once the large title has scrolled away, and Select or Done. */
@Composable
private fun TopBar(
    collapsed: Boolean,
    selecting: Boolean,
    canSelect: Boolean,
    onBack: () -> Unit,
    onSelect: () -> Unit,
) {
    val fill by animateFloatAsState(if (collapsed || selecting) 1f else 0f, tween(180), label = "top bar")
    Column(Modifier.fillMaxWidth().background(DownloadColors.Background.copy(alpha = fill))) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().height(48.dp)) {
            Row(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = Lang.t(if (selecting) "Cancel" else "Back") }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!selecting) {
                    Canvas(Modifier.size(20.dp)) { drawBackChevron(DownloadColors.Accent) }
                    DownloadText("Back", 16.sp, color = DownloadColors.Accent, modifier = Modifier.padding(start = 2.dp))
                } else {
                    DownloadText("Cancel", 16.sp, color = DownloadColors.Accent, modifier = Modifier.padding(start = 6.dp))
                }
            }
            // The count is shown in the selection bar at the bottom, so the title stays fixed.
            val title = Lang.t(if (selecting) "Select songs" else "Downloads")
            DownloadText(
                title,
                16.sp,
                weight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).alpha(if (selecting) 1f else fill),
            )
            if (canSelect || selecting) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onSelect)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    DownloadText(if (selecting) "Done" else "Select", 16.sp, color = DownloadColors.Accent, weight = if (selecting) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(0.6.dp).alpha(fill).background(DownloadColors.Line))
    }
}

/** A row of the "Saved by" group: a source with its song count; the chosen one has a check mark. */
@Composable
private fun FilterRow(
    label: String,
    detail: String?,
    count: Int,
    selected: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(Modifier.groupCell(first, last).background(if (pressed) DownloadColors.Raised else Color.Transparent)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(interactionSource = source, indication = null, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = if (detail == null) 13.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                if (selected) Canvas(Modifier.size(16.dp)) { drawCheck(DownloadColors.Accent) }
            }
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                DownloadText(label, 16.sp)
                if (detail != null) DownloadText(detail, 12.5.sp, color = DownloadColors.Muted, modifier = Modifier.padding(top = 1.dp))
            }
            DownloadText(count.toString(), 15.sp, color = DownloadColors.Muted)
        }
        if (!last) GroupDivider(48.dp)
    }
}

/** A saved song: cover, title, artist and the source line; a check circle while choosing songs. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(
    song: SongsModel,
    cover: String,
    source: DownloadSources.Source?,
    path: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    selecting: Boolean,
    selected: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tint by animateColorAsState(
        when {
            pressed -> DownloadColors.Raised
            selected -> DownloadColors.Accent.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        tween(140),
        label = "row",
    )
    val line: AnnotatedString? = remember(source, path) {
        if (source != null) sourceLine(source)
        else DownloadSources.formatOfFile(path)?.let { AnnotatedString(it.first) }
    }
    Column(Modifier.groupCell(first, last).background(tint)) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = selecting,
                enter = fadeIn(tween(160)) + scaleIn(tween(200), initialScale = 0.6f),
                exit = fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.6f),
            ) {
                Box(Modifier.padding(end = 12.dp)) { CheckCircle(selected) }
            }
            ResilientArtworkImage(
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                url = cover,
                compact = true,
            )
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                BeatReactiveTrackTitle(
                    text = song.title,
                    songId = song.id,
                    subtitle = null,
                    isCurrent = isCurrent,
                    isPlaying = isPlaying,
                    color = if (isCurrent) DownloadColors.Accent else DownloadColors.Text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    playingColor = DownloadColors.Accent,
                    maxLines = 1,
                )
                if (song.singer.isNotBlank()) {
                    DownloadText(song.singer, 13.sp, color = DownloadColors.Muted, modifier = Modifier.padding(top = 1.dp))
                }
                if (line != null) DownloadText(line, 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (!selecting) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onMore)
                        .semantics { contentDescription = Lang.t("More options") },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(18.dp)) { drawMoreDots(DownloadColors.Muted) }
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
        if (!last) GroupDivider(if (selecting) 104.dp else 72.dp)
    }
}

/** The round check of a song row while choosing songs: an empty ring, or a green disc with a tick. */
@Composable
private fun CheckCircle(checked: Boolean) {
    val fill by animateColorAsState(if (checked) DownloadColors.Accent else Color.Transparent, tween(140), label = "check")
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.6.dp, if (checked) DownloadColors.Accent else DownloadColors.Faint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Canvas(Modifier.size(13.dp)) { drawCheck(Color.Black, stroke = size.minDimension * 0.17f) }
    }
}

/** A row of the Manage group that runs an action. */
@Composable
private fun ActionRow(title: String, detail: String?, color: Color, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) DownloadColors.Raised else Color.Transparent)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        DownloadText(title, 16.sp, color = color.copy(alpha = if (enabled) 1f else 0.6f))
        if (detail != null) DownloadText(detail, 12.5.sp, color = DownloadColors.Muted, modifier = Modifier.padding(top = 1.dp))
    }
}

/**
 * A red row that asks for a second tap: the first tap changes its text to [confirm] for four
 * seconds, and a second tap in that time runs [onConfirm].
 */
@Composable
private fun ConfirmActionRow(title: String, confirm: String, busy: Boolean, onConfirm: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(4_000)
            armed = false
        }
    }
    val text = when {
        busy -> Lang.t("Removing…")
        armed -> confirm
        else -> Lang.t(title)
    }
    ActionRow(title = text, detail = null, color = DownloadColors.Danger, enabled = !busy) {
        if (armed) {
            armed = false
            onConfirm()
        } else {
            armed = true
        }
    }
}

/** The floating bar shown while choosing songs: Select all, the count, and Delete (two taps). */
@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    busy: Boolean,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed, count) {
        if (armed) {
            delay(4_000)
            armed = false
        }
    }
    LaunchedEffect(count) { if (count == 0) armed = false }
    val deleteFill by animateColorAsState(if (armed) DownloadColors.Danger else Color.Transparent, tween(160), label = "delete")
    Row(
        Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(DownloadColors.Group)
            .border(0.8.dp, DownloadColors.Line, RoundedCornerShape(16.dp))
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarAction(if (allSelected) "Select none" else "Select all", DownloadColors.Accent, onClick = onSelectAll)
        DownloadText(
            when {
                busy -> Lang.t("Removing…")
                count == 1 -> Lang.t("1 selected")
                else -> Lang.t("{} selected").replace("{}", count.toString())
            },
            14.sp,
            color = DownloadColors.Text,
            weight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        Box(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(deleteFill)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = count > 0 && !busy,
                    role = Role.Button,
                ) {
                    if (armed) {
                        armed = false
                        onDelete()
                    } else {
                        armed = true
                    }
                }
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            DownloadText(
                if (armed) Lang.t("Delete {}?").replace("{}", count.toString()) else Lang.t("Delete"),
                15.sp,
                color = when {
                    armed -> Color.White
                    count > 0 && !busy -> DownloadColors.Danger
                    else -> DownloadColors.Faint
                },
                weight = FontWeight.SemiBold,
            )
        }
        Box(
            Modifier
                .padding(start = 2.dp)
                .size(40.dp)
                .clip(CircleShape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onCancel)
                .semantics { contentDescription = Lang.t("Cancel") },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(12.dp)) { drawCross(DownloadColors.Muted) }
        }
    }
}

/** A green or grey text button inside the selection bar. */
@Composable
private fun BarAction(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        DownloadText(text, 15.sp, color = color, weight = FontWeight.SemiBold)
    }
}

/** Shown when nothing is saved: a download glyph and where to start. */
@Composable
private fun EmptyDownloads() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(DownloadColors.Group), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(30.dp)) { drawDownloadGlyph(DownloadColors.Accent) }
        }
        DownloadText("No downloads yet", 20.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
        DownloadText(
            "Open a playlist or an album and tap the download button. Saved songs play without a connection.",
            14.sp,
            color = DownloadColors.Muted,
            maxLines = 3,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** The duplicate finder's result: what is kept and removed in each group, in the page's colours. */
@Composable
private fun DuplicateDialog(
    groups: List<DownloadRecognitionRules.DuplicateGroup>,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
) {
    val totalRemove = groups.sumOf { it.remove.size }
    val totalReclaim = groups.sumOf { it.reclaimBytes }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DownloadColors.Group,
        shape = RoundedCornerShape(16.dp),
        title = { DownloadText("Duplicate downloads", 18.sp, weight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DownloadText(
                    "${groups.size} ${Lang.t("songs")} · $totalRemove ${Lang.t("extra files")} · ${formatBytes(totalReclaim)}",
                    13.sp,
                    color = DownloadColors.Muted,
                )
                groups.forEach { group ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DownloadColors.Raised).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        DownloadText(
                            if (group.displayArtist.isNotBlank()) "${group.displayTitle} — ${group.displayArtist}" else group.displayTitle,
                            14.sp,
                            weight = FontWeight.SemiBold,
                            maxLines = 2,
                        )
                        DownloadText(
                            "${Lang.t("Keep")}: ${group.keep.fileName} (${formatBytes(group.keep.fileSizeBytes)}${qualityOf(group.keep)})",
                            12.sp,
                            color = DownloadColors.Accent,
                            maxLines = 2,
                        )
                        group.remove.forEach { extra ->
                            DownloadText(
                                "${Lang.t("Remove")}: ${extra.fileName} (${formatBytes(extra.fileSizeBytes)}${qualityOf(extra)})",
                                12.sp,
                                color = DownloadColors.Danger,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRemove) {
                Text(
                    "${Lang.t("Remove duplicates")} ($totalRemove · ${formatBytes(totalReclaim)})",
                    color = DownloadColors.Danger,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(Lang.t("Cancel"), color = DownloadColors.Muted) }
        },
    )
}

/** ", Lossless", ", 256 kbps" and the folder of a file found by the duplicate finder. */
private fun qualityOf(file: DownloadRecognitionRules.AudioCandidate): String {
    val quality = when {
        file.lossless -> Lang.t("Lossless")
        file.effectiveBitrateBps() > 0L -> "${file.effectiveBitrateBps() / 1000L} kbps"
        else -> ""
    }
    return (if (quality.isNotEmpty()) ", $quality" else "") + (if (file.folderName.isNotEmpty()) ", ${file.folderName}" else "")
}

private fun DrawScope.drawBackChevron(color: Color) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.62f, h * 0.16f)
        lineTo(w * 0.28f, h * 0.5f)
        lineTo(w * 0.62f, h * 0.84f)
    }
    drawPath(path, color, style = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawCheck(color: Color, stroke: Float = size.minDimension * 0.14f) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.12f, h * 0.54f)
        lineTo(w * 0.40f, h * 0.80f)
        lineTo(w * 0.90f, h * 0.22f)
    }
    drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawMoreDots(color: Color) {
    val r = size.minDimension * 0.09f
    val y = size.height / 2f
    for (x in listOf(0.18f, 0.5f, 0.82f)) drawCircle(color, r, Offset(size.width * x, y))
}

private fun DrawScope.drawCross(color: Color) {
    val s = size.minDimension
    val stroke = s * 0.16f
    drawLine(color, Offset(0f, 0f), Offset(s, s), stroke, StrokeCap.Round)
    drawLine(color, Offset(s, 0f), Offset(0f, s), stroke, StrokeCap.Round)
}

private fun DrawScope.drawDownloadGlyph(color: Color) {
    val w = size.width
    val h = size.height
    val stroke = w * 0.1f
    drawLine(color, Offset(w * 0.5f, h * 0.08f), Offset(w * 0.5f, h * 0.66f), stroke, StrokeCap.Round)
    val head = Path().apply {
        moveTo(w * 0.24f, h * 0.42f)
        lineTo(w * 0.5f, h * 0.68f)
        lineTo(w * 0.76f, h * 0.42f)
    }
    drawPath(head, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(color, Offset(w * 0.16f, h * 0.9f), Offset(w * 0.84f, h * 0.9f), stroke, StrokeCap.Round)
}

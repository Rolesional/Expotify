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

import android.os.Build
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.stream.Lang

/**
 * The preview reel: songs the listener has not saved yet, one per screen. Each plays its
 * 30-second preview clip over the song's Canvas video, or over its cover when it has none.
 * Swipe up for the next song; tap to pause; the heart saves the song to Liked Songs and Play
 * starts the whole song.
 */
@Composable
fun PreviewScreen(navController: NavController) {
    val vm: PreviewViewModel = hiltViewModel()
    LaunchedEffect(Unit) { vm.start() }
    val page by vm.page.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> vm.setHidden(true)
                Lifecycle.Event.ON_START -> vm.setHidden(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val current = page) {
            PreviewViewModel.Page.Loading -> Centered {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(16.dp))
                Text(Lang.t("Finding songs for you…"), color = Color(0xFFB3B3B3), fontSize = 14.sp)
            }
            is PreviewViewModel.Page.Failed -> Centered {
                Text(Lang.t(current.message), color = Color(0xFFB3B3B3), fontSize = 15.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Text(
                    Lang.t("Try again"),
                    color = Color.Black,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).clickable { vm.retry() }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
            is PreviewViewModel.Page.Ready -> Reel(vm, current.songs, onPlayed = { navController.navigateUp() })
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.statusBarsPadding().padding(12.dp, 8.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = Lang.t("Back"),
                tint = Color.White,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable { navController.navigateUp() }.padding(8.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(Lang.t("Previews"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(32.dp),
    ) { content() }
}

@Composable
private fun Reel(vm: PreviewViewModel, songs: List<SongsModel>, onPlayed: () -> Unit) {
    val pager = rememberPagerState { songs.size }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { vm.show(it) }
    }
    val clips by vm.clips.collectAsState()
    val canvas by vm.canvas.collectAsState()
    val liked by vm.liked.collectAsState()
    val playing by vm.playing.collectAsState()
    VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
        val song = songs.getOrNull(index) ?: return@VerticalPager
        val onScreen = index == pager.settledPage
        Slide(
            song = song,
            clip = clips[song.spotifyTrackId],
            canvasUrl = canvas[song.spotifyTrackId].takeIf { onScreen },
            liked = song.spotifyTrackId in liked,
            playing = playing || !onScreen,
            progress = if (onScreen) vm.progress else null,
            onTap = { if (onScreen) vm.togglePlaying() },
            onLike = { vm.like(song) },
            onPlay = {
                vm.playFull(song)
                onPlayed()
            },
        )
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun Slide(
    song: SongsModel,
    clip: PreviewViewModel.ClipState?,
    canvasUrl: String?,
    liked: Boolean,
    playing: Boolean,
    progress: kotlinx.coroutines.flow.StateFlow<Float>?,
    onTap: () -> Unit,
    onLike: () -> Unit,
    onPlay: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap),
    ) {
        // The cover, blurred and darkened, fills the screen behind everything.
        if (song.coverUri.isNotBlank()) {
            GlideImage(
                model = song.coverUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(
                    if (Build.VERSION.SDK_INT >= 31) Modifier.blur(60.dp, BlurredEdgeTreatment.Rectangle) else Modifier,
                ),
            )
        }
        Box(Modifier.fillMaxSize().background(Color(0x99000000)))
        if (canvasUrl != null) {
            CanvasVideo(canvasUrl)
        } else {
            GlideImage(
                model = song.coverUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 36.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .shadow(24.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp)),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xE6000000)),
            ),
        )
        AnimatedVisibility(
            visible = !playing,
            enter = fadeIn() + scaleIn(initialScale = 0.7f),
            exit = fadeOut() + scaleOut(targetScale = 1.2f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(84.dp).clip(CircleShape).background(Color(0x66000000)),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = Lang.t("Play preview"), tint = Color.White, modifier = Modifier.size(52.dp))
            }
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().navigationBarsPadding().padding(20.dp, 0.dp, 12.dp, 28.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(song.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(song.singer, color = Color(0xFFE0E0E0), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                val label = when (clip) {
                    is PreviewViewModel.ClipState.Found -> Lang.t("Preview from {}").replace("{}", clip.clip.source)
                    PreviewViewModel.ClipState.Missing -> Lang.t("No preview for this song")
                    else -> Lang.t("Finding the preview…")
                }
                Text(label, color = Color(0xFF9E9E9E), fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                ProgressLine(progress)
            }
            Spacer(Modifier.width(16.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                val pop by animateFloatAsState(if (liked) 1f else 0f, spring(dampingRatio = 0.35f, stiffness = 500f), label = "like")
                SideButton(
                    label = if (liked) Lang.t("Saved") else Lang.t("Save"),
                    onClick = onLike,
                ) {
                    Icon(
                        if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = null,
                        tint = if (liked) Color(0xFF1ED760) else Color.White,
                        modifier = Modifier.size(30.dp).scale(1f + 0.25f * pop),
                    )
                }
                SideButton(label = Lang.t("Play song"), onClick = onPlay) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.White)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SideButton(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(6.dp),
    ) {
        icon()
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProgressLine(progress: kotlinx.coroutines.flow.StateFlow<Float>?) {
    val value = progress?.collectAsState()?.value ?: 0f
    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33FFFFFF))) {
        Box(Modifier.fillMaxWidth(value).height(3.dp).background(Color.White))
    }
}

/** The song's Canvas: a short silent video that loops behind the reel's text. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun CanvasVideo(url: String) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                this.player = player
            }
        },
        update = { it.player = player },
        modifier = Modifier.fillMaxSize(),
    )
}

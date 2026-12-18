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

package com.music.spotui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.music.spotui.data.entity.AccountModel
import com.music.spotui.extensions.ExtensionEvent
import com.music.spotui.extensions.ExtensionEvents
import com.music.spotui.extensions.ExtensionOverlays
import com.music.spotui.extensions.ExternalInstallState
import com.music.spotui.stream.Lang
import com.music.spotui.ui.components.HomeEntryCornerTrace
import com.music.spotui.ui.components.SpotuiProfileHub
import com.music.spotui.ui.extensions.ExtensionInstallSheet
import com.music.spotui.ui.extensions.ExtensionsViewModel
import com.music.spotui.ui.extensions.langFormat
import com.music.spotui.ui.navigation.BottomChromeState
import com.music.spotui.ui.navigation.LocalBottomChrome
import com.music.spotui.ui.navigation.MainBottomNavigation
import com.music.spotui.ui.navigation.MainNavigationRail
import com.music.spotui.ui.navigation.sideRailLayout
import com.music.spotui.ui.navigation.MyNavHost
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.bottomChromeInset
import com.music.spotui.ui.navigation.extensionDetailRoute
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.theme.ZiroSurfaceRaised
import com.music.spotui.ui.theme.ZiroTextPrimary
import com.music.spotui.ui.widget.WidgetLinks
import com.music.spotui.update.LocalNoticePill
import com.music.spotui.update.NoticePill
import com.music.spotui.update.rememberNoticePillState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/** Screens on which Vibes particles and decorations are never drawn. */
private val VIBE_FREE_ROUTES = setOf(
    Routes.Login.route,
    Routes.Onboarding.route,
    Routes.Setup.route,
    Routes.Permissions.route,
)

/**
 * Root content of the main activity.
 *
 * The navigation shell owns the bottom bars and the app content. The account
 * panel opens over that content and pushes it to the right; navigating to
 * another destination closes the panel.
 */

/**
 * Root of the Compose UI. [widgetIntent] is the launch or new intent of MainActivity when it came
 * from a home screen widget; the matching screen is opened once, after the navigation graph exists.
 */
@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun App(
    widgetIntent: Intent? = null,
    extensionsRoute: String? = null,
    onExtensionsRouteConsumed: () -> Unit = {},
    externalExtensionIntent: Intent? = null,
    onExternalExtensionIntentConsumed: () -> Unit = {},
    tvPairUri: String? = null,
    onTvPairUriConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val bottomBarState = rememberSaveable { mutableStateOf(true) }
    val bottomBarPlayerState = rememberSaveable { mutableStateOf(true) }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val route = navBackStackEntry?.destination?.route
    val extensionViewModel: ExtensionsViewModel = hiltViewModel()
    val externalInstallState by extensionViewModel.store.externalInstallState.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    // Consuming the launch intent clears it in the activity, which recomposes this block. The
    // install handler therefore runs in the composition scope so that verification of a bundle
    // file, which suspends on disk and crypto work, is not cancelled halfway through.
    val externalIntentScope = rememberCoroutineScope()
    val handledExternalIntent = remember { mutableStateOf<Intent?>(null) }
    LaunchedEffect(externalExtensionIntent) {
        val intent = externalExtensionIntent ?: return@LaunchedEffect
        if (handledExternalIntent.value === intent) return@LaunchedEffect
        handledExternalIntent.value = intent
        onExternalExtensionIntentConsumed()
        externalIntentScope.launch {
            // The activity stays until the bundle file has been staged, so the import is not
            // cancelled by a release while the app is hidden.
            com.music.spotui.ui.HiddenUiRelease.hold("extension import")
            try {
                handleExternalExtensionIntent(context, intent, extensionViewModel.store)
            } finally {
                com.music.spotui.ui.HiddenUiRelease.unhold("extension import")
            }
        }
    }

    LaunchedEffect(externalInstallState) {
        val current = externalInstallState
        if (current is ExternalInstallState.Installed) {
            extensionViewModel.store.dismissExternalInstall()
            com.music.spotui.update.AppNotice.show(
                langFormat("{} added", current.preview.name),
                com.music.spotui.update.AppNoticeKind.SUCCESS,
            )
        }
    }

    LaunchedEffect(widgetIntent, navBackStackEntry) {
        val intent = widgetIntent ?: return@LaunchedEffect
        if (navBackStackEntry == null || !intent.hasExtra(WidgetLinks.EXTRA_KIND)) return@LaunchedEffect
        val target = widgetRoute(intent)
        intent.removeExtra(WidgetLinks.EXTRA_KIND)
        if (target != null) navController.navigate(target)
    }

    LaunchedEffect(extensionsRoute, navBackStackEntry) {
        val target = extensionsRoute ?: return@LaunchedEffect
        if (navBackStackEntry == null) return@LaunchedEffect
        onExtensionsRouteConsumed()
        navController.navigate(target)
    }

    LaunchedEffect(tvPairUri, navBackStackEntry) {
        val uri = tvPairUri ?: return@LaunchedEffect
        if (navBackStackEntry == null) return@LaunchedEffect
        onTvPairUriConsumed()
        navController.navigate(com.music.spotui.ui.navigation.tvCompanionRoute(uri))
    }

    LaunchedEffect(extensionViewModel) {
        ExtensionEvents.events.filter {
            it !is ExtensionEvent.SignInNeeded && it !is ExtensionEvent.DirectRateLimited
        }.collectLatest { event ->
            when (event) {
                is ExtensionEvent.SignInNeeded, is ExtensionEvent.DirectRateLimited -> Unit
                // Brief playback messages use the shared notice pill; a button on the pill
                // starts the sign-in or opens the accounts screen.
                is ExtensionEvent.PlaybackSignInPrompt -> com.music.spotui.update.AppNotice.show(
                    langFormat("Sign in to {} to play this song", event.extensionName),
                    com.music.spotui.update.AppNoticeKind.WARNING,
                    com.music.spotui.update.AppNotice.LONG_MS,
                    Lang.t("Sign in"),
                ) {
                    if (!extensionViewModel.store.startSignIn(event.extensionId)) {
                        navController.navigate(extensionDetailRoute(event.extensionId))
                    }
                }

                ExtensionEvent.PlaybackUnavailable -> com.music.spotui.update.AppNotice.error(
                    Lang.t("Couldn't play this track"),
                )

                is ExtensionEvent.MoreAccountsSuggested -> com.music.spotui.update.AppNotice.show(
                    langFormat("{} hit its limit. Add an account so extensions can take turns.", event.extensionName),
                    com.music.spotui.update.AppNoticeKind.WARNING,
                    6_000L,
                    Lang.t("Add account"),
                ) {
                    com.music.spotui.accounts.SpotifyAccountsActivity.open(context)
                }

            }
        }
    }

    var profilePanelOpen by remember { mutableStateOf(false) }
    // The profile panel holds its account and refresh callback in memory only.
    com.music.spotui.ui.HiddenUiRelease.KeepWhile(profilePanelOpen, "profile panel")
    var profilePanelAccount by remember { mutableStateOf(AccountModel()) }
    var profilePanelRefresh by remember { mutableStateOf<() -> Unit>({}) }

    BackHandler(enabled = profilePanelOpen) {
        profilePanelOpen = false
    }
    LaunchedEffect(route) {
        profilePanelOpen = false
    }

    when (route) {
        Routes.Home.route -> bottomBarState.value = true
        Routes.Search.route -> bottomBarState.value = true
        Routes.Library.route -> bottomBarState.value = true
        Routes.Album.route -> bottomBarState.value = false
    }

    // The bottom chrome height is measured by the navigation bar and read by every
    // scrolling screen, so the state is shared across the whole shell.
    val bottomChrome = remember { BottomChromeState() }
    // In-window sheets opened by any screen are drawn above the screens by InWindowSheetHost.
    val sheetCover = remember { com.music.spotui.ui.components.SheetCover() }
    sheetCover.hostView = androidx.compose.ui.platform.LocalView.current
    val overlayState by ExtensionOverlays.state.collectAsState()
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, overlayState.textScale) {
        Density(baseDensity.density, baseDensity.fontScale * overlayState.textScale)
    }
    // Observe overlay palette fields so Compose screens re-read ThemeStore cleanly on toggle.
    @Suppress("UNUSED_VARIABLE")
    val overlayThemeRevision = Triple(
        overlayState.accentArgb,
        overlayState.backgroundArgb,
        overlayState.surfaceArgb,
    )
    CompositionLocalProvider(
        LocalBottomChrome provides bottomChrome,
        LocalDensity provides scaledDensity,
        LocalNoticePill provides rememberNoticePillState(),
        com.music.spotui.ui.components.LocalSheetCover provides sheetCover,
    ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth: Dp = maxWidth * 0.92f
        // The slide position is read only during layout and drawing, so the panel's slide does
        // not recompose the whole shell on every frame.
        val contentOffset = animateDpAsState(
            targetValue = if (profilePanelOpen) panelWidth else 0.dp,
            animationSpec = tween(330),
            label = "spotui-profile-panel-push",
        )
        val openness: () -> Float = {
            if (panelWidth == 0.dp) 0f else (contentOffset.value / panelWidth).coerceIn(0f, 1f)
        }
        val panelShown by remember(panelWidth) { derivedStateOf { openness() > 0.001f } }

        // Like the shipped shell, the panel is composed before the content and the
        // content (with the dismiss scrim inside it) comes after, so panel rows are the
        // first focusable items and receive taps, keys and focus.
        if (profilePanelOpen || panelShown) {
            SpotuiProfileHub(
                account = profilePanelAccount,
                onSettings = {
                    profilePanelOpen = false
                    navController.navigate(Routes.Settings.route)
                },
                onAppearance = {
                    profilePanelOpen = false
                    com.music.spotui.stream.SettingsHome.startAt("Appearance")
                    navController.navigate(Routes.Settings.route)
                },
                onTv = {
                    profilePanelOpen = false
                    navController.navigate(Routes.TvCompanion.route)
                },
                onExtensions = {
                    profilePanelOpen = false
                    navController.navigate(Routes.Extensions.route)
                },
                onHistory = {
                    profilePanelOpen = false
                    navController.navigate(Routes.History.route)
                },
                onReplay = {
                    profilePanelOpen = false
                    navController.navigate(Routes.Replay.route)
                },
                onRefresh = {
                    profilePanelOpen = false
                    profilePanelRefresh()
                },
                onAbout = {
                    profilePanelOpen = false
                    com.music.spotui.stream.SettingsHome.startAt("About")
                    navController.navigate(Routes.Settings.route)
                },
                onAccount = {
                    profilePanelOpen = false
                    // The sidebar opens the account page directly; Back from it returns here.
                    com.music.spotui.stream.SettingsHome.startAt("Account")
                    navController.navigate(Routes.Settings.route)
                },
                modifier = Modifier.width(panelWidth),
            )
        }
        Box(
            Modifier
                .offset { IntOffset(contentOffset.value.roundToPx(), 0) }
                .fillMaxSize(),
        ) {
            // Everything a sheet covers: hidden from accessibility services and keyboard focus
            // while an in-window sheet is open.
            com.music.spotui.ui.components.CoveredBySheets(sheetCover, Modifier.fillMaxSize()) {
                // Short landscape windows (car head units) show the tabs as a rail on the left and
                // keep only the mini player at the bottom; other windows use the bottom tab bar.
                val sideRail = sideRailLayout()
                Row(Modifier.fillMaxSize()) {
                    if (sideRail) {
                        MainNavigationRail(navController = navController, bottomBarState = bottomBarState)
                    }
                    Scaffold(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            MainBottomNavigation(
                                navController = navController,
                                bottomBarState = bottomBarState,
                                bottomBarPlayerState = bottomBarPlayerState,
                                showTabs = !sideRail,
                            )
                        },
                    ) {
                        MyNavHost(
                            navHostController = navController,
                            bottomBarState = bottomBarState,
                            bottomBarPlayerState = bottomBarPlayerState,
                            onOpenProfilePanel = { account, onRefresh ->
                                profilePanelAccount = account
                                profilePanelRefresh = onRefresh
                                profilePanelOpen = true
                            },
                        )
                    }
                }

                // Vibes particles and decorations sit above the screens and below notices. They take
                // no touches and are left out of sign-in and first-start screens.
                if (route != null && route !in VIBE_FREE_ROUTES) {
                    com.music.spotui.vibes.VibeLayer(onPlayer = route == Routes.Player.route)
                }

                if (route != Routes.Player.route) {
                    val chromeHeight = bottomChrome.height
                    val inset = if (chromeHeight > 0.dp) {
                        Modifier.padding(bottom = chromeHeight)
                    } else {
                        Modifier.navigationBarsPadding()
                    }
                    NoticePill(
                        Modifier.align(Alignment.BottomCenter).then(inset)
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    )
                }

                if (route == Routes.Home.route) {
                    HomeEntryCornerTrace()
                }

                com.music.spotui.ui.create.CreateFlowHost(navController)
                // Spotify Codes: the code sheet and the scanner, opened from menus and Search.
                com.music.spotui.codes.SpotifyCodeHost()
                // Playlist editing pages (Add songs, Edit) opened from a playlist's header.
                com.music.spotui.playlistedit.PlaylistEditHost()
            }

            // The queue sheet over Now Playing. It is drawn here, after the screens, Vibes and the
            // hosts above, so it covers them as the separate window it replaced did.
            if (route == Routes.Player.route && com.music.spotui.ui.screens.QueueSheetState.visible) {
                com.music.spotui.ui.screens.QueueSheet(navController) {
                    com.music.spotui.ui.screens.QueueSheetState.visible = false
                }
            }

            // Sheets that screens open through AppModalBottomSheet, above everything else.
            com.music.spotui.ui.components.InWindowSheetHost(sheetCover)

            // The scrim covers only the content region, so a tap on the visible
            // strip beside the panel closes it. It is drawn after the content.
            if (profilePanelOpen) {
                // A translucent black scrim never matches a Look surface colour, so it is drawn as a
                // plain rectangle; its strength follows the slide in the draw phase.
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        drawRect(Color.Black.copy(alpha = openness() * 0.48f))
                    }.clickable(
                        role = Role.Button,
                        onClickLabel = "Close profile panel",
                        onClick = { profilePanelOpen = false },
                    ),
                )
            }
        }

    }
    }

    externalInstallState?.let { installState ->
        if (installState !is ExternalInstallState.Installed) {
            // The extension list is collected only while the install sheet shows: while anything
            // collects it, the store rebuilds it from the installed bundles a few times a second
            // instead of every few seconds.
            val extensionsState by extensionViewModel.store.state.collectAsState()
            ExtensionInstallSheet(
                state = installState,
                allowHostAccounts = extensionsState.allowHostAccounts,
                onInstall = {
                    coroutineScope.launch { extensionViewModel.store.confirmExternalInstall() }
                },
                onEnableHostAccountsAndInstall = {
                    coroutineScope.launch {
                        extensionViewModel.store.setAllowHostAccounts(true)
                        extensionViewModel.store.confirmExternalInstall()
                    }
                },
                onDismiss = { extensionViewModel.store.dismissExternalInstall() },
            )
        }
    }
}

private suspend fun handleExternalExtensionIntent(
    context: Context,
    intent: Intent,
    store: com.music.spotui.extensions.ExtensionStore,
) {
    val action = intent.action
    if (action == Intent.ACTION_VIEW) {
        val data = intent.data ?: return
        if (data.scheme.equals("spotishit", ignoreCase = true) &&
            data.host.equals("extension", ignoreCase = true)
        ) {
            val id = data.pathSegments.firstOrNull().orEmpty()
            store.openExternalExtensionLink(id)
            return
        }
        stageUriAndOpen(context, data, store)
        return
    }
    if (action == Intent.ACTION_SEND) {
        @Suppress("DEPRECATION")
        val streamUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: run {
                store.reportExternalInstallFailure(null, "Extension file could not be read.")
                return
            }
        stageUriAndOpen(context, streamUri, store)
    }
}

private suspend fun stageUriAndOpen(
    context: Context,
    uri: Uri,
    store: com.music.spotui.extensions.ExtensionStore,
) {
    val displayName = resolveUriDisplayName(context, uri)
    val staged = withContext(Dispatchers.IO) {
        runCatching {
            val stagingDir = File(context.cacheDir, "external-install").apply { mkdirs() }
            val dest = File(stagingDir, "bundle-${UUID.randomUUID()}.sxt")
            val input = when {
                uri.scheme.equals("file", ignoreCase = true) -> {
                    val path = uri.path ?: throw IOException("Extension file could not be read.")
                    FileInputStream(File(path))
                }
                else -> context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Extension file could not be read.")
            }
            input.use { src ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    val maxBytes = 50L * 1024L * 1024L
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) {
                            throw IOException("Extension file is too large.")
                        }
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            dest
        }
    }
    staged.fold(
        onSuccess = { file ->
            store.openExternalBundleFile(file, displayName = displayName, deleteFileOnDismiss = true)
        },
        onFailure = { err ->
            store.reportExternalInstallFailure(
                name = displayName?.removeSuffix(".sxt"),
                reason = err.message?.takeIf { it.isNotBlank() } ?: "Extension file could not be read.",
            )
        },
    )
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String? {
    if (uri.scheme.equals("content", ignoreCase = true)) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)?.takeIf { it.isNotBlank() }
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
}

/** The route that a widget tap opens, or null when the tap only brings the app to the front. */
private fun widgetRoute(intent: Intent): String? {
    val id = intent.getStringExtra(WidgetLinks.EXTRA_ID).orEmpty()
    val name = intent.getStringExtra(WidgetLinks.EXTRA_NAME).orEmpty()
    val artist = intent.getStringExtra(WidgetLinks.EXTRA_ARTIST).orEmpty()
    return when (intent.getStringExtra(WidgetLinks.EXTRA_KIND)) {
        WidgetLinks.KIND_PLAYER -> Routes.Player.route
        WidgetLinks.KIND_LIKED -> Routes.Liked.route
        WidgetLinks.KIND_PLAYLIST -> playlistRoute(id, name)
        WidgetLinks.KIND_ALBUM -> albumRoute(name, artist)
        WidgetLinks.KIND_ARTIST -> artistRoute(name, id)
        WidgetLinks.KIND_SEARCH -> Routes.Search.route
        WidgetLinks.KIND_WIDGET_SETTINGS -> {
            // The launcher's reconfigure action names the widget; the page opens straight at it.
            val widgetId = id.toIntOrNull()
            if (widgetId != null) com.music.spotui.stream.WidgetsPage.startAt(widgetId)
            else com.music.spotui.stream.SettingsHome.startAt(com.music.spotui.stream.WidgetsPage.TITLE)
            Routes.Settings.route
        }
        else -> null
    }
}

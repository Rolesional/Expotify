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
package com.music.spotui.extensions

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.music.spotui.orpheon.OrpheonAuthHost
import com.music.spotui.plugin.api.sandbox.ExtensionStorage
import com.music.spotui.plugin.host.discovery.DiscoveredPlugin
import com.music.spotui.plugins.SpotishitPlugins
import com.music.spotui.stream.Lang
import com.music.spotui.update.AppNotice
import com.music.spotui.update.AppNoticeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs the browser checks of sandboxed extensions whose sign-in page only hosts a verification
 * widget (manifest `signInCapture` `turnstile`). Such a check involves no account.
 *
 * The page is opened out of sight through [OrpheonAuthHost]. When the widget finishes, its result
 * reaches the extension as the sign-in done address, as a completed sign-in window would hand it
 * over. A check the listener starts is shown after a few seconds if the widget has not finished,
 * so the listener can answer it, or at once when the widget reports that it waits for the
 * listener. A check the app starts on its own, after the extension reported that it needs a new
 * check, stays hidden; when the widget waits for the listener or the check does not finish, a
 * notice offers to run it with the page shown.
 */
object AutomaticChecks {
    private const val TAG = "SpotishitCheck"

    /** Shortest time between two checks the app starts on its own for one extension. */
    private const val QUIET_INTERVAL_MS = 10L * 60L * 1_000L

    /** Time a check the app started on its own has to finish. */
    private const val QUIET_TIMEOUT_MS = 45_000L

    /**
     * Pause after a check the app started on its own needed the listener, so the notice that
     * offers it is not repeated every few minutes.
     */
    private const val QUIET_PAUSE_AFTER_NOTICE_MS = 2L * 60L * 60L * 1_000L

    /** How long the notice offering the check stays up, so the listener has time to tap it. */
    private const val ACTION_NOTICE_MS = 10_000L

    /** How long a check waits for an extension to prepare its runtime start address. */
    private const val RUNTIME_URL_WAIT_MS = 4_000L

    /** Time between two reads of the runtime start address. */
    private const val RUNTIME_URL_RETRY_MS = 150L

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lastQuietStart = ConcurrentHashMap<String, Long>()
    private val quietPausedUntil = ConcurrentHashMap<String, Long>()

    /** Storage key an extension writes its prepared start address to (see `signInRuntimeUrl`). */
    internal const val KEY_AUTH_START_URL = "spotishit.auth.start_url"

    /** True when [plugin]'s sign-in is a browser check that needs no account. */
    @JvmStatic
    fun applies(plugin: DiscoveredPlugin?): Boolean =
        plugin != null && plugin.isSandboxedBundle &&
            ExtensionSignInActivity.isAutomaticCheck(plugin.signInCapture) &&
            (!plugin.signInUrl.isNullOrBlank() || plugin.signInRuntimeUrl) &&
            !plugin.signInDoneUrlPrefix.isNullOrBlank()

    /**
     * Runs [extensionId]'s check at the listener's request. Returns false when the extension has
     * no such check or another verification page is open.
     */
    fun run(context: Context, extensionId: String): Boolean {
        val plugin = pluginFor(extensionId) ?: return false
        if (OrpheonAuthHost.busy()) return false
        val app = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return open(app, plugin, quiet = false)
        }
        main.post { open(app, plugin, quiet = false) }
        return true
    }

    /**
     * Runs [extensionId]'s check without showing it, when the app is in front, no other page is
     * open and no quiet check for this extension started within [QUIET_INTERVAL_MS].
     */
    fun runQuietly(context: Context, extensionId: String) {
        val plugin = pluginFor(extensionId) ?: return
        val app = context.applicationContext
        main.post {
            if (!appInFront()) return@post
            if (OrpheonAuthHost.busy()) return@post
            val now = SystemClock.elapsedRealtime()
            val last = lastQuietStart[extensionId]
            if (last != null && now - last < QUIET_INTERVAL_MS) return@post
            if (now < (quietPausedUntil[extensionId] ?: 0L)) return@post
            lastQuietStart[extensionId] = now
            open(app, plugin, quiet = true)
        }
    }

    private fun pluginFor(extensionId: String): DiscoveredPlugin? {
        val host = SpotishitPlugins.host ?: return null
        val plugin = runCatching { host.catalog.findById(extensionId) }.getOrNull()
        return plugin?.takeIf { applies(it) }
    }

    private fun open(
        app: Context,
        plugin: DiscoveredPlugin,
        quiet: Boolean,
        waitedMs: Long = 0L,
    ): Boolean {
        if (OrpheonAuthHost.busy()) return false
        val url = startUrlFor(plugin)
        if (url == null) {
            // Some extensions prepare a short-lived verification address off the main thread, so
            // it can be missing for a moment after the check is requested.
            if (plugin.signInRuntimeUrl && plugin.signInUrl.isNullOrBlank() && waitedMs < RUNTIME_URL_WAIT_MS) {
                main.postDelayed({
                    if (OrpheonAuthHost.busy()) return@postDelayed
                    if (!open(app, plugin, quiet, waitedMs + RUNTIME_URL_RETRY_MS)) {
                        onStartUnavailable(app, plugin, quiet)
                    }
                }, RUNTIME_URL_RETRY_MS)
                return true
            }
            onStartUnavailable(app, plugin, quiet)
            return false
        }
        val done = plugin.signInDoneUrlPrefix ?: return false
        val bridge = ExtensionSignInActivity.isBridgeCheck(plugin.signInCapture)
        val script = if (bridge) {
            null
        } else {
            ExtensionSignInActivity.captureScript(plugin.signInCapture, done) ?: return false
        }
        val id = plugin.pluginId
        val name = plugin.displayName
        Log.i(TAG, "$id: starting the browser check (quiet=$quiet)")
        val request = OrpheonAuthHost.Request(
            extensionId = id,
            extensionName = name,
            requestId = UUID.randomUUID().toString(),
            url = url,
            callback = done,
            // A check the listener starts opens visibly at once, like the sign-in window. A
            // check the app starts on its own stays out of sight until it finishes or times out.
            hidden = quiet,
            documentStartScript = script,
            onResult = { payload -> onResult(app, id, name, quiet, payload) },
            revealAfterMs = if (quiet) null else OrpheonAuthHost.HIDDEN_MS,
            timeoutMs = if (quiet) QUIET_TIMEOUT_MS else OrpheonAuthHost.TIMEOUT_MS,
        )
        return OrpheonAuthHost.open(app, request)
    }

    /** The page to open for [plugin]: its runtime address when it prepares one, else its fixed one. */
    private fun startUrlFor(plugin: DiscoveredPlugin): String? {
        if (plugin.signInRuntimeUrl) {
            val host = SpotishitPlugins.host
            val runtime = host?.let { h ->
                runCatching {
                    h.bundleRepository.storageBrokerFor(plugin.pluginId)
                        .getString(KEY_AUTH_START_URL, null)
                }.getOrNull()
            }?.trim()?.takeIf { it.startsWith("https://") }
            if (runtime != null) return runtime
        }
        return plugin.signInUrl?.trim()?.takeIf { it.startsWith("https://") }
    }

    /** Called when the check's address could not be prepared, so no page could be opened. */
    private fun onStartUnavailable(app: Context, plugin: DiscoveredPlugin, quiet: Boolean) {
        val id = plugin.pluginId
        Log.i(TAG, "$id: browser check address is not ready")
        if (quiet && appInFront()) {
            offerCheck(app, id, plugin.displayName)
        } else if (!quiet) {
            AppNotice.warning(Lang.t("The browser check didn't finish. Try again in a moment."))
        }
    }

    private fun onResult(app: Context, id: String, name: String, quiet: Boolean, payload: Map<String, Any?>) {
        val url = (payload["url"] as? String)?.takeIf { it.isNotBlank() }
        if (url != null) {
            Log.i(TAG, "$id: browser check finished")
            quietPausedUntil.remove(id)
            val cookies = payload["cookies"] as? String
            val userAgent = payload["userAgent"] as? String
            hand(id, url, cookies, userAgent)
            return
        }
        val error = payload["error"]?.toString().orEmpty()
        Log.i(TAG, "$id: browser check ended without a result: $error")
        if (error == "closed") return
        if (quiet && appInFront()) {
            offerCheck(app, id, name)
        } else if (!quiet) {
            AppNotice.warning(Lang.t("The browser check didn't finish. Try again in a moment."))
        }
    }

    /**
     * Offers the listener a check that could not finish out of sight. The notice appears only
     * while the extension is in use ([ExtensionAttention.allowsWarning]); an extension that only
     * works in the background keeps the note in its debug journal and is not offered.
     */
    private fun offerCheck(app: Context, id: String, name: String) {
        quietPausedUntil[id] = SystemClock.elapsedRealtime() + QUIET_PAUSE_AFTER_NOTICE_MS
        val text = Lang.t("{} needs a quick browser check").replaceFirst("{}", name)
        ExtensionAttention.warn(id, text) {
            AppNotice.show(text, AppNoticeKind.WARNING, ACTION_NOTICE_MS, Lang.t("Run check")) { run(app, id) }
        }
    }

    /** Passes the check's result to the extension the way the sign-in window does. */
    private fun hand(id: String, doneUrl: String, cookies: String?, userAgent: String?) {
        val host = SpotishitPlugins.host ?: return
        scope.launch {
            runCatching {
                val broker = host.bundleRepository.storageBrokerFor(id)
                if (!cookies.isNullOrBlank()) broker.putString(ExtensionStorage.KEY_AUTH_COOKIES, cookies)
                if (!userAgent.isNullOrBlank()) broker.putString("spotishit.auth.user_agent", userAgent)
                broker.putString(ExtensionStorage.KEY_AUTH_DONE_URL, doneUrl)
                broker.reloadFromDisk()
                host.bindingManager.clearStatus(id)
                host.bindingManager.notifyHostAuthenticationChanged(
                    serviceId = id,
                    expiresAtEpochMs = 0L,
                    signedOut = false,
                )
                ExtensionSignInActivity.onAuthUpdated?.invoke(id)
            }.onFailure { Log.w(TAG, "$id: could not pass the check's result on", it) }
        }
    }

    private fun appInFront(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}

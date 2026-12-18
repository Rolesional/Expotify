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
package com.music.spotui.ui.components

import com.music.spotui.lyrics.MiniPlayerDelay
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.delay

/**
 * Waits [millis] like [delay], then, if the app is not visible on an interactive screen, keeps
 * waiting until it is.
 *
 * Compose effects keep running while the activity is stopped (for example with the screen off
 * during playback). UI polling loops use this instead of [delay] so they stop waking the CPU
 * while nobody can see the values they refresh, and resume as soon as the app is shown again.
 */
suspend fun visibleDelay(millis: Long) {
    delay(millis)
    suspendCoroutineUninterceptedOrReturn<Any?> { continuation -> MiniPlayerDelay.awaitShown(continuation) }
}

/**
 * Returns at once when the app is visible on an interactive screen, and otherwise suspends until
 * it is. Animation loops call it instead of polling with [delay] while the app is hidden, so a
 * hidden app is not woken several times a second to check whether it is visible again.
 */
suspend fun awaitVisible() {
    suspendCoroutineUninterceptedOrReturn<Any?> { continuation -> MiniPlayerDelay.awaitShown(continuation) }
}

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

package com.music.spotui.net

import okhttp3.OkHttpClient

/**
 * The app's shared OkHttp client. Every app-level client is this client or one made from it
 * with [OkHttpClient.newBuilder], which changes timeouts, redirects or proxies but keeps one
 * connection pool and one dispatcher, so idle connections and worker threads are not held once
 * per feature. The client has OkHttp's defaults (redirects followed, 10 s timeouts).
 */
object SharedHttp {
    val base: OkHttpClient by lazy { OkHttpClient() }
}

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

package com.music.spotui.lossless

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Streams are checked from the bytes the playback cache already holds, which Media3 stores as
 * separate span files. These tests write a FLAC file into a real [SimpleCache] in small pieces
 * and check that [LosslessCheck] joins them back into the original bytes, decodes them, and asks
 * for another try while only the start of the file is cached.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LosslessCacheReadTest {

    private val context = RuntimeEnvironment.getApplication()
    private val folder = File(context.cacheDir, "lossless-${System.nanoTime()}")
    private val cache = SimpleCache(folder, NoOpCacheEvictor(), StandaloneDatabaseProvider(context))
    private val flac = requireNotNull(javaClass.classLoader?.getResourceAsStream("lossless/tone_16_44_stereo.flac")).readBytes()
    private val alac = requireNotNull(javaClass.classLoader?.getResourceAsStream("lossless/tone_24_48_stereo_alac.m4a")).readBytes()

    @After
    fun release() {
        cache.release()
        folder.deleteRecursively()
    }

    @Test
    fun joinsCachedSpansIntoTheOriginalBytes() {
        write("song", 0, flac.size, piece = 16 * 1024)
        setLength("song", flac.size.toLong())

        assertArrayEquals(flac, LosslessCheck.readSpans(cache, "song", flac.size))
        assertArrayEquals(flac.copyOf(70_000), LosslessCheck.readSpans(cache, "song", 70_000))
        assertNull(LosslessCheck.readSpans(cache, "song", flac.size + 1))
    }

    @Test
    fun checksAWholeCachedFileOnce() {
        write("song", 0, flac.size, piece = 16 * 1024)
        setLength("song", flac.size.toLong())

        val outcome = LosslessCheck.checkCache(cache, "song", skipSeconds = 0.0)
        val report = requireNotNull(outcome.result?.report)
        assertEquals(44_100, report.sampleRate)
        assertEquals(16, report.bitsPerSample)
        assertEquals(flac.size, outcome.bytes)
        // The fixture is 1.5 s long, too short for a verdict, but the whole file is cached.
        assertEquals(LosslessVerdict.Kind.TOO_QUIET, outcome.result!!.verdict.kind)
        assertFalse(outcome.retry)
    }

    @Test
    fun asksAgainWhileOnlyTheStartIsCached() {
        write("song", 0, 40_000, piece = 16 * 1024)
        setLength("song", flac.size.toLong())

        val outcome = LosslessCheck.checkCache(cache, "song", skipSeconds = 0.0)
        assertTrue(outcome.retry)
        assertNotEquals(LosslessVerdict.Kind.VERIFIED, outcome.result?.verdict?.kind)
    }

    @Test
    fun waitsWhenTheStartOfTheFileIsMissing() {
        write("song", 20_000, flac.size - 20_000, piece = 16 * 1024)
        setLength("song", flac.size.toLong())

        assertNull(LosslessCheck.readSpans(cache, "song", 1024))
        val outcome = LosslessCheck.checkCache(cache, "song", skipSeconds = 0.0)
        assertNull(outcome.result)
        assertTrue(outcome.retry)
    }

    @Test
    fun checksACachedAlacStream() {
        write("alac", 0, alac.size, piece = 16 * 1024, source = alac)
        setLength("alac", alac.size.toLong())

        val outcome = LosslessCheck.checkCache(cache, "alac", skipSeconds = 0.0)
        val report = requireNotNull(outcome.result?.report)
        assertEquals(48_000, report.sampleRate)
        assertEquals(24, report.bitsPerSample)
        assertEquals(2, report.channels)
        assertEquals(alac.size, outcome.bytes)
        assertFalse(outcome.retry)
    }

    @Test
    fun checksASavedAlacFile() {
        val file = File(context.cacheDir, "saved-alac-${System.nanoTime()}.m4a")
        file.writeBytes(alac)
        val verdict = LosslessCheck.checkSavedFile(context, file.absolutePath)
        assertNotNull(verdict)
        file.delete()
    }

    private fun write(key: String, from: Int, length: Int, piece: Int, source: ByteArray = flac) {
        var position = from
        val end = from + length
        while (position < end) {
            val size = minOf(piece, end - position)
            val hole = cache.startReadWrite(key, position.toLong(), size.toLong())
            val file = cache.startFile(key, position.toLong(), size.toLong())
            file.writeBytes(source.copyOfRange(position, position + size))
            cache.commitFile(file, size.toLong())
            cache.releaseHoleSpan(hole)
            position += size
        }
    }

    private fun setLength(key: String, length: Long) {
        val mutations = ContentMetadataMutations()
        ContentMetadataMutations.setContentLength(mutations, length)
        cache.applyContentMetadataMutations(key, mutations)
    }
}

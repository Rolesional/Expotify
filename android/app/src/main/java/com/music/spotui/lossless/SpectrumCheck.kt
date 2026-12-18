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

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Measures decoded audio for the lossless check.
 *
 * Lossy encoders (MP3, AAC, Vorbis, Opus) remove high frequencies with a steep low-pass filter,
 * at about 16 kHz for 128 kbps MP3 and about 20 kHz for 320 kbps. Decoding such a file and storing
 * it as FLAC keeps that cut: the spectrum stops abruptly and above it there is only the noise of
 * the last bit. A recording that was never lossy keeps content up to about 21 to 22 kHz at 44.1 kHz,
 * or rolls off gradually. Likewise, a "hi-res" file resampled from 44.1 or 48 kHz audio has nothing
 * above 22 to 24 kHz, and a 24-bit file made from 16-bit audio has eight low bits that are always zero.
 *
 * [Accumulator] takes decoded samples, averages their power spectra over loud passages (Hann
 * windows, half overlapping) and counts the bits the samples use. [Report] holds the measurements
 * and [Report.cutoffHz] the steep cut-off, if one was found.
 */
object SpectrumCheck {

    /** Loudness below which a window is skipped, in dB relative to full scale. */
    const val GATE_DBFS = -45.0

    /** Smallest level drop that counts as a cut-off, in dB. */
    const val CLIFF_DB = 25.0

    /** Power above the last bit's noise that counts as content: 10 dB. */
    private const val CONTENT_ABOVE_FLOOR = 10.0

    /** Measurements of one analysed stretch of audio. */
    data class Report(
        val sampleRate: Int,
        val bitsPerSample: Int,
        val channels: Int,
        /** Seconds of audio that were analysed. */
        val seconds: Double,
        /** Windows loud enough to be measured. */
        val loudWindows: Int,
        /** The frequency at which the spectrum stops abruptly, or null when it does not. */
        val cutoffHz: Int?,
        /** How far the level falls at [cutoffHz], in dB. */
        val cliffDb: Double,
        /** The highest frequency that still carries content above the measured noise floor. */
        val topHz: Int,
        /** Bits per sample that carry information; lower than [bitsPerSample] for padded audio. */
        val usedBits: Int,
    )

    /** Collects windows of decoded audio and turns them into a [Report]. */
    class Accumulator(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        private val maxWindows: Int = 400,
    ) {
        private val size = fftSize(sampleRate)
        private val hop = size / 2
        private val window = DoubleArray(size) { i -> 0.5 - 0.5 * cos(2 * PI * i / size) }
        private val left = DoubleArray(size)
        private val right = DoubleArray(size)
        private var fill = 0
        private val power = DoubleArray(size / 2 + 1)
        private val absolute = DoubleArray(size / 2 + 1)
        private val re = DoubleArray(size)
        private val im = DoubleArray(size)
        private val fft = Fft(size)
        private val scale = 1.0 / (1L shl (bitsPerSample - 1)).toDouble()
        private var bitsOr = 0
        private var frames = 0L
        var loudWindows = 0
            private set
        var windows = 0
            private set

        /** True once enough loud windows were measured. */
        val full: Boolean get() = loudWindows >= maxWindows

        /** Adds one decoded block; [samples] holds one array per channel, each at least [count] long. */
        fun add(samples: Array<IntArray>, count: Int) {
            val l = samples[0]
            val r = if (samples.size > 1) samples[1] else samples[0]
            for (i in 0 until count) {
                val a = l[i]
                val b = r[i]
                bitsOr = bitsOr or a or b
                left[fill] = a * scale
                right[fill] = b * scale
                fill++
                if (fill == size) {
                    measure()
                    System.arraycopy(left, hop, left, 0, size - hop)
                    System.arraycopy(right, hop, right, 0, size - hop)
                    fill = size - hop
                }
            }
            frames += count
        }

        private fun measure() {
            windows++
            if (full) return
            var energy = 0.0
            for (i in 0 until size) {
                val m = (left[i] + right[i]) * 0.5
                energy += m * m
            }
            val rms = sqrt(energy / size)
            if (rms <= 0.0 || 20 * log10(rms) < GATE_DBFS) return
            // Both channels in one complex transform: left as the real part, right as the imaginary part.
            for (i in 0 until size) {
                re[i] = left[i] * window[i]
                im[i] = right[i] * window[i]
            }
            fft.transform(re, im)
            val half = size / 2
            var total = 0.0
            val spectrum = DoubleArray(half + 1)
            for (k in 0..half) {
                val j = (size - k) % size
                val lr = (re[k] + re[j]) * 0.5
                val li = (im[k] - im[j]) * 0.5
                val rr = (im[k] + im[j]) * 0.5
                val ri = (re[j] - re[k]) * 0.5
                val p = lr * lr + li * li + rr * rr + ri * ri
                spectrum[k] = p
                total += p
            }
            if (total <= 0.0) return
            for (k in 0..half) {
                power[k] += spectrum[k] / total
                absolute[k] += spectrum[k]
            }
            loudWindows++
        }

        /** The measurements so far. */
        fun report(): Report {
            val bins = power.size
            val binHz = sampleRate.toDouble() / size
            val bandHz = if (sampleRate > 50_000) 200 else 100
            val nyquist = sampleRate / 2
            val bands = nyquist / bandHz
            val level = DoubleArray(bands)
            for (b in 0 until bands) {
                val from = (b * bandHz / binHz).toInt().coerceIn(1, bins - 1)
                val until = (((b + 1) * bandHz) / binHz).toInt().coerceIn(from + 1, bins)
                var sum = 0.0
                for (k in from until until) sum += power[k]
                level[b] = 10 * log10(sum / (until - from) / max(1, loudWindows) + 1e-30)
            }
            val usedBits = if (bitsOr == 0) 0 else bitsPerSample - Integer.numberOfTrailingZeros(bitsOr)
            if (loudWindows == 0) {
                return Report(sampleRate, bitsPerSample, channels, frames.toDouble() / sampleRate, 0, null, 0.0, 0, usedBits)
            }
            val reference = meanDb(level, 1_000 / bandHz, 6_000 / bandHz)
            val cliff = findCliff(level, bandHz, nyquist, reference)
            // Content is whatever stands clearly above the noise of the last bit: dithered
            // quantization noise of the stored bit depth, as it appears in this transform (both
            // channels, Hann window). Audio decoded from a lossy file has only that noise above its
            // cut-off.
            val step = 1.0 / (1L shl (bitsPerSample - 1)).toDouble()
            val floorPerBin = 2 * (step * step / 4) * size * 0.375
            var top = 0
            for (b in bands - 1 downTo 0) {
                val from = (b * bandHz / binHz).toInt().coerceIn(1, bins - 1)
                val until = (((b + 1) * bandHz) / binHz).toInt().coerceIn(from + 1, bins)
                var sum = 0.0
                for (k in from until until) sum += absolute[k]
                val mean = sum / (until - from) / loudWindows
                if (mean >= floorPerBin * CONTENT_ABOVE_FLOOR) {
                    top = (b + 1) * bandHz
                    break
                }
            }
            return Report(
                sampleRate = sampleRate,
                bitsPerSample = bitsPerSample,
                channels = channels,
                seconds = frames.toDouble() / sampleRate,
                loudWindows = loudWindows,
                cutoffHz = cliff?.first,
                cliffDb = cliff?.second ?: 0.0,
                topHz = top,
                usedBits = usedBits,
            )
        }
    }

    /**
     * Finds the frequency where the band levels fall by at least [CLIFF_DB] within about a kilohertz
     * and stay low up to the top of the spectrum. Returns the cut-off frequency and the size of the
     * fall, or null.
     */
    internal fun findCliff(level: DoubleArray, bandHz: Int, nyquist: Int, reference: Double): Pair<Int, Double>? {
        val bands = level.size
        val edgeGuard = 200 / bandHz + 1
        var best = -1
        var bestDrop = 0.0
        var bestBelow = 0.0
        var bestAbove = 0.0
        for (c in (10_000 / bandHz) until (bands - edgeGuard - 3)) {
            val below = median(level, c - 1_200 / bandHz, c - 200 / bandHz)
            val aboveStart = c + 200 / bandHz
            val aboveEnd = min(c + 1_500 / bandHz, bands - edgeGuard)
            if (aboveEnd - aboveStart < 3) continue
            val above = median(level, aboveStart, aboveEnd)
            val drop = below - above
            if (drop < CLIFF_DB) continue
            var rest = Double.NEGATIVE_INFINITY
            for (b in aboveStart until bands - edgeGuard) rest = max(rest, level[b])
            if (rest > below - 18.0) continue
            if (above > reference - 45.0) continue
            if (drop > bestDrop) {
                best = c
                bestDrop = drop
                bestBelow = below
                bestAbove = above
            }
        }
        if (best < 0) return null
        // The cut-off is the top of the last band still above the middle of the fall.
        val middle = (bestBelow + bestAbove) / 2
        var edge = best
        for (b in min(bands - 1, best + 500 / bandHz) downTo max(0, best - 1_500 / bandHz)) {
            if (level[b] >= middle) {
                edge = b + 1
                break
            }
        }
        return (edge * bandHz).coerceAtMost(nyquist) to bestDrop
    }

    private fun median(level: DoubleArray, from: Int, until: Int): Double {
        val a = from.coerceIn(0, level.size)
        val b = until.coerceIn(a, level.size)
        if (b <= a) return Double.NEGATIVE_INFINITY
        val values = level.copyOfRange(a, b).also { it.sort() }
        return values[values.size / 2]
    }

    private fun meanDb(level: DoubleArray, from: Int, until: Int): Double {
        var sum = 0.0
        var n = 0
        for (b in from.coerceAtLeast(0) until until.coerceAtMost(level.size)) {
            sum += Math.pow(10.0, level[b] / 10)
            n++
        }
        return if (n == 0) -300.0 else 10 * log10(sum / n + 1e-30)
    }

    /** About 5 Hz per bin at 44.1 and 48 kHz, and the same window length in time at higher rates. */
    internal fun fftSize(sampleRate: Int): Int = when {
        sampleRate <= 50_000 -> 8_192
        sampleRate <= 100_000 -> 16_384
        else -> 32_768
    }

    /** An in-place radix-2 complex FFT of a fixed size. */
    internal class Fft(private val n: Int) {
        private val cos = DoubleArray(n / 2) { cos(2 * PI * it / n) }
        private val sin = DoubleArray(n / 2) { -sin(2 * PI * it / n) }
        private val reverse = IntArray(n).also { r ->
            val bits = Integer.numberOfTrailingZeros(n)
            for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
        }

        fun transform(re: DoubleArray, im: DoubleArray) {
            for (i in 0 until n) {
                val j = reverse[i]
                if (j > i) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }
            var length = 2
            while (length <= n) {
                val halfLength = length / 2
                val step = n / length
                var start = 0
                while (start < n) {
                    var k = 0
                    for (j in start until start + halfLength) {
                        val wr = cos[k]
                        val wi = sin[k]
                        val xr = re[j + halfLength] * wr - im[j + halfLength] * wi
                        val xi = re[j + halfLength] * wi + im[j + halfLength] * wr
                        re[j + halfLength] = re[j] - xr
                        im[j + halfLength] = im[j] - xi
                        re[j] += xr
                        im[j] += xi
                        k += step
                    }
                    start += length
                }
                length = length shl 1
            }
        }
    }
}

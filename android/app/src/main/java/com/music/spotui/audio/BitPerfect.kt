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
package com.music.spotui.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Bit-perfect output to a USB audio interface (DAC) on Android 14 and later.
 *
 * Android normally mixes every app's sound at one fixed rate (often 48 kHz), so a 44.1 kHz song
 * is resampled on the way to the DAC. When the listener turns this on and a USB DAC offers the
 * platform's bit-perfect mixer behaviour ([AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT]),
 * Spotishit asks for a mixer that matches each song's sample rate and channel count right before
 * the player opens its audio output. The platform then passes the samples to the DAC unchanged
 * and mutes other sounds while the song plays; the DAC's own volume control is used.
 *
 * The player writes 16-bit PCM, so 16-bit music reaches the DAC bit for bit; music with more bits
 * per sample is sent as 16-bit at its own sample rate. Spotishit's sound effects (equalizer,
 * volume levelling, speed and others) still change the samples while they are on; the setting
 * page names the ones that are.
 */
object BitPerfect {
    private const val TAG = "SpotishitBitPerfect"
    private const val PREFS = "spotishit_sound"
    private const val KEY = "bit_perfect_usb"

    /** What the output is doing now, for the setting page. */
    data class Status(
        val enabled: Boolean,
        val available: Boolean,
        val deviceName: String = "",
        val sampleRate: Int = 0,
        val channels: Int = 0,
        val active: Boolean = false,
        val note: String = "",
    )

    private val _status = MutableStateFlow(Status(enabled = false, available = Build.VERSION.SDK_INT >= 34))
    val status: StateFlow<Status> = _status

    @Volatile
    private var appContext: Context? = null

    /** One line for the setting row: what reaches the DAC now, or why nothing does. */
    @JvmStatic
    fun describe(context: Context): String {
        refreshStatus(context)
        val now = _status.value
        return when {
            now.active && now.sampleRate > 0 -> "${now.deviceName} · ${now.sampleRate / 1000.0} kHz · 16-bit"
            now.note.isNotEmpty() -> now.note
            now.deviceName.isNotEmpty() -> now.deviceName
            else -> "Off"
        }
    }

    /** The device and format last asked for, so the same request is not repeated for every song. */
    @Volatile
    private var applied: Pair<Int, String>? = null

    private var watching = false

    /** True when the listener turned bit-perfect output on. */
    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** Turns bit-perfect output on or off. Off gives the output back to the platform's normal mixer. */
    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
        init(app)
        if (!enabled) release(app) else refreshStatus(app)
    }

    /** Remembers the application context and follows USB devices being plugged in and out. */
    @JvmStatic
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (watching || Build.VERSION.SDK_INT < 34) {
            refreshStatus(app)
            return
        }
        watching = true
        val manager = app.getSystemService(AudioManager::class.java) ?: return
        manager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (addedDevices.any(::isUsbOutput)) refreshStatus(app)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (removedDevices.any(::isUsbOutput)) {
                    applied = null
                    refreshStatus(app)
                }
            }
        }, Handler(Looper.getMainLooper()))
        refreshStatus(app)
    }

    /**
     * Wraps the player's audio output so that each new format asks for a matching bit-perfect
     * mixer before the output opens.
     */
    @JvmStatic
    fun wrap(context: Context, sink: AudioSink): AudioSink {
        appContext = context.applicationContext
        return Sink(sink)
    }

    /** The player's audio output with the mixer request in front of each new format; [delegate] does the rest. */
    class Sink(@JvmField val delegate: AudioSink) : ForwardingAudioSink(delegate) {
        override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
            runCatching { prepare(inputFormat) }.onFailure { Log.w(TAG, "mixer request failed", it) }
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
        }
    }

    /** Asks for a mixer that matches [format] when bit-perfect output is on and a USB DAC offers it. */
    private fun prepare(format: Format) {
        val context = appContext ?: return
        if (Build.VERSION.SDK_INT < 34 || !isEnabled(context)) return
        if (format.sampleMimeType != androidx.media3.common.MimeTypes.AUDIO_RAW) return
        if (!watching) init(context)
        Api34.prepare(context, format.sampleRate, format.channelCount, format.pcmEncoding)
    }

    /** Gives the USB output back to the normal mixer. */
    private fun release(context: Context) {
        if (Build.VERSION.SDK_INT >= 34) Api34.release(context)
        applied = null
        refreshStatus(context)
    }

    private fun refreshStatus(context: Context) {
        val enabled = isEnabled(context)
        if (Build.VERSION.SDK_INT < 34) {
            _status.value = Status(enabled, available = false, note = "Needs Android 14 or later")
            return
        }
        _status.value = Api34.status(context, enabled, _status.value)
    }

    private fun isUsbOutput(device: AudioDeviceInfo): Boolean =
        device.isSink && (device.type == AudioDeviceInfo.TYPE_USB_DEVICE || device.type == AudioDeviceInfo.TYPE_USB_HEADSET)

    private fun mediaAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    @RequiresApi(34)
    private object Api34 {
        fun usbOutput(manager: AudioManager): AudioDeviceInfo? =
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull(::isUsbOutput)

        fun bitPerfect(manager: AudioManager, device: AudioDeviceInfo): List<AudioMixerAttributes> =
            runCatching { manager.getSupportedMixerAttributes(device) }.getOrDefault(emptyList())
                .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }

        @SuppressLint("WrongConstant")
        fun prepare(context: Context, sampleRate: Int, channels: Int, encoding: Int) {
            val manager = context.getSystemService(AudioManager::class.java) ?: return
            val device = usbOutput(manager) ?: return
            val offered = bitPerfect(manager, device)
            if (offered.isEmpty()) return
            // The player's output is 16-bit PCM whatever the source has (Media3 converts other
            // integer formats before the effects), so the mixer is asked for 16-bit.
            val wanted = AudioFormat.ENCODING_PCM_16BIT
            if (encoding != C.ENCODING_PCM_16BIT) Log.i(TAG, "source encoding $encoding is sent as 16-bit")
            val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val choice = offered.firstOrNull {
                it.format.sampleRate == sampleRate && it.format.encoding == wanted && it.format.channelMask == mask
            }
            val key = sampleRate to "${device.id}/$wanted/$mask"
            if (choice == null) {
                // The DAC offers no bit-perfect mixer for this format; the normal mixer plays it.
                if (applied != null) {
                    runCatching { manager.clearPreferredMixerAttributes(mediaAttributes(), device) }
                    applied = null
                }
                publish(context, device, sampleRate, channels, active = false, note = "Your DAC has no bit-perfect mode for $sampleRate Hz")
                return
            }
            if (applied == key) return
            val ok = runCatching { manager.setPreferredMixerAttributes(mediaAttributes(), device, choice) }.getOrDefault(false)
            applied = if (ok) key else null
            Log.i(TAG, "bit-perfect mixer ${if (ok) "set" else "refused"}: $sampleRate Hz, $channels ch, encoding $wanted, ${device.productName}")
            publish(context, device, sampleRate, channels, active = ok, note = if (ok) "" else "Android refused the bit-perfect mixer")
        }

        fun release(context: Context) {
            val manager = context.getSystemService(AudioManager::class.java) ?: return
            val device = usbOutput(manager) ?: return
            runCatching { manager.clearPreferredMixerAttributes(mediaAttributes(), device) }
        }

        fun status(context: Context, enabled: Boolean, previous: Status): Status {
            val manager = context.getSystemService(AudioManager::class.java)
                ?: return Status(enabled, available = false, note = "No audio service")
            val device = usbOutput(manager)
                ?: return Status(enabled, available = true, note = "Connect a USB DAC to use it")
            if (bitPerfect(manager, device).isEmpty()) {
                return Status(enabled, available = true, deviceName = device.productName.toString(), note = "This DAC or phone offers no bit-perfect mode")
            }
            val name = device.productName.toString()
            return if (previous.deviceName == name && previous.sampleRate > 0) {
                previous.copy(enabled = enabled, available = true, active = enabled && previous.active)
            } else {
                Status(enabled, available = true, deviceName = name, note = if (enabled) "Applies from the next song" else "")
            }
        }

        private fun publish(context: Context, device: AudioDeviceInfo, sampleRate: Int, channels: Int, active: Boolean, note: String) {
            _status.value = Status(
                enabled = isEnabled(context),
                available = true,
                deviceName = device.productName.toString(),
                sampleRate = sampleRate,
                channels = channels,
                active = active,
                note = note,
            )
        }
    }
}

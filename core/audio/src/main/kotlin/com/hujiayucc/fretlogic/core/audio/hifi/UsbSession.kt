package com.hujiayucc.fretlogic.core.audio.hifi

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbDeviceConnection
import com.hujiayucc.fretlogic.core.audio.engine.AudioOutput
import com.hujiayucc.fretlogic.core.audio.engine.framesPerBlock
import com.hujiayucc.fretlogic.core.audio.model.AudioBitDepth
import com.hujiayucc.fretlogic.core.audio.playback.PcmEncoder
import java.io.Closeable
import java.io.IOException

/** Single-owner session. A detached connection stays alive until the event thread has reaped its URBs. */
internal class UsbSession(private val connection: UsbDeviceConnection, val device: UsbDevice) : Closeable {
    private val highSpeed = when (NativeAudio.speed(connection.fileDescriptor)) {
        2 -> false
        3, 4, 5, 6 -> true
        else -> throw IOException()
    }
    private val interfaces = List(device.interfaceCount, device::getInterface)
    private fun read(request: Int, value: Int, index: Int, size: Int): ByteArray? =
        ByteArray(size).takeIf { connection.controlTransfer(0xa1, request, value, index, it, size, 350) == size }

    private val control: UsbInterface
    private val zero: UsbInterface
    val formats: List<UsbProfile>
    @Volatile private var closed = false
    private var streaming = false
    private val volume: Volume?

    init {
        val (ac, profiles) = claimAudioControl()
        control = ac
        try {
            val streamId = profiles.first().id
            zero = interfaces.first { it.id == streamId && it.alternateSetting == 0 }
            formats = profiles.filter { it.id == streamId }
            volume = formats.firstOrNull { it.feature != 0 }?.let { hardwareVolume(it) }
            check(connection.claimInterface(zero, true)) { "Cannot claim AudioStreaming" }
            if (!connection.setInterface(zero)) {
                connection.releaseInterface(zero)
                throw IOException("Cannot select idle AudioStreaming interface")
            }
        } catch (e: Throwable) {
            connection.releaseInterface(control)
            throw e
        }
    }

    // usbfs can reject class requests while the kernel driver owns AudioControl.
    // Keep the selected control interface for clock changes and hardware volume.
    private fun claimAudioControl(): Pair<UsbInterface, List<UsbProfile>> {
        val raw = connection.rawDescriptors
        for (ac in interfaces) {
            if (ac.interfaceClass != UsbConstants.USB_CLASS_AUDIO ||
                ac.interfaceSubclass != 1 || ac.alternateSetting != 0) continue
            if (!connection.claimInterface(ac, true)) continue
            var selected = false
            try {
                val profiles = UsbDescriptors.parse(raw, highSpeed, ac.id, ::read)
                if (profiles.isNotEmpty()) {
                    selected = true
                    return ac to profiles
                }
            } finally {
                if (!selected) connection.releaseInterface(ac)
            }
        }
        throw IOException("No accessible AudioControl interface with stereo output")
    }

    private data class Volume(val index: Int, val min: Int, val max: Int, val step: Int, val db: Int)
    private fun hardwareVolume(p: UsbProfile): Volume? {
        val index = (p.feature shl 8) or p.control
        fun value(req: Int) = read(req, 512, index, 2)?.le(0, 2)?.toShort()?.toInt()
        val v = if (p.clock == 0) {
            Volume(index, value(0x82) ?: return null, value(0x83) ?: return null,
                value(0x84) ?: return null, value(0x81) ?: return null)
        } else {
            val range = read(2, 512, index, 8) ?: return null
            if (range.le(0, 2) != 1) return null
            Volume(index, range.le(2, 2).toShort().toInt(), range.le(4, 2).toShort().toInt(),
                range.le(6, 2), value(1) ?: return null)
        }
        return v.takeIf { it.step > 0 && it.min < it.max && it.db in it.min..it.max }
    }

    var volumeDb = volume?.db
        private set

    @Synchronized fun adjustVolume(up: Boolean): Int? {
        if (closed) return null
        val v = volume ?: return null
        val db = (requireNotNull(volumeDb) + if (up) v.step else -v.step).coerceIn(v.min, v.max)
        val data = byteArrayOf(db.toByte(), (db shr 8).toByte())
        if (connection.controlTransfer(0x21, 1, 512, v.index, data, 2, 350) != 2) return null
        volumeDb = db
        return db
    }

    private fun configure(p: UsbProfile) {
        val alt = interfaces.first { it.id == p.id && it.alternateSetting == p.alt }
        val clock = (p.clock shl 8) or p.control
        val rate = ByteArray(4) { (p.rate shr (8 * it)).toByte() }
        if (p.clock != 0) {
            if (read(1, 256, clock, 4)?.le(0, 4) != p.rate) {
                check(p.writable && connection.controlTransfer(0x21, 1, 256, clock, rate, 4, 500) == 4)
            }
            check(read(1, 256, clock, 4)?.le(0, 4) == p.rate)
        }
        check(connection.setInterface(alt))
        if (p.clock == 0 && p.writable) {
            check(connection.controlTransfer(0x22, 1, 256, p.endpoint, rate, 3, 500) == 3)
            val actual = ByteArray(3)
            check(connection.controlTransfer(0xa2, 0x81, 256, p.endpoint, actual, 3, 500) == 3 &&
                actual.le(0, 3) == p.rate)
        }
    }

    @Synchronized fun open(p: UsbProfile, stereo: Boolean): AudioOutput {
        check(!closed && !streaming)
        val capacity = 16 * framesPerBlock(p.rate)
        try {
            configure(p)
            val handle = NativeAudio.open(connection.fileDescriptor, p.endpoint, p.feedback, p.packet,
                p.intervalHz, p.rate, 2 * p.slot, capacity, highSpeed)
            check(handle != 0L)
            streaming = true
            return UsbOutput(p, capacity, stereo, handle)
        } catch (e: Exception) {
            connection.setInterface(zero)
            throw e
        }
    }

    private inner class UsbOutput(
        val p: UsbProfile, capacity: Int, stereo: Boolean, private val handle: Long
    ) : AudioOutput(p.rate, capacity, PcmEncoder(
        if (p.wire != Wire.PCM) AudioBitDepth.PCM16 else AudioBitDepth.entries.first { it.bytes * 8 == p.bits },
        2 * framesPerBlock(p.rate), p.slot, !stereo), p.slot * if (stereo) 1 else 2) {
        private var written = 0L
        private var started = false
        private var enabled = false
        @Volatile private var paused = false
        override val playbackHeadPosition get() = NativeAudio.played(handle).also {
            if (it < 0 || closed) throw IOException()
        }.toInt()
        override val underrunCount get() = if (NativeAudio.played(handle) < 0) 1 else 0
        override fun play() {
            enabled = true
            if (!started && written >= minOf(bufferSizeInFrames / 2, sampleRate / 10)) {
                if (!NativeAudio.start(handle)) throw IOException()
                started = true
            }
        }
        override fun writeBytes(bytes: ByteArray, count: Int) {
            if (paused || closed || Thread.currentThread().isInterrupted) throw InterruptedException()
            if (!NativeAudio.write(handle, bytes, count)) throw IOException()
            written += count / (2 * p.slot)
            if (enabled && !started) play()
        }
        override fun pause() { paused = true }
        override fun drain() { if (!NativeAudio.finish(handle)) throw IOException() }
        override fun close() {
            NativeAudio.close(handle)
            synchronized(this@UsbSession) {
                streaming = false
                connection.setInterface(zero)
                if (closed) release()
            }
        }
    }

    private fun release() {
        try {
            connection.releaseInterface(zero)
        } finally {
            try { connection.releaseInterface(control) } finally { connection.close() }
        }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        if (!streaming) release()
    }
}

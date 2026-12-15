package com.hujiayucc.fretlogic.core.audio.hifi

import com.hujiayucc.fretlogic.core.audio.engine.PlaybackGate
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.hujiayucc.fretlogic.core.audio.engine.AudioOutput
import com.hujiayucc.fretlogic.core.audio.engine.connectedWirelessDevices
import com.hujiayucc.fretlogic.core.audio.engine.framesPerBlock
import com.hujiayucc.fretlogic.core.audio.engine.systemOutput
import com.hujiayucc.fretlogic.core.audio.model.*
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class HiFiOutput internal constructor(private val context: Context, private val stop: () -> Unit) {
    private companion object {
        // Release and re-claim in order, including rapid reconnects to the same DAC.
        val connections = Executors.newSingleThreadExecutor { Thread(it, "USB-connection") }
    }

    private val manager = context.getSystemService(UsbManager::class.java)
    private val permission = context.packageName + ".USB_AUDIO_PERMISSION"
    private val generation = AtomicInteger()
    private val state = MutableStateFlow(AudioOutputStatus())
    val status = state.asStateFlow()
    val wirelessDevices = connectedWirelessDevices(context)
    private val systemStream = AtomicInteger()
    val exclusive get() = state.value.mode == AudioOutputMode.USB
    @Volatile private var session: UsbSession? = null
    @Volatile private var pending: UsbDevice? = null
    private var registered = false

    /** Restoring an exclusive preference never claims a device or enables speaker fallback. */
    fun restoreMode(mode: AudioOutputMode) {
        if (mode == state.value.mode) return
        if (mode == AudioOutputMode.USB) disconnect(AudioProblem.NO_DEVICE) else disconnect()
    }

    fun devices() = manager?.deviceList?.values.orEmpty().filter { d ->
        (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == 1 }
    }.sortedBy { it.deviceId }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = pending ?: session?.device ?: return
            if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                if (manager?.deviceList?.get(device.deviceName) != device) disconnect(AudioProblem.DISCONNECTED)
            } else if (intent.action == permission && pending != null) {
                if (manager?.hasPermission(device) == true) attach(device)
                else disconnect(AudioProblem.PERMISSION)
            }
        }
    }

    /** Selection persists after an error. Only an explicit switch can enable system audio again. */
    fun disconnect(reason: AudioProblem? = null) {
        generation.incrementAndGet()
        systemStream.incrementAndGet()
        pending = null
        stop()
        val previous = session
        session = null
        state.value = if (reason == null) AudioOutputStatus()
            else AudioOutputStatus(mode = AudioOutputMode.USB, problem = reason)
        if (registered) {
            context.unregisterReceiver(receiver)
            registered = false
        }
        if (previous != null) connections.execute { previous.close() }
    }

    fun connect(device: UsbDevice?) {
        disconnect(AudioProblem.NO_DEVICE)
        if (device == null || manager == null) return
        state.value = AudioOutputStatus(mode = AudioOutputMode.USB, requested = device.productName)
        pending = device
        try {
            val filter = IntentFilter(permission).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, filter)
            registered = true
            if (manager.hasPermission(device)) attach(device)
            else manager.requestPermission(device, PendingIntent.getBroadcast(context, device.deviceId,
                Intent(permission).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE))
        } catch (_: Exception) { disconnect(AudioProblem.PERMISSION) }
    }

    private fun attach(device: UsbDevice) {
        val token = generation.incrementAndGet()
        connections.execute {
            if (token != generation.get()) return@execute
            val opened = runCatching {
                val conn = checkNotNull(manager?.openDevice(device))
                try { UsbSession(conn, device) } catch (e: Throwable) { conn.close(); throw e }
            }.onFailure {
                android.util.Log.w("UsbAudio", "DAC connection failed", it)
            }.getOrNull()
            android.os.Handler(context.mainLooper).post {
                if (token != generation.get()) opened?.close()
                else if (opened == null) disconnect(AudioProblem.USB_CONNECTION)
                else {
                    pending = null
                    session = opened
                    state.value = AudioOutputStatus(AudioOutputMode.USB, device.productName ?: device.deviceName,
                        opened.formats.map { it.description }.distinct(), volumeDb = opened.volumeDb)
                }
            }
        }
    }

    fun volume(up: Boolean) {
        val current = session ?: return
        Thread({
            val value = current.adjustVolume(up)
            if (session === current) state.update { it.copy(volumeDb = value) }
        }, "USB-volume").start()
    }

    internal fun fail(problem: AudioProblem) {
        state.update { it.copy(problem = it.problem ?: problem, negotiated = null, bufferFrames = 0) }
        if (exclusive && (problem == AudioProblem.STREAM || problem == AudioProblem.USB_CONNECTION)) {
            val token = generation.get()
            android.os.Handler(context.mainLooper).post {
                if (generation.get() == token) disconnect(problem)
            }
        }
    }

    internal fun reportUnderruns(count: Int) {
        state.update { it.copy(underruns = count) }
    }

    internal fun resolveRate(default: Int, depth: AudioBitDepth): Int =
        session?.formats?.choosePcm(null, depth)?.rate ?: default

    internal fun open(rate: Int, stereo: Boolean, depth: AudioBitDepth): AudioOutput? {
        val resolved = if (depth == AudioBitDepth.AUTO) {
            if (rate > 96000) AudioBitDepth.FLOAT32 else AudioBitDepth.PCM16
        } else depth
        val request = "$rate Hz / " + if (depth == AudioBitDepth.AUTO) "Auto" else label(depth)
        if (exclusive) {
            val usb = session ?: return missingDevice()
            return usbOutput(usb, usb.formats.choosePcm(rate, depth), stereo, request)
        }
        // A replacement track can be opened before the old one is released.
        val token = systemStream.incrementAndGet()
        val output = systemOutput(rate, stereo, resolved) { routes ->
            state.update { current ->
                if (token != systemStream.get() || current.mode != AudioOutputMode.SYSTEM) current
                else current.copy(systemRoutes = routes)
            }
        }
        state.update { current ->
            if (current.mode != AudioOutputMode.SYSTEM) current else AudioOutputStatus(requested = request,
                negotiated = output?.let { "$rate Hz / ${label(resolved)}" }, channels = if (stereo) 2 else 1,
                bufferFrames = output?.bufferSizeInFrames ?: 0,
                problem = if (output == null) AudioProblem.UNSUPPORTED else null)
        }
        if (exclusive) {
            output?.close()
            return null
        }
        return output
    }

    private fun label(depth: AudioBitDepth) = if (depth == AudioBitDepth.FLOAT32) "Float32" else "${depth.bytes * 8} bit"

    private fun missingDevice(): AudioOutput? {
        fail(AudioProblem.NO_DEVICE)
        return null
    }

    private fun usbOutput(usb: UsbSession, profile: UsbProfile?, stereo: Boolean, request: String): AudioOutput? {
        state.update { it.copy(requested = request, negotiated = null, problem = null, underruns = 0, bufferFrames = 0) }
        if (profile == null) {
            fail(AudioProblem.UNSUPPORTED)
            return null
        }
        val output = try {
            usb.open(profile, stereo)
        } catch (e: Exception) {
            android.util.Log.w("UsbAudio", "Cannot open ${profile.description}", e)
            if (session === usb) fail(AudioProblem.USB_CONNECTION)
            return null
        }
        state.update { it.copy(negotiated = profile.description, channels = 2, bufferFrames = output.bufferSizeInFrames) }
        return output
    }

    internal fun playFile(input: InputStream, mode: DsdMode, gate: PlaybackGate? = null) {
        var stream: AudioOutput? = null
        var format: SourceFormat? = null
        var packer: DsdPacker? = null
        var frameBytes = 0
        var frames = 0L
        var started = false
        var previous = 0L
        var played = 0L
        fun updateClock(out: AudioOutput) {
            val head = out.playbackHeadPosition.toLong() and 0xffffffffL
            played += (head - previous) and 0xffffffffL
            previous = head
        }
        val scratch = ByteArray(framesPerBlock(MAX_PCM_RATE) * 8)
        fun send(data: ByteArray, size: Int) {
            val out = checkNotNull(stream)
            try {
                gate?.checkpoint(out, started)
                if (Thread.interrupted()) throw InterruptedException()
                out.writeBytes(data, size)
                if (started) updateClock(out)
            } catch (e: java.io.IOException) {
                fail(AudioProblem.STREAM)
                throw e
            }
            frames += size / frameBytes
            if (!started && frames >= out.bufferSizeInFrames / 2) {
                out.play()
                started = true
            }
        }
        state.update { it.copy(problem = null, requested = null, negotiated = null, bufferFrames = 0) }
        try {
            LosslessReader(input) { source, data, count ->
                if (Thread.interrupted()) throw InterruptedException()
                if (format == null) {
                    format = source
                    if (source.pcm != null && !exclusive) {
                        stream = open(source.rate, true, source.pcm)
                        frameBytes = source.pcm.bytes * 2
                    } else {
                        val usb = session
                        if (usb == null) {
                            fail(AudioProblem.NO_DEVICE)
                            throw InterruptedException()
                        }
                        val profile = if (source.pcm != null) usb.formats.choosePcm(source.rate, source.pcm)
                        else usb.formats.find {
                            if (mode == DsdMode.DOP) it.wire == Wire.DOP && it.rate * 16 == source.rate
                            else it.wire in listOf(Wire.DSD_LE, Wire.DSD_BE) && it.rate * 32 == source.rate
                        }
                        if (profile == null && source.pcm == null) {
                            state.update { it.copy(requested = source.description, problem = AudioProblem.DSD_PROFILE,
                                negotiated = null, bufferFrames = 0) }
                            throw InterruptedException()
                        }
                        stream = usbOutput(usb, profile, true, source.description)
                        if (profile != null) {
                            frameBytes = 2 * profile.slot
                            if (source.pcm == null) packer = DsdPacker(profile.wire, profile.slot)
                        }
                    }
                    if (stream == null) throw InterruptedException()
                }
                require(source == format)
                if (source.pcm == null) checkNotNull(packer).pack(data, count, ::send)
                else {
                    val width = source.pcm.bytes
                    val padding = frameBytes / 2 - width
                    var offset = 0
                    while (offset < count) {
                        val n = minOf((count - offset) / (width * 2), framesPerBlock(source.rate))
                        var pos = 0
                        if (padding == 0) {
                            data.copyInto(scratch, 0, offset, offset + n * frameBytes)
                            offset += n * frameBytes
                        } else repeat(n * 2) {
                            repeat(padding) { scratch[pos++] = 0 }
                            repeat(width) { scratch[pos++] = data[offset++] }
                        }
                        send(scratch, n * frameBytes)
                    }
                }
            }.play()
            packer?.finish(::send)
            val out = checkNotNull(stream)
            if (!started && !exclusive) out.play()
            try { out.drain() } catch (e: java.io.IOException) {
                fail(AudioProblem.STREAM)
                throw e
            }
            var deadline = android.os.SystemClock.elapsedRealtime() + 3000
            while (played < frames) {
                val before = android.os.SystemClock.elapsedRealtime()
                gate?.checkpoint(out, true)
                deadline += android.os.SystemClock.elapsedRealtime() - before
                updateClock(out)
                if (android.os.SystemClock.elapsedRealtime() > deadline) {
                    fail(AudioProblem.STREAM)
                    return
                }
                if (played < frames) Thread.sleep(8)
            }
        } finally { stream?.close() }
    }
}

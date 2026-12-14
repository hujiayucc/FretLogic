package com.hujiayucc.fretlogic.core.audio

import com.hujiayucc.fretlogic.core.audio.hifi.*
import com.hujiayucc.fretlogic.core.audio.model.*
import com.hujiayucc.fretlogic.core.audio.playback.*
import com.hujiayucc.fretlogic.core.audio.engine.KarplusStrongSynth
import com.hujiayucc.fretlogic.core.audio.engine.StringDelay
import com.hujiayucc.fretlogic.core.audio.engine.routeKind
import android.media.AudioDeviceInfo
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.*

class HiFiTest {
    @Test fun wirelessRoutesDistinguishMediaCallsAndNonBluetoothOutputs() {
        assertEquals(SystemRouteKind.A2DP, routeKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals(SystemRouteKind.SCO, routeKind(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        for (type in listOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST)) {
            assertEquals(SystemRouteKind.LE_AUDIO, routeKind(type))
            assertTrue(routeKind(type).wireless)
        }
        assertEquals(SystemRouteKind.SPEAKER, routeKind(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(routeKind(AudioDeviceInfo.TYPE_WIRED_HEADPHONES).wireless)
        assertFalse(routeKind(AudioDeviceInfo.TYPE_USB_HEADSET).wireless)
        assertFalse(routeKind(AudioDeviceInfo.TYPE_UNKNOWN).wireless)
    }

    private fun renderer(rate: Int): ScorePcmRenderer {
        val tab = TablatureScore(240, 1, 4, 1f, 2, 2, 1,
            listOf(TablatureScoreEvent(1, 0, 2, "PICK", listOf(TablatureNoteEvent(2, 3)))))
        return ScorePcmRenderer.tablature(tab, TuningCatalog.get(TuningPresetId.STANDARD), 0, 240,
            SoundBankPreset.ACOUSTIC_STEEL, 0.6f, false, false, false, sampleRate = rate)
    }

    @Test fun everyClockKeepsPitchAndRendersFiniteStereo() {
        for (rate in AudioQualityMode.entries.mapNotNull { it.config?.sampleRateHz }) {
            val low = StringDelay().apply { tune(rate, 16.3516, 2.0, 1.0) }
            assertEquals(16.3516, low.frequency)
            val score = renderer(rate)
            assertEquals((rate * 5L + 2) / 4, score.remainingFrames)
            val mix = DoubleArray(16384)
            assertEquals(8192, score.renderTimed(mix) { _, _ -> })
            assertTrue(mix.all { it.isFinite() && it in -1.0..1.0 })
            assertTrue(mix.indices.any { it % 2 == 0 && mix[it] != mix[it + 1] })
            assertEquals(0, score.nonFiniteSamples)
        }
    }

    @Test fun liveSynthKeepsTheLowStringWhenEnteringAndLeaving768k() {
        val synth = KarplusStrongSynth(384000, 12)
        synth.soundBank = SoundBankPreset.ELECTRIC_CLEAN
        synth.triggerNote(12, 0.6f, -1)
        val block = FloatArray(4096)
        for (rate in listOf(384000, 768000, 48000)) {
            synth.reconfigure(rate, 12)
            repeat(12) { synth.renderBuffer(block, block.size) }
            assertTrue(block.all { it.isFinite() && it in -1f..1f })
            assertTrue(block.any { kotlin.math.abs(it) > 0.00001f }, "Silent at $rate")
        }
    }

    @Test fun highResolutionExportsHaveRealPrecisionAndExactDuration() {
        val dir = File("build/hifi").apply { mkdirs() }
        val formats = AudioBitDepth.entries.drop(1).map { it to if (it == AudioBitDepth.PCM32) 384000 else 192000 }
        for ((depth, rate) in formats + (AudioBitDepth.PCM32 to 768000)) {
            val file = File(dir, if (rate == 768000) "PCM32-768k.wav" else "$depth.wav")
            WavExporter.writeScore(file, renderer(rate), depth)
            val bytes = file.readBytes()
            val floating = depth == AudioBitDepth.FLOAT32
            val start = if (floating) 56 else 44
            assertEquals(start + rate * 5 / 4 * 2 * depth.bytes, bytes.size)
            assertEquals(rate, bytes.le(24, 4))
            assertEquals(depth.bytes * 8, bytes.le(34, 2))
            assertEquals(if (floating) 3 else 1, bytes.le(20, 2))
            if (floating) {
                val samples = ByteBuffer.wrap(bytes, start, bytes.size - start).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                var peak = 0f
                while (samples.hasRemaining()) peak = maxOf(peak, kotlin.math.abs(samples.get()))
                assertTrue(peak in 0.01f..0.95f)
            } else {
                val out = ByteArrayOutputStream()
                LosslessReader(bytes.inputStream()) { format, buffer, n ->
                    assertEquals(SourceFormat(rate, depth), format)
                    out.write(buffer, 0, n)
                }.play()
                assertContentEquals(bytes.copyOfRange(start, bytes.size), out.toByteArray())
                assertTrue((start until start + 30000 step depth.bytes).map { bytes[it] }.distinct().size > 128)
            }
        }
        val header = WavExporter.header(384000, 600_000_000, AudioBitDepth.PCM32)
        assertEquals("RF64", header.decodeToString(0, 4))
        assertEquals(4800000000L, ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getLong(28))
    }

    @Test fun finalQuantizationUsesLowerBitsAndLeftAlignsUsbSamples() {
        val mix = doubleArrayOf(0.0, 0.5, 0.500012345, -1.0)
        val slot = PcmEncoder(AudioBitDepth.PCM24, 4, 4).encode(mix, 0, 4)
        for (i in 0..3) assertEquals(0, slot.u(4 * i))
        assertTrue(slot.le(8, 4) - slot.le(4, 4) in 25000..28000)
        val wide = PcmEncoder(AudioBitDepth.PCM32, 4).encode(mix, 0, 4)
        assertTrue(wide.le(8, 4) - wide.le(4, 4) in 26508..26514)
    }

    @Test fun dsfAndDffHaveIdenticalCanonicalStereoBytes() {
        val dsf = ByteBuffer.allocate(92 + 8192).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("DSD ".toByteArray()).putLong(28).putLong(capacity().toLong()).putLong(0)
            put("fmt ".toByteArray()).putLong(52)
            listOf(1, 0, 2, 2, 2822400, 1).forEach { putInt(it) }
            putLong(16).putInt(4096).putInt(0)
            put("data".toByteArray()).putLong(8204)
            put(1).put(2)
            position(92 + 4096)
            put(4).put(8)
        }.array()
        val dff = ByteBuffer.allocate(102).apply {
            put("FRM8".toByteArray()).putLong(94).put("DSD ".toByteArray())
            put("PROP".toByteArray()).putLong(58).put("SND ".toByteArray())
            put("FS  ".toByteArray()).putLong(4).putInt(2822400)
            put("CHNL".toByteArray()).putLong(10).putShort(2).put("SLFTSRGT".toByteArray())
            put("CMPR".toByteArray()).putLong(4).put("DSD ".toByteArray())
            put("DSD ".toByteArray()).putLong(4).put(byteArrayOf(-128, 32, 64, 16))
        }.array()
        for (file in listOf(dsf, dff)) {
            val out = ByteArrayOutputStream()
            LosslessReader(file.inputStream()) { format, buf, n ->
                assertEquals(SourceFormat(2822400, null), format)
                out.write(buf, 0, n)
            }.play()
            assertContentEquals(byteArrayOf(-128, 32, 64, 16), out.toByteArray())
            assertFails { LosslessReader(file.copyOf(file.size - 1).inputStream()) { _, _, _ -> }.play() }
        }
        "DST ".toByteArray().copyInto(dff, 82)
        assertFails { LosslessReader(dff.inputStream()) { _, _, _ -> }.play() }
    }

    @Test fun dopMarkersAndNativeByteOrderSurviveSplitReads() {
        fun convert(wire: Wire, slot: Int): ByteArray {
            val packer = DsdPacker(wire, slot)
            val out = ByteArrayOutputStream()
            for (b in 1..8) packer.pack(byteArrayOf(b.toByte()), 1) { data, n -> out.write(data, 0, n) }
            return out.toByteArray()
        }
        assertContentEquals(byteArrayOf(3,1,5,4,2,5,7,5,-6,8,6,-6), convert(Wire.DOP, 3))
        assertContentEquals(byteArrayOf(1,3,5,7,2,4,6,8), convert(Wire.DSD_BE, 4))
        assertContentEquals(byteArrayOf(7,5,3,1,8,6,4,2), convert(Wire.DSD_LE, 4))
        assertNull(UsbDescriptors.nativeWire(0x16d0, 0x071a, 0x1234))
        assertEquals(Wire.DSD_LE, UsbDescriptors.nativeWire(0x16d0, 0x071a, 0x199))
        assertEquals(Wire.DSD_BE, UsbDescriptors.nativeWire(0x2772, 0x0230, 1))
    }

    @Test fun uac1NegotiationNeverDowngradesAnExplicitFormat() {
        val raw = byteArrayOf(18,1) + ByteArray(16) + byteArrayOf(
            9,4,0,0,0,1,1,0,0, 9,4,1,1,1,1,2,0,0, 7,36,1,1,1,1,0,
            14,36,2,1,2,3,24,2,-128,-69,0,0,119,1,
            9,5,1,9,88,2,1,0,0, 7,37,1,1,0,0,0)
        val options = UsbDescriptors.parse(raw, false) { _, _, _, _ -> null }
        assertEquals(listOf(48000, 96000), options.map { it.rate })
        assertNull(options.choosePcm(192000, AudioBitDepth.AUTO))
        assertNull(options.choosePcm(96000, AudioBitDepth.PCM16))
        assertNull(options.choosePcm(96000, AudioBitDepth.FLOAT32))
        assertEquals(24, options.choosePcm(null, AudioBitDepth.AUTO)?.bits)
        assertFails { UsbDescriptors.parse(raw + byteArrayOf(0), false) { _, _, _, _ -> null } }
    }

    @Test fun uac2RequiresExplicitFeedbackAndFiltersClockRange() {
        val raw = byteArrayOf(18,1) + ByteArray(16) + byteArrayOf(
            9,4,0,0,0,1,1,32,0, 8,36,10,5,3,3,0,0, 8,36,2,1,1,1,0,5,
            9,4,1,1,2,1,2,32,0, 16,36,1,1,0,1,1,0,0,0,2,3,0,0,0,0,
            6,36,2,1,4,24, 7,5,1,5,-120,1,1)
        val io = ClassRead { _, _, index, n ->
            assertEquals(5 shl 8, index)
            ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN).putShort(1)
                .putInt(192000).putInt(768000).putInt(192000).array().copyOf(n)
        }
        assertTrue(UsbDescriptors.parse(raw, true, io).isEmpty())
        val complete = raw + byteArrayOf(7,5,-127,17,4,0,4)
        assertTrue(UsbDescriptors.parse(complete, true, 1) { _, _, _, _ ->
            fail("Must not query the clock of an unclaimed audio function")
        }.isEmpty())
        val options = UsbDescriptors.parse(complete, true, 0, io)
        assertEquals(listOf(192000, 384000), options.map { it.rate })
        assertNull(options.choosePcm(768000, AudioBitDepth.PCM24))
        val wide = complete.copyOf().apply {
            // High-speed endpoint with a 776-byte packet and 32-bit subslots.
            this[raw.size - 3] = 8
            this[raw.size - 2] = 3
        }
        val high = UsbDescriptors.parse(wide, true, 0, io)
        assertEquals(768000, high.choosePcm(768000, AudioBitDepth.PCM24)?.rate)
        assertEquals(129, options.first().feedback)
        assertTrue(options.all { it.wire == Wire.PCM && it.slot == 4 })
    }
}

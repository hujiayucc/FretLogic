package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.audio.model.SoundBankPreset
import com.hujiayucc.fretlogic.core.audio.playback.ScorePcmRenderer
import com.hujiayucc.fretlogic.core.audio.playback.WavExporter
import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.engine.ChordParser
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.RhythmPatternId
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.model.TuningPresetId
import com.hujiayucc.fretlogic.core.theory.registry.PresetCatalog
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.decode.SpeexResampler
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object GoldenSampleFixtures {

    data class GoldenCase(
        val id: String,
        val tuning: Tuning,
        val capo: Int = 0,
        val render44100Mono: () -> FloatArray
    )

    private val standard = TuningCatalog.get(TuningPresetId.STANDARD)
    private val halfStepDown = TuningCatalog.get(TuningPresetId.HALF_STEP_DOWN)

    fun allCases(): List<GoldenCase> = listOf(
        GoldenCase("01_single_note_scale", standard) {
            // C major 1-octave scale ascending & descending on strings 5..1 at 100 BPM
            val notes = listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(5, 3))),
                TablatureScoreEvent(1, 4, 4, "PICK", listOf(TablatureNoteEvent(4, 0))),
                TablatureScoreEvent(1, 8, 4, "PICK", listOf(TablatureNoteEvent(4, 2))),
                TablatureScoreEvent(1, 12, 4, "PICK", listOf(TablatureNoteEvent(4, 3))),
                TablatureScoreEvent(2, 0, 4, "PICK", listOf(TablatureNoteEvent(3, 0))),
                TablatureScoreEvent(2, 4, 4, "PICK", listOf(TablatureNoteEvent(3, 2))),
                TablatureScoreEvent(2, 8, 4, "PICK", listOf(TablatureNoteEvent(2, 0))),
                TablatureScoreEvent(2, 12, 4, "PICK", listOf(TablatureNoteEvent(2, 1)))
            )
            val score = TablatureScore(100, 4, 4, 4f, 4, 16, 2, notes)
            renderTablatureMono44100(score, standard, 0)
        },
        GoldenCase("02_arpeggio_cgamf", standard) {
            val voicings = listOf("C", "G", "Am", "F").map { symbol ->
                VoicingGenerator.generate(ChordParser.parse(symbol)!!, standard, 0, 1).first()
            }
            val pattern = PresetCatalog.getRhythmPattern(RhythmPatternId.ARPEGGIO_53231323)
            WavExporter.renderProgression(
                voicings = voicings,
                pattern = pattern,
                bpm = 90,
                durationSec = 11.0f,
                sampleRate = 44100,
                maxVoices = 12
            )
        },
        GoldenCase("03_strum_cgamf", standard) {
            val voicings = listOf("C", "G", "Am", "F").map { symbol ->
                VoicingGenerator.generate(ChordParser.parse(symbol)!!, standard, 0, 1).first()
            }
            val pattern = PresetCatalog.getRhythmPattern(RhythmPatternId.FOLK_STRUM)
            WavExporter.renderProgression(
                voicings = voicings,
                pattern = pattern,
                bpm = 100,
                durationSec = 10.0f,
                sampleRate = 44100,
                maxVoices = 12
            )
        },
        GoldenCase("04_fingerstyle_sustain", standard) {
            // Bass root sustain over treble melody
            val events = listOf(
                TablatureScoreEvent(
                    1, 0, 16, "CHORD",
                    listOf(
                        TablatureNoteEvent(5, 3, "LET_RING", 0.92f, durationTicks = 16),
                        TablatureNoteEvent(2, 1, "PICK", 0.85f, durationTicks = 4)
                    )
                ),
                TablatureScoreEvent(1, 4, 4, "PICK", listOf(TablatureNoteEvent(1, 0, "PICK", 0.88f, durationTicks = 4))),
                TablatureScoreEvent(1, 8, 4, "PICK", listOf(TablatureNoteEvent(1, 3, "PICK", 0.90f, durationTicks = 4))),
                TablatureScoreEvent(1, 12, 4, "PICK", listOf(TablatureNoteEvent(2, 1, "PICK", 0.85f, durationTicks = 4))),
                TablatureScoreEvent(
                    2, 0, 16, "CHORD",
                    listOf(
                        TablatureNoteEvent(6, 3, "LET_RING", 0.92f, durationTicks = 16),
                        TablatureNoteEvent(3, 0, "PICK", 0.85f, durationTicks = 8)
                    )
                ),
                TablatureScoreEvent(2, 8, 8, "PICK", listOf(TablatureNoteEvent(2, 0, "PICK", 0.86f, durationTicks = 8)))
            )
            val score = TablatureScore(88, 4, 4, 4f, 4, 16, 2, events)
            renderTablatureMono44100(score, standard, 0)
        },
        GoldenCase("05_half_step_down", halfStepDown) {
            val events = listOf(
                TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(6, 0, "PICK", 0.90f))),
                TablatureScoreEvent(1, 4, 4, "PICK", listOf(TablatureNoteEvent(5, 2, "PICK", 0.88f))),
                TablatureScoreEvent(1, 8, 4, "PICK", listOf(TablatureNoteEvent(4, 2, "PICK", 0.88f))),
                TablatureScoreEvent(1, 12, 4, "PICK", listOf(TablatureNoteEvent(3, 1, "PICK", 0.86f))),
                TablatureScoreEvent(
                    2, 0, 16, "CHORD",
                    listOf(
                        TablatureNoteEvent(6, 0, "PICK", 0.90f, durationTicks = 16),
                        TablatureNoteEvent(4, 2, "PICK", 0.85f, durationTicks = 16),
                        TablatureNoteEvent(2, 0, "PICK", 0.85f, durationTicks = 16)
                    )
                )
            )
            val score = TablatureScore(96, 4, 4, 4f, 4, 16, 2, events)
            renderTablatureMono44100(score, halfStepDown, 0)
        }
    )

    private fun renderTablatureMono44100(score: TablatureScore, tuning: Tuning, capo: Int): FloatArray {
        val bank = SoundBankPreset.ACOUSTIC_STEEL
        val renderer = ScorePcmRenderer.tablature(
            score = score,
            tuning = tuning,
            capo = capo,
            bpm = score.bpm,
            bank = bank,
            brightness = bank.brightness,
            loop = false,
            countIn = false,
            metronome = false,
            sampleRate = 44100
        )
        val out = ArrayList<FloatArray>()
        val block = ShortArray(2048)
        var total = 0
        while (!renderer.finished) {
            val frames = renderer.render(block) {}
            if (frames <= 0) break
            val mono = FloatArray(frames) { i ->
                ((block[i * 2].toInt() + block[i * 2 + 1].toInt()) * 0.5f) / 32768f
            }
            out += mono
            total += frames
        }
        val merged = FloatArray(total)
        var offset = 0
        for (c in out) {
            System.arraycopy(c, 0, merged, offset, c.size)
            offset += c.size
        }
        return merged
    }

    fun resampleTo22050(pcm44100: FloatArray): FloatArray {
        SpeexResampler(44100, 22050, quality = 5).use { resampler ->
            val chunks = ArrayList<FloatArray>()
            var total = 0
            val block = 4096
            var pos = 0
            while (pos < pcm44100.size) {
                val len = minOf(block, pcm44100.size - pos)
                val slice = if (pos == 0 && len == pcm44100.size) pcm44100 else pcm44100.copyOfRange(pos, pos + len)
                val out = resampler.process(slice)
                if (out.isNotEmpty()) {
                    chunks += out
                    total += out.size
                }
                pos += len
            }
            val merged = FloatArray(total)
            var outOffset = 0
            for (c in chunks) {
                System.arraycopy(c, 0, merged, outOffset, c.size)
                outOffset += c.size
            }
            return merged
        }
    }

    fun exportAllWavs(dir: File) {
        dir.mkdirs()
        for (c in allCases()) {
            val pcm22050 = resampleTo22050(c.render44100Mono())
            WavExporter.writeMono16BitWav(File(dir, "${c.id}.wav"), pcm22050, 22050)
        }
    }

    fun readMonoWavFloat(file: File): FloatArray {
        val bytes = file.readBytes()
        require(bytes.size >= 44) { "Invalid WAV file: $file" }
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 1
        var bitsPerSample = 16
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(pos + 4)
            val dataStart = pos + 8
            if (chunkId == "fmt ") {
                channels = bb.getShort(dataStart + 2).toInt()
                bitsPerSample = bb.getShort(dataStart + 14).toInt()
            } else if (chunkId == "data") {
                require(bitsPerSample == 16) { "Only 16-bit WAV supported in test loader" }
                val frameCount = chunkSize / (channels * 2)
                return FloatArray(frameCount) { f ->
                    var sum = 0f
                    for (ch in 0 until channels) {
                        val s = bb.getShort(dataStart + (f * channels + ch) * 2)
                        sum += s / 32768f
                    }
                    (sum / channels).coerceIn(-1f, 1f)
                }
            }
            pos = dataStart + chunkSize + (chunkSize and 1)
        }
        error("No data chunk in WAV: $file")
    }
}

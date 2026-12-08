package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.transcribe.api.AudioDecoder
import com.hujiayucc.fretlogic.core.transcribe.api.NoteTranscriber
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedNote
import com.hujiayucc.fretlogic.core.transcribe.api.QuantizedSequence
import com.hujiayucc.fretlogic.core.transcribe.api.RawNoteEvent
import com.hujiayucc.fretlogic.core.transcribe.api.StemSeparator
import com.hujiayucc.fretlogic.core.transcribe.api.StereoPcm
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionConfig
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionPipeline
import com.hujiayucc.fretlogic.core.transcribe.api.TranscriptionStage
import com.hujiayucc.fretlogic.core.transcribe.cache.FileRawTranscriptionCache
import com.hujiayucc.fretlogic.core.transcribe.mapping.ChromaChordDetector
import com.hujiayucc.fretlogic.core.transcribe.mapping.SamePitchStringSwitcher
import com.hujiayucc.fretlogic.core.transcribe.mapping.ViterbiTabMapper
import com.hujiayucc.fretlogic.core.transcribe.postprocess.DefaultGuitarNoteCleaner
import com.hujiayucc.fretlogic.core.transcribe.rhythm.DefaultRhythmQuantizer
import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelDescriptor
import com.hujiayucc.fretlogic.core.transcribe.separate.StemModelManager
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PipelineAndFeaturesTest {

    @Test
    fun pipelineEmitsRealtimeProgressRoutesStemSeparationAndRecomputes() = runBlocking {
        val tempRoot = Files.createTempDirectory("fretlogic-pipeline-test").toFile()
        try {
            var stereoDecodeCalled = false
            var separatorCalled = false

            val fakeDecoder = object : AudioDecoder {
                override suspend fun decodeToMono22050(
                    uri: String,
                    maxDurationSec: Double,
                    clipStartSec: Double?,
                    clipEndSec: Double?,
                    onProgress: (Float) -> Unit
                ): FloatArray {
                    error("Should route through decodeToStereo44100 when stem separation is active")
                }

                override suspend fun decodeToStereo44100(
                    uri: String,
                    maxDurationSec: Double,
                    clipStartSec: Double?,
                    clipEndSec: Double?,
                    onProgress: (Float) -> Unit
                ): StereoPcm {
                    stereoDecodeCalled = true
                    onProgress(0.25f)
                    onProgress(0.75f)
                    onProgress(1.0f)
                    return StereoPcm(FloatArray(44100), FloatArray(44100), 44100)
                }
            }

            val fakeSeparator = object : StemSeparator {
                override fun isModelAvailable(): Boolean = true
                override suspend fun extractGuitarStem22050(
                    stereo44100: StereoPcm,
                    onProgress: (Float) -> Unit
                ): FloatArray {
                    separatorCalled = true
                    onProgress(0.30f)
                    onProgress(0.80f)
                    onProgress(1.0f)
                    return FloatArray(22050)
                }
            }

            val fakeNotes = listOf(
                RawNoteEvent(midiPitch = 40, startTimeSec = 0.25, endTimeSec = 0.70, confidence = 0.92f),
                RawNoteEvent(midiPitch = 45, startTimeSec = 0.75, endTimeSec = 1.20, confidence = 0.45f)
            )
            val fakeTranscriber = object : NoteTranscriber {
                override suspend fun transcribe(
                    pcm22050: FloatArray,
                    onsetThreshold: Float,
                    frameThreshold: Float,
                    minNoteDurationMs: Int,
                    onProgress: (Float) -> Unit
                ): List<RawNoteEvent> {
                    onProgress(0.20f)
                    onProgress(0.65f)
                    onProgress(1.0f)
                    return fakeNotes
                }
            }

            val cache = FileRawTranscriptionCache(tempRoot)
            val pipeline = TranscriptionPipeline(
                decoder = fakeDecoder,
                transcriber = fakeTranscriber,
                cleaner = DefaultGuitarNoteCleaner(),
                quantizer = DefaultRhythmQuantizer(),
                tabMapper = ViterbiTabMapper(),
                cache = cache,
                separator = fakeSeparator
            )

            val config = TranscriptionConfig(
                enableStemSeparation = true,
                manualBpm = 120f,
                cleanerMinConfidence = 0.20f
            )
            val stages = pipeline.transcribe("content://test/song.wav", config).toList()

            assertTrue(stereoDecodeCalled, "decodeToStereo44100 should have been called")
            assertTrue(separatorCalled, "extractGuitarStem22050 should have been called")
            assertTrue(stages.count { it is TranscriptionStage.Decoding } >= 2)
            assertTrue(stages.count { it is TranscriptionStage.Separating } >= 2)
            assertTrue(stages.count { it is TranscriptionStage.Transcribing } >= 2)
            assertTrue(stages.any { it is TranscriptionStage.QuantizingAndMapping })

            val completed = stages.last() as TranscriptionStage.Completed
            assertEquals(2, completed.result.score.events.flatMap { it.notes }.size)
            assertNotNull(cache.load(completed.result.raw.cacheId))

            // Instant recompute raising cleanerMinConfidence drops the 0.45f note without re-inferring
            val stricter = pipeline.recomputeFromRaw(
                raw = completed.result.raw,
                config = config.copy(cleanerMinConfidence = 0.75f)
            )
            assertEquals(1, stricter.score.events.flatMap { it.notes }.size)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun samePitchStringSwitcherCyclesUnoccupiedStringsAndRespectsCapo() {
        val standardTuning = listOf(40, 45, 50, 55, 59, 64)
        // G3 (MIDI 55) on string 3 open fret 0; string 4 fret 5, string 5 fret 10, string 6 fret 15
        val noteOn3 = TablatureNoteEvent(stringNumber = 3, fret = 0)
        // Occupy string 4 so switcher skips string 4 -> jumps directly to string 5 fret 10
        val occupiedOn4 = TablatureNoteEvent(stringNumber = 4, fret = 3)
        val event = TablatureScoreEvent(
            measure = 1,
            startTick = 0,
            durationTicks = 4,
            art = "PICK",
            notes = listOf(noteOn3, occupiedOn4)
        )

        val alt1 = SamePitchStringSwitcher.nextAlternativePosition(
            event = event,
            targetNote = noteOn3,
            tuningMidi = standardTuning,
            capoFret = 0,
            maxFret = 22
        )
        assertEquals(TablatureNoteEvent(stringNumber = 5, fret = 10), alt1)

        // Wrap with capoFret = 2: note string 1 fret 0 (sounding 66). Only string 2 fret 5 and string 3 fret 9.. within maxWritten=20.
        val e4Capo2 = TablatureNoteEvent(stringNumber = 1, fret = 0)
        val singleEvent = TablatureScoreEvent(1, 0, 4, "PICK", listOf(e4Capo2))
        val altCapo = SamePitchStringSwitcher.nextAlternativePosition(
            event = singleEvent,
            targetNote = e4Capo2,
            tuningMidi = standardTuning,
            capoFret = 2,
            maxFret = 22
        )
        assertEquals(TablatureNoteEvent(stringNumber = 2, fret = 5), altCapo)

        // When no alternative exists (string 1 fret 22 -> sounding 86), returns null
        val topNote = TablatureNoteEvent(stringNumber = 1, fret = 22)
        assertNull(
            SamePitchStringSwitcher.nextAlternativePosition(
                event = TablatureScoreEvent(1, 0, 4, "PICK", listOf(topNote)),
                targetNote = topNote,
                tuningMidi = standardTuning,
                capoFret = 0,
                maxFret = 22
            )
        )
    }

    @Test
    fun chromaChordDetectorIdentifiesProgressionMeasures() {
        val measureNotes = listOf(
            // Measure 1: C major (C3, E3, G3, C4)
            1 to listOf(48, 52, 55, 60),
            // Measure 2: G7 (G2, B2, D3, F3)
            2 to listOf(43, 47, 50, 53),
            // Measure 3: Am (A2, C3, E3, A3)
            3 to listOf(45, 48, 52, 57),
            // Measure 4: F major (F2, A2, C3, F3)
            4 to listOf(41, 45, 48, 53)
        ).flatMap { (measure, pitches) ->
            pitches.map { pitch ->
                QuantizedNote(
                    midiPitch = pitch,
                    measure = measure,
                    startTick = 0,
                    durationTicks = 16,
                    velocity = 0.9f
                )
            }
        }
        val seq = QuantizedSequence(
            bpm = 120,
            timeSignatureNum = 4,
            beatUnit = 4,
            ticksPerBeat = 4,
            measureTicks = 16,
            measureCount = 4,
            notes = measureNotes
        )

        val marks = ChromaChordDetector.detectMeasureChords(seq)
        assertEquals(listOf("C", "G7", "Am", "F"), marks.map { it.chordSymbol })
        assertEquals(listOf(1, 2, 3, 4), marks.map { it.measure })
    }

    @Test
    fun stemModelManagerImportsVerifiesSha256AndClears() = runBlocking {
        val tempDir = Files.createTempDirectory("fretlogic-stem-mgr-test").toFile()
        val payload = ByteArray(1024) { i -> (i * 31 and 0xFF).toByte() }
        val shaHex = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                    s.getOutputStream().apply {
                        write(header.toByteArray(Charsets.US_ASCII))
                        write(payload)
                        flush()
                    }
                }
            }
        }

        try {
            val mgr = StemModelManager(tempDir)
            assertFalse(mgr.isDefaultModelInstalled())

            // Local import + clear
            val imported = mgr.importLocalModel(ByteArrayInputStream(payload))
            assertTrue(imported.isFile)
            assertTrue(mgr.isDefaultModelInstalled())
            assertEquals(payload.size.toLong(), mgr.installedDefaultSizeBytes())
            assertTrue(mgr.clearDefaultModel())
            assertFalse(mgr.isDefaultModelInstalled())

            val url = "http://127.0.0.1:${server.localPort}/model.onnx"

            // Mismatched SHA-256 must fail and leave model absent
            assertFailsWith<IllegalStateException> {
                mgr.downloadAndVerify(
                    StemModelDescriptor(
                        downloadUrl = url,
                        expectedSha256 = "0".repeat(64)
                    )
                )
            }
            assertFalse(mgr.isDefaultModelInstalled())

            // Matching SHA-256 succeeds and caches installed model + version metadata
            val descV1 = StemModelDescriptor(
                id = "htdemucs_6s_int8_v1",
                version = "1.0.0",
                downloadUrl = url,
                expectedSha256 = shaHex,
                expectedBytes = payload.size.toLong()
            )
            val downloaded = mgr.downloadAndVerify(descV1)
            assertTrue(downloaded.isFile)
            assertEquals(payload.size.toLong(), mgr.installedDefaultSizeBytes())
            val meta = mgr.installedMetadata()
            assertNotNull(meta)
            assertEquals("1.0.0", meta.version)
            assertEquals(shaHex, meta.sha256)
            assertFalse(mgr.needsUpgrade(descV1))
            assertTrue(mgr.needsUpgrade(descV1.copy(version = "1.1.0")))
            assertTrue(mgr.clearDefaultModel())
            assertNull(mgr.installedMetadata())
        } finally {
            server.close()
            serverThread.join(1000)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun stemModelOfficialPresetsAreValidAndManagerFollows302Redirect() = runBlocking {
        assertTrue(StemModelDescriptor.OFFICIAL_GITHUB_URL.startsWith("https://"))
        assertTrue(StemModelDescriptor.OFFICIAL_GITHUB_URL.endsWith("/${StemModelDescriptor.DEFAULT_MODEL_FILE_NAME}"))
        assertTrue(StemModelDescriptor.OFFICIAL_OSS_URL.startsWith("https://"))
        assertTrue(StemModelDescriptor.OFFICIAL_OSS_URL.endsWith("/${StemModelDescriptor.DEFAULT_MODEL_FILE_NAME}"))
        assertTrue(Regex("^[0-9a-f]{64}$").matches(StemModelDescriptor.OFFICIAL_MODEL_SHA256))
        assertEquals(200_054_434L, StemModelDescriptor.OFFICIAL_MODEL_BYTES)

        val tempDir = Files.createTempDirectory("fretlogic-stem-redirect-test").toFile()
        val payload = ByteArray(512) { i -> (i * 17 and 0xFF).toByte() }
        val shaHex = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    val requestLine = reader.readLine() ?: return@use
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    if (requestLine.startsWith("GET /redirect ")) {
                        val resp = "HTTP/1.1 302 Found\r\nLocation: /final.onnx\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        s.getOutputStream().write(resp.toByteArray(Charsets.US_ASCII))
                        s.getOutputStream().flush()
                    } else {
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                        s.getOutputStream().apply {
                            write(header.toByteArray(Charsets.US_ASCII))
                            write(payload)
                            flush()
                        }
                    }
                }
            }
        }

        try {
            val mgr = StemModelManager(tempDir)
            val downloaded = mgr.downloadAndVerify(
                StemModelDescriptor(
                    downloadUrl = "http://127.0.0.1:${server.localPort}/redirect",
                    expectedSha256 = shaHex,
                    expectedBytes = payload.size.toLong()
                )
            )
            assertTrue(downloaded.isFile)
            assertEquals(payload.size.toLong(), downloaded.length())
        } finally {
            server.close()
            serverThread.join(1000)
            tempDir.deleteRecursively()
        }
    }
}

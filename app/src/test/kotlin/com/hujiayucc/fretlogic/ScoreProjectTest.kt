package com.hujiayucc.fretlogic

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.workbench.*
import java.io.*
import java.nio.file.Files
import java.util.zip.*
import kotlin.test.*
import kotlinx.serialization.encodeToString

class ScoreProjectTest {
    private val cfg = TranscriptionConfig()
    private val tab = TablatureScore(120, 4, 4, 4f, 4, 16, 1, emptyList(), listOf(1))
        .withNoteAt(1, 0, 1, TablatureNoteEvent(1, 3)).getOrThrow()
    private val raw = RawTranscription("old", "file:///private.wav", 2.0, 120f, 0.0, emptyList())
    private val draft = AudioDraft(raw, cfg, TranscriptionEditHistory(config = cfg, score = tab))
    private val doc = ScoreDocument(ScoreContent.Tab(tab), Tuning("standard", openMidiNotes = cfg.tuningMidi),
        0, draft = draft).select(1)
    @Test fun snapshotKeepsDraftAndFallsBackWithoutRaw() {
        val saved = projectJson.decodeFromString<ScoreSnapshot>(projectJson.encodeToString(doc.snapshot()))
        assertEquals(doc, saved.restore(raw))
        assertEquals(doc.copy(draft = null), saved.restore(null))
        assertFails { saved.copy(version = 99).restore(raw) }
    }

    @Test fun customDefinitionsTravelWithoutChangingLibrary() {
        val dir = Files.createTempDirectory("portable-chords").toFile()
        val custom = ChordQualitySpec("mine", suffix = "myadd", isCustom = true,
            requiredIntervals = listOf(Interval(0,0,"1"), Interval(3,2,"b3"), Interval(7,4,"5")))
        val marked = tab.copy(chordMarks = listOf(TablatureChordMark(1, 0, "Cmyadd")))
        val document = doc.copy(content = ScoreContent.Tab(marked), draft = null)
        val text = ScoreDocumentCodec.encodeTablature(marked, "standard", cfg.tuningMidi, 0, 120)
        fun read(json: String, library: List<ChordQualitySpec>): ScoreDocument {
            val out = ByteArrayOutputStream()
            ScoreProject.pack(dir, mapOf("score.json" to File(dir,"score.json").apply { writeText(json) }), out)
            return ScoreProject.unpack(dir, out.toByteArray().inputStream(), library)
        }
        try {
            val portable = ScoreProject.portableScore(document, text,
                listOf(custom, custom.copy(id = "unused", suffix = "unused")))
            assertFalse("unused" in portable)
            val imported = read(portable, emptyList())
            assertEquals(listOf(custom), imported.customChordQualities)
            val conflict = listOf(custom.copy(requiredIntervals = listOf(Interval(0,0,"1"))))
            assertEquals(listOf(custom), read(portable, conflict).qualities(conflict))
            val snapshot = projectJson.decodeFromString<ScoreSnapshot>(projectJson.encodeToString(imported.snapshot()))
            assertEquals(portable, ScoreProject.portableScore(snapshot.restore(null), text, conflict))
            assertEquals("Cmyadd", assertFailsWith<MissingChord> { read(text, emptyList()) }.symbol)
            assertEquals(marked, read(text, listOf(custom)).tab)
            assertFails { read(portable.replace("\"mine\"", "\"\""), emptyList()) }
            assertNull(com.hujiayucc.fretlogic.core.theory.engine.ChordParser.parse("Cmyadd"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun portableProjectUsesFreshIdsAndDetectsTampering() {
        val dir = Files.createTempDirectory("project").toFile()
        try {
            val score = ScoreDocumentCodec.encodeTablature(tab, "standard", cfg.tuningMidi, 0, 120)
            assertFalse(score.contains("sourceAudioUri") || score.contains("transcribeCacheId"))
            val entries = mapOf("score.json" to score,
                "transcription/raw.json" to projectJson.encodeToString(raw.copy(cacheId = "", sourceUri = "")),
                "transcription/config.json" to projectJson.encodeToString(draft.settings()),
                "transcription/history.json" to projectJson.encodeToString(draft.history))
                .mapValues { (key, value) -> File(dir, key.substringAfterLast('/')).apply { writeText(value) } }
            val out = ByteArrayOutputStream()
            ScoreProject.pack(dir, entries, out)
            val restored = ScoreProject.unpack(dir, out.toByteArray().inputStream(), emptyList())
            assertEquals(tab, restored.tab)
            val recovered = requireNotNull(restored.draft)
            assertNotEquals(raw.cacheId, recovered.raw.cacheId)
            assertEquals("", recovered.raw.sourceUri)
            assertEquals(draft.history, recovered.history)
            val bad = ByteArrayOutputStream()
            ZipOutputStream(bad).use { zip ->
                ZipInputStream(out.toByteArray().inputStream()).use { input ->
                    while (true) {
                        val item = input.nextEntry ?: break
                        zip.putNextEntry(ZipEntry(item.name))
                        input.copyTo(zip)
                        if (item.name == "score.json") zip.write(32)
                    }
                }
            }
            assertFails { ScoreProject.unpack(dir, bad.toByteArray().inputStream(), emptyList()) }
            val unsafe = ByteArrayOutputStream()
            ZipOutputStream(unsafe).use { it.putNextEntry(ZipEntry("../escape")) }
            assertFails { ScoreProject.unpack(dir, unsafe.toByteArray().inputStream(), emptyList()) }
        } finally { dir.deleteRecursively() }
    }
}

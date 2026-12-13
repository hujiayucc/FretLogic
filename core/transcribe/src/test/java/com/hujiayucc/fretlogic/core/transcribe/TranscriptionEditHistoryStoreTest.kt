package com.hujiayucc.fretlogic.core.transcribe

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.cache.FileRawTranscriptionCache
import com.hujiayucc.fretlogic.core.transcribe.cache.TranscriptionEditHistoryStore
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionScoreRebaser
import java.io.File
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class TranscriptionEditHistoryStoreTest {
    @Test fun versionsRoundTripIndependentlyAndStaleLinksFailClosed() = runBlocking {
        val dir = createTempDirectory().toFile()
        try {
            val cache = FileRawTranscriptionCache(File(dir, "raw"))
            val store = TranscriptionEditHistoryStore(dir)
            val config = TranscriptionConfig()
            val id = UUID.randomUUID().toString()
            val raw = RawTranscription(id, "file:///song.wav", 1.0, 120f, 0.0,
                listOf(RawNoteEvent(64, 0.0, 0.2, 0.9f)))
            cache.save(raw)
            val firstId = UUID.randomUUID().toString()
            val secondId = UUID.randomUUID().toString()
            val score = TablatureScore(120, 4, 4, 4f, 4, 16, 1, emptyList(), listOf(1))
                .withNoteAt(1, 0, 1, TablatureNoteEvent(1, 0)).getOrThrow()
            val manual = score.withNoteAt(1, 4, 2, TablatureNoteEvent(2, 2)).getOrThrow()
            val first = TranscriptionEditHistory(config = config, score = score,
                origins = listOf(NoteOrigin(1, 0, 1, listOf(0))), exportedScore = manual)
            val second = first.copy(config = config.copy(gridOffsetSec = 0.05), exportedScore = score)
            store.save(id, firstId, first)
            store.save(id, secondId, second)
            val encoded = ScoreDocumentCodec.encodeTablature(manual, "standard", config.tuningMidi, 0, 120,
                TablatureDraftMetadata(true, raw.sourceUri, id, firstId))
            val opened = assertIs<ImportedScoreDocument.Tablature>(ScoreDocumentCodec.decode(encoded).getOrThrow())
            val meta = assertNotNull(opened.draftMetadata)
            val source = assertNotNull(cache.load(assertNotNull(meta.transcribeCacheId)))
            val restored = assertNotNull(store.load(source, assertNotNull(meta.transcribeEditHistoryId)))
            assertEquals(first, restored)
            assertEquals(second, store.load(raw, secondId))
            assertEquals(manual, TranscriptionScoreRebaser.merge(restored, opened.score, first).score)
            assertNull(store.load(raw, "../invalid"))
            assertNull(store.load(raw.copy(cacheId = UUID.randomUUID().toString()), firstId))
            File(dir, "$id-$secondId.json").writeText("{")
            assertNull(store.load(raw, secondId))
            cache.delete(id)
            assertNull(cache.load(id))
            assertEquals(manual, opened.score)
        } finally {
            dir.deleteRecursively()
        }
    }
}

package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.score.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

class ScoreRepairTest {
    private val config = ScoreApiConfig("https://example.invalid/v1", "fixture", "test-model", "low")
    private val chords = ConvertedScore.Chords(listOf("C", "G", "Am", "F"))

    private fun tab(): ConvertedScore.Tab {
        val notes = listOf(
            TablatureScoreEvent(1, 0, 4, "PICK", listOf(TablatureNoteEvent(1, 2, "PICK", 0.71f))),
            TablatureScoreEvent(3, 4, 4, "HAMMER", listOf(TablatureNoteEvent(2, 7, "HAMMER", 0.52f)))
        )
        val score = TablatureScore(92, 3, 4, 3f, 4, 12, 4, notes, listOf(2, 4))
            .withEditedEvents(notes).getOrThrow()
        return ConvertedScore.Tab(TablatureImportPreview(score, 3, setOf(4)))
    }

    @Test fun repairSendsOnlyTheReviewedDraftAndStreamsTheChanges() = runBlocking {
        val symbols = ChordSheetTextImporter.parse("[C]private lyric [G]").getOrThrow().progression.bars.map { it.chord.displayName() }
        val patch = """{"repairs":[{"index":2,"chords":["F#m11","G7"]}]}"""
        val converter = ScoreConverter({ config }, pause = {}) { _, body, emit ->
            val request = Json.parseToJsonElement(body).jsonObject
            assertTrue(request.getValue("stream").jsonPrimitive.boolean)
            val messages = request.getValue("messages").jsonArray
            assertEquals("""{"kind":"chords","chords":["C","G"]}""", messages.last().jsonObject.getValue("content").jsonPrimitive.content)
            assertFalse("private lyric" in body)
            assertFalse("image_url" in body)
            assertTrue("repairs" in messages.first().jsonObject.getValue("content").jsonPrimitive.content)
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, patch.take(16)))
            emit(ScoreStreamDelta(ScoreStreamKind.SCORE, patch.drop(16)))
            patch
        }
        val stages = mutableListOf<ScoreStage>()
        val output = StringBuilder()
        val result = converter.repair(ConvertedScore.Chords(symbols), emptyList(),
            { _, _, stage -> stages += stage }, { _, _, delta -> if (delta.kind == ScoreStreamKind.SCORE) output.append(delta.text) })
        assertEquals(patch, output.toString())
        assertEquals(listOf(ScoreStage.PREPARE, ScoreStage.RECEIVE, ScoreStage.PARSE, ScoreStage.VALIDATE), stages)
        assertEquals(listOf("C", "F#m11", "G7"), (result.score as ConvertedScore.Chords).symbols)
        assertEquals(listOf(2), result.changedPositions)
        assertEquals(listOf("C", "G"), symbols)
    }

    @Test fun barPatchesPreserveLayoutUntouchedNotesVelocityAndRestEvidence() {
        val draft = tab()
        val payload = repairPayload(draft)
        val measures = payload.getValue("measures").jsonArray
        assertEquals(JsonNull, measures[1])
        assertEquals(JsonArray(emptyList()), measures[3])
        assertEquals(4, payload.getValue("ticksPerBeat").jsonPrimitive.int)
        val response = """{"repairs":[{"index":2,"notes":[[0,6,1,"PICK"]]},
            {"index":3,"notes":[[4,2,6,"SLIDE"],[4,4,2]]},{"index":4,"notes":[]}]}"""
        val result = applyScoreRepairs(draft, parseScoreObject(response), emptyList(), withImages = true)
        assertEquals(listOf(2, 3), result.changedPositions)
        val preview = (result.score as ConvertedScore.Tab).preview
        val score = preview.score
        assertEquals(draft.preview.score.copy(events = score.events), score)
        assertEquals(3, preview.ignoredNumbers)
        assertEquals(setOf(4), preview.confirmedRestMeasures)
        assertEquals(draft.preview.score.events.filter { it.measure == 1 }, score.events.filter { it.measure == 1 })
        val changed = score.events.single { it.measure == 3 && it.notes.isNotEmpty() }.notes
        assertEquals(listOf(TablatureNoteEvent(2, 6, "SLIDE", 0.52f), TablatureNoteEvent(4, 2)), changed)
        assertEquals(listOf(3), draft.preview.score.events.filter { it.measure > 1 && it.notes.isNotEmpty() }.map { it.measure })
    }

    @Test fun invalidOrAmbiguousChangesDoNotPartiallyReplaceTheDraft() {
        val draft = tab()
        val invalid = listOf(
            """{"kind":"tab","systems":[]}""",
            """{"repairs":[{"index":2,"notes":[[0,1,0]]},{"index":3,"notes":[[12,2,7]]}]}""",
            """{"repairs":[{"index":1,"notes":[[0,7,0]]}]}""",
            """{"repairs":[{"index":0,"notes":[]}]}""",
            """{"repairs":[{"index":2,"notes":[]},{"index":2,"notes":[]}]}""",
            """{"repairs":[{"index":2,"notes":[[0,1,3],[0,1,4]]}]}"""
        )
        invalid.forEach { assertFailsWith<ScoreIssue> { applyScoreRepairs(draft, parseScoreObject(it), emptyList()) } }
        val badChords = """{"repairs":[{"index":1,"chords":["G"]},{"index":2,"chords":["unknown"]}]}"""
        assertFailsWith<ScoreIssue> { applyScoreRepairs(chords, parseScoreObject(badChords), emptyList()) }
        assertEquals("C", chords.symbols.first())
        val unchanged = applyScoreRepairs(draft, parseScoreObject("""{"repairs":[{"index":1,"notes":[[0,1,2]]}]}"""), emptyList())
        assertSame(draft, unchanged.score)
        assertTrue(unchanged.changedPositions.isEmpty())
        assertSame(chords, applyScoreRepairs(chords, parseScoreObject("""{"repairs":[]}"""), emptyList()).score)
    }

    @Test fun pageRepairRetriesIndependentlyAndUsesIndicesFromTheOriginalScore() = runBlocking {
        val draft = ConvertedScore.Chords(listOf("C", "D", "E", "F"), listOf(2, 4))
        val waits = mutableListOf<Pair<Int, Int>>()
        val calls = mutableListOf<Int>()
        val converter = ScoreConverter({ config }, pause = {}) { _, body, _ ->
            val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
            val prompt = messages.last().jsonObject.getValue("content").jsonPrimitive.content
            val page = if ("page 1" in prompt) 1 else 2
            calls += page
            if (calls.count { it == page } == 1) throw ScoreHttpException(503)
            if (page == 1) """{"repairs":[{"index":2,"chords":["Dm","F#m11"]}]}""" else {
                assertTrue(messages.any { "F#m11" in it.toString() })
                """{"repairs":[{"index":4,"chords":["F7"]}]}"""
            }
        }
        val repaired = converter.repair(draft, emptyList(), onRetry = { page, _, _, seconds -> waits += page to seconds })
        val result = repaired.score as ConvertedScore.Chords
        assertEquals(listOf(1, 1, 2, 2), calls)
        assertEquals(listOf(1 to 5, 2 to 5), waits)
        assertEquals(listOf(2, 4), repaired.changedPositions)
        assertEquals(listOf("C", "Dm", "F#m11", "E", "F7"), result.symbols)
        assertEquals(listOf(3, 5), result.pageEnds)
        assertEquals(listOf("C", "D", "E", "F"), draft.symbols)
    }

    @Test fun failedLastPageRepairLeavesOriginalDraftUntouched() = runBlocking {
        val draft = ConvertedScore.Chords(listOf("C", "G"), listOf(1, 2))
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, _, _ ->
            calls++
            """{"repairs":[{"index":1,"chords":["Am"]}]}"""
        }
        assertFailsWith<ScoreIssue> { converter.repair(draft, emptyList()) }
        assertEquals(2, calls)
        assertEquals(listOf("C", "G"), draft.symbols)
    }

    @Test fun cancelAndRetryRepairOfTheSameDraft() = runBlocking {
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val converter = ScoreConverter({ config }, pause = {}) { _, _, emit ->
            if (++calls == 1) {
                emit(ScoreStreamDelta(ScoreStreamKind.SCORE, "{"))
                started.complete(Unit)
                awaitCancellation()
            }
            """{"repairs":[]}"""
        }
        val job = launch { converter.repair(chords, emptyList()) }
        withTimeout(3000) { started.await() }
        job.cancelAndJoin()
        assertSame(chords, converter.repair(chords, emptyList()).score)
    }

    @Test fun barPatchesPreserveDurationAndChordReferenceUnlessFretChanges() {
        val notes = listOf(
            TablatureScoreEvent(
                measure = 1,
                startTick = 0,
                durationTicks = 8,
                art = "PICK",
                notes = listOf(
                    TablatureNoteEvent(1, 0, "PICK", 0.9f, chordReference = true, durationTicks = 8),
                    TablatureNoteEvent(2, 0, "PICK", 0.8f, chordReference = true, durationTicks = 4)
                )
            )
        )
        val score = TablatureScore(96, 4, 4, 4f, 4, 16, 1, notes, listOf(1), listOf(TablatureChordMark(1, 0, "C")))
            .withEditedEvents(notes).getOrThrow()
        val draft = ConvertedScore.Tab(TablatureImportPreview(score, 0))

        val unchangedResponse = """{"repairs":[{"index":1,"notes":[[0,1,0],[0,2,0]]}]}"""
        val unchanged = applyScoreRepairs(draft, parseScoreObject(unchangedResponse), emptyList())
        assertSame(draft, unchanged.score)
        assertTrue(unchanged.changedPositions.isEmpty())

        val partialEditResponse = """{"repairs":[{"index":1,"notes":[[0,1,0,"STRUM_UP"],[0,2,3]]}]}"""
        val repaired = applyScoreRepairs(draft, parseScoreObject(partialEditResponse), emptyList())
        assertEquals(listOf(1), repaired.changedPositions)
        val updatedNotes = (repaired.score as ConvertedScore.Tab).preview.score.events.single { it.notes.isNotEmpty() }.notes
        assertEquals(
            listOf(
                TablatureNoteEvent(1, 0, "STRUM_UP", 0.9f, chordReference = true, durationTicks = 8),
                TablatureNoteEvent(2, 3, "PICK", 0.8f, chordReference = false, durationTicks = 4)
            ),
            updatedNotes
        )
    }

    @Test fun draftOnlyRepairCannotFillAnUnknownMeasureOrRetry() = runBlocking {
        var calls = 0
        val converter = ScoreConverter({ config }, pause = { fail("unexpected retry") }) { _, _, _ ->
            calls++
            """{"repairs":[{"index":2,"notes":[]}]}"""
        }
        assertFailsWith<ScoreIssue> { converter.repair(tab(), emptyList()) }
        assertEquals(1, calls)
    }

    @Test fun explicitMoveTransfersAttributesAndRejectsDuplicateSource() {
        val draft = tab()
        val move = """{"tick":2,"string":3,"fret":5,"art":"PICK","fromTick":0,"fromString":1}"""
        fun change(items: String) = applyScoreRepairs(draft,
            parseScoreObject("""{"repairs":[{"index":1,"notes":[$items]}]}"""), emptyList())
        val result = change(move).score as ConvertedScore.Tab
        assertEquals(0.71f, result.preview.score.events.first { it.notes.isNotEmpty() }.notes.single().velocity)
        assertFailsWith<ScoreIssue> { change("$move,[0,1,2]") }
    }

    @Test fun repairImageAndDraftReachAllFourProtocolsWithoutTranscriptionFallback() = runBlocking {
        for (protocol in listOf(ScoreApiConfig.PROTOCOL_OPENAI_CHAT, ScoreApiConfig.PROTOCOL_OPENAI_RESPONSES,
            ScoreApiConfig.PROTOCOL_ANTHROPIC, ScoreApiConfig.PROTOCOL_GEMINI)) {
            val settings = ScoreApiConfig("https://relay.example/v1", "k", "m", apiProtocol = protocol)
            val converter = ScoreConverter({ settings }, pause = {}) { _, body, _ ->
                assertTrue("AQID" in body && "G7" in body && "supplied score images" in body)
                assertFalse("Transcribe the supplied" in body)
                """{"repairs":[]}"""
            }
            converter.repair(ConvertedScore.Chords(listOf("G7")), emptyList(),
                referenceImages = ScoreSource.Images(1) { byteArrayOf(1,2,3) })
        }
    }

    @Test fun unmatchedImageBoundariesSendOneCombinedRequestAndKeepDraftLayout() = runBlocking {
        val draft = ConvertedScore.Chords(listOf("C", "G"), listOf(1, 2))
        var calls = 0
        val converter = ScoreConverter({ config }, pause = {}) { _, body, _ ->
            calls++
            assertTrue("AQID" in body)
            """{"repairs":[{"index":2,"chords":["G7"]}]}"""
        }
        val repaired = converter.repair(draft, emptyList(),
            referenceImages = ScoreSource.Images(1) { byteArrayOf(1, 2, 3) })
        assertEquals(1, calls)
        assertEquals(draft.pageEnds, (repaired.score as ConvertedScore.Chords).pageEnds)
    }
}

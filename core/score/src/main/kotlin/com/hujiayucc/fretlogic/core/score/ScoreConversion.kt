package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.ProgressionBar
import java.io.IOException
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

sealed interface ScoreSource {
    class Text(val text: String) : ScoreSource
    class Images(val count: Int, val readJpeg: (Int) -> ByteArray) : ScoreSource
}

sealed interface ConvertedScore {
    class Chords(
        val symbols: List<String>,
        val pageEnds: List<Int> = emptyList(),
        val progression: Progression? = null
    ) : ConvertedScore
    class Tab(val preview: TablatureImportPreview) : ConvertedScore
}

class MissingScoreApiConfig : Exception()
class ScoreHttpException(val status: Int) : IOException()

class ScoreConverter(
    private val configuration: () -> ScoreApiConfig?,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val request: suspend (ScoreApiConfig, String, (ScoreStreamDelta) -> Unit) -> String = { config, body, emit ->
        postScoreRequest(config, body, emit)
    }
) {
    suspend fun createTablature(
        prompt: String,
        defaultBpm: Int,
        key: String,
        qualities: List<ChordQualitySpec>,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    ): ConvertedScore.Tab = withContext(Dispatchers.IO) {
        require(prompt.isNotBlank())
        onStage(1, 1, ScoreStage.PREPARE)
        val config = configuration() ?: throw MissingScoreApiConfig()
        config.endpoint()
        val progress = ScoreProgress(1, onStage, onOutput, onRetry)
        val conversation = ScoreConversation(config, compositionInstructions(key, defaultBpm), JsonPrimitive(prompt.trim()))
        withRetries(1, progress) {
            val root = requestScoreJson(conversation, emptyList(), 1, progress)
            val page = readScorePage(root, 1, qualities)
            if (page.chords != null) badField("kind=tab")
            merge(listOf(page), defaultBpm) { } as? ConvertedScore.Tab
                ?: throw ScoreIssue(R.string.ai_issue_no_notes)
        }
    }

    suspend fun convert(
        source: ScoreSource,
        defaultBpm: Int,
        key: String,
        qualities: List<ChordQualitySpec>,
        onStage: (page: Int, count: Int, stage: ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (page: Int, count: Int, delta: ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (page: Int, count: Int, attempt: Int, waitSeconds: Int) -> Unit = { _, _, _, _ -> }
    ): ConvertedScore =
        withContext(Dispatchers.IO) {
            val count = if (source is ScoreSource.Images) source.count else 1
            onStage(1, count, ScoreStage.PREPARE)
            require(count > 0)
            val config = configuration() ?: throw MissingScoreApiConfig()
            config.endpoint()
            val batch = count > 1
            val replies = ScoreConversation(config, transcriptionInstructions(key, batch), when (source) {
                is ScoreSource.Text -> JsonPrimitive(source.text.also { require(it.isNotBlank()) })
                is ScoreSource.Images -> {
                    val images = mutableListOf<JsonElement>()
                    for (index in 0 until count) {
                        currentCoroutineContext().ensureActive()
                        onStage(index + 1, count, ScoreStage.PREPARE)
                        val data = Base64.getEncoder().encodeToString(source.readJpeg(index))
                        images += scoreImagePart(config.protocol(), "data:image/jpeg;base64,$data")
                    }
                    JsonArray(images)
                }
            })
            val progress = ScoreProgress(count, onStage, onOutput, onRetry)
            suspend fun receive(page: Int, turns: List<JsonObject> = emptyList()): JsonObject =
                requestScoreJson(replies, turns, page, progress)
            if (!batch) return@withContext withRetries(1, progress) {
                merge(listOf(readScorePage(receive(1), 1, qualities)), defaultBpm) { }
            }

            // A successful import uses exactly one turn. If the envelope is lost, recover one
            // image at a time in the original conversation, with a fresh budget for each image.
            val history = mutableListOf<JsonObject>()
            var batchFailure: Exception? = null
            val initial = try {
                val root = receive(0)
                val pages = root["pages"] as? JsonArray ?: badField("pages")
                if (pages.size != count) throw ScoreIssue(R.plurals.ai_issue_page_count, count, pages.size)
                history += scoreMessage("assistant", root.toString())
                pages
            } catch (failure: Exception) {
                if (!retryable(failure)) throw failure
                batchFailure = failure
                null
            }
            val budgets = IntArray(count + 1)
            suspend fun recover(page: Int): TranscribedPage {
                val prompt = scoreMessage("user", "Return only the corrected single page object for input image $page " +
                    "of $count in the original image order. Re-read that image, checking its meter, tempo, notes and chords.")
                val root = receive(page, history + prompt)
                val parsed = readScorePage(root, page, qualities)
                history += prompt
                history += scoreMessage("assistant", root.toString())
                return parsed
            }
            suspend fun retryPage(page: Int, failure: Exception) {
                waitToRetry(page, budgets[page], progress, failure)
                budgets[page]++
            }
            suspend fun readPage(page: Int): TranscribedPage {
                var first = true
                while (true) {
                    try {
                        if (first) {
                            first = false
                            if (initial != null) {
                                progress.stage(page, count, ScoreStage.VALIDATE)
                                return readScorePage(initial[page - 1] as? JsonObject ?: badField("pages[$page]"), page, qualities)
                            }
                            if (page == 1) throw requireNotNull(batchFailure)
                        }
                        return recover(page)
                    } catch (failure: Exception) { retryPage(page, failure) }
                }
            }
            val pages = (1..count).map { readPage(it) }.toMutableList()
            while (true) {
                val ordered = if (pages.all { it.pageNumber != null } && pages.distinctBy { it.pageNumber }.size == count)
                    pages.sortedBy { it.pageNumber } else if (pages.all { it.firstMeasure != null } && pages.distinctBy { it.firstMeasure }.size == count)
                    pages.sortedBy { it.firstMeasure } else pages
                var merging = 1
                try {
                    return@withContext merge(ordered, defaultBpm) { page ->
                        merging = page
                        progress.stage(page, count, ScoreStage.MERGE)
                    }
                } catch (failure: ScoreIssue) {
                    val target = if (failure.reason == R.string.ai_issue_no_notes) {
                        ordered.minBy { budgets[it.inputPage] }.inputPage
                    } else merging
                    retryPage(target, failure)
                    while (true) {
                        try { pages[target - 1] = recover(target); break }
                        catch (failure: Exception) { retryPage(target, failure) }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE") error("Unreachable")
        }

    private fun transcriptionInstructions(key: String, batch: Boolean) = """
                    Transcribe the supplied guitar score. Read every staff left to right, top to bottom.
                    Return only JSON. For multiple images return {"pages":[...]} in exact input image order,
                    one object per image. For a single image or text, return only its page object.
                    For a chord sheet return {"kind":"chords","chords":["C","G7"],"pageNumber":null}.
                    Use one absolute chord symbol per occurrence, including repetitions. Use $key for degrees if the source lacks a key.
                    For tablature return {"kind":"tab","bpm":96,"meter":[4,4],"pageNumber":null,"systems":[[[[0,1,3],[8,2,1,"HAMMER"]],[]]]}.
                    systems is an array of printed staff rows. Each row contains measures. A measure contains notes.
                    Each note is [tick,string,fret] or [tick,string,fret,technique]. Use 8 ticks per quarter note, starting at 0 each measure.
                    String 1 is the highest string, fret 0 is open. Simultaneous notes share a tick. Allowed techniques: ${scoreTechniques.joinToString()}.
                    For an explicitly marked sweep, put the same technique on all affected strings at the same tick.
                    STRUM_DOWN and ARP_ROLL run bass to treble; STRUM_UP and ARP_DOWN run treble to bass. Use PICK for simultaneous plucks.
                    Preserve printed breaks, rests and blank tail measures. Use [] for a confirmed silent measure and null for an unreadable measure.
                    Use the printed page number if visible. Return null for missing page number, BPM or meter.
                    Include firstMeasure only if the first printed measure number is visible.
                    For unrelated or unreadable material return {"kind":"unreadable"}. Do not invent missing music.
                    Input mode: ${if (batch) "multiple images" else "single score"}.
                """.trimIndent()

    private fun compositionInstructions(key: String, bpm: Int) = """
        Compose an original, playable six-string guitar TAB from the user's description.
        Use the key $key and tempo $bpm BPM unless the description asks for a clear variation.
        If the requested length is unspecified, create 8 measures with a clear opening, development, and ending.
        Return only one JSON object in this schema: {"kind":"tab","bpm":$bpm,"meter":[4,4],"systems":[[[[0,1,3],[8,2,1,"HAMMER"]],[]]]}.
        systems is an array of staff rows. Each row contains measures. A measure contains notes.
        Each note is [tick,string,fret] or [tick,string,fret,technique]. Use 8 ticks per quarter note, starting at 0 in each measure.
        String 1 is the highest string. Fret 0 is open. Frets must be 0–24. Simultaneous notes share a tick.
        Allowed techniques: ${scoreTechniques.joinToString()}.
        Use [] for an intentional silent measure. Keep measures, tempo and meter consistent and make the result playable.
        Return only TAB JSON. Do not return chord-sheet JSON, prose, Markdown, or material outside the JSON object.
    """.trimIndent()

    private suspend fun <T> withRetries(page: Int, progress: ScoreProgress, run: suspend () -> T): T {
        var retries = 0
        while (true) {
            try { return run() } catch (failure: Exception) {
                waitToRetry(page, retries++, progress, failure)
            }
        }
    }

    private suspend fun waitToRetry(page: Int, retries: Int, progress: ScoreProgress, failure: Exception) {
        currentCoroutineContext().ensureActive()
        if (!retryable(failure) || retries >= 5) throw failure
        val seconds = 5 shl retries
        progress.retry(page, progress.count, retries + 1, seconds)
        pause(seconds * 1000L)
        currentCoroutineContext().ensureActive()
    }

    private fun retryable(failure: Exception) = when (failure) {
        is CancellationException, is MissingScoreApiConfig, is SecurityException -> false
        is ScoreHttpException -> failure.status in setOf(408, 409, 425, 429) || failure.status in 500..599
        is ScoreIssue -> failure.reason !in setOf(R.string.ai_issue_refusal, R.string.ai_issue_unreadable, R.string.ai_issue_size)
        else -> true
    }

    suspend fun repair(
        draft: ConvertedScore,
        qualities: List<ChordQualitySpec>,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    ): RepairedScore = withContext(Dispatchers.IO) {
        onStage(1, 1, ScoreStage.PREPARE)
        val config = configuration() ?: throw MissingScoreApiConfig()
        config.endpoint()
        val ends = when (draft) {
            is ConvertedScore.Chords -> draft.pageEnds.ifEmpty { listOf(draft.symbols.size) }
            is ConvertedScore.Tab -> draft.preview.pageEndMeasures.ifEmpty { listOf(draft.preview.score.measureCount) }
        }
        val progress = ScoreProgress(ends.size, onStage, onOutput, onRetry)
        val instructions = repairInstructions(draft) + if (ends.size > 1)
            " For each requested page, return repairs only for its inclusive range. Keep the original one-based indices." else ""
        val conversation = ScoreConversation(config, instructions, JsonPrimitive(repairPayload(draft).toString()))
        if (ends.size == 1) return@withContext withRetries(1, progress) {
            applyScoreRepairs(draft, requestScoreJson(conversation, emptyList(), 1, progress), qualities)
        }
        val history = mutableListOf<JsonObject>()
        val patches = mutableListOf<JsonElement>()
        var start = 1
        var result = RepairedScore(draft, emptyList())
        for ((i, end) in ends.withIndex()) {
            val prompt = scoreMessage("user", "Repair page " + (i + 1) + ", original positions " + start + " through " + end + ".")
            val response = withRetries(i + 1, progress) {
                val root = requestScoreJson(conversation, history + prompt, i + 1, progress)
                val edits = root["repairs"] as? JsonArray ?: badField("repairs")
                edits.forEachIndexed { n, edit ->
                    val index = ((edit as? JsonObject)?.get("index") as? JsonPrimitive)?.intOrNull
                    if (index == null || index !in start..end) badField("repairs[$n].index")
                }
                val combined = JsonObject(mapOf("repairs" to JsonArray(patches + edits)))
                result = applyScoreRepairs(draft, combined, qualities)
                patches.addAll(edits)
                root
            }
            history += prompt
            history += scoreMessage("assistant", response.toString())
            start = end + 1
        }
        result
    }

    private suspend fun requestScoreJson(conversation: ScoreConversation, turns: List<JsonObject>, page: Int,
        progress: ScoreProgress): JsonObject {
        val prefix = StringBuilder()
        var activeTurns = turns
        val job = currentCoroutineContext()
        progress.stage(page, progress.count, ScoreStage.RECEIVE)
        for (attempt in 0..2) {
            job.ensureActive()
            try {
                var received = prefix.length
                val rest = request(conversation.config, conversation.body(activeTurns).toString()) { delta ->
                    job.ensureActive()
                    received += delta.text.length
                    if (received > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
                    progress.output(page, progress.count, delta)
                }
                if (prefix.length + rest.length > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
                progress.stage(page, progress.count, ScoreStage.PARSE)
                val result = parseScoreObject(prefix.append(rest).toString())
                progress.stage(page, progress.count, ScoreStage.VALIDATE)
                return result
            } catch (limit: ScoreOutputLimit) {
                if (attempt == 2 || limit.partial.isBlank()) throw limit
                if (prefix.length + limit.partial.length > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
                prefix.append(limit.partial)
                progress.stage(page, progress.count, ScoreStage.CONTINUE)
                activeTurns = turns + scoreMessage("assistant", prefix.toString()) + scoreMessage("user",
                    "Continue the truncated JSON exactly from its last character. Return only the missing suffix.")
            }
        }
        error("Unreachable")
    }

    private fun merge(pages: List<TranscribedPage>, defaultBpm: Int, atPage: (Int) -> Unit): ConvertedScore {
        val chordSheet = pages.first().chords != null
        val pageEnds = pages.runningFold(0) { total, p -> total + (p.chords?.size ?: p.ends.last()) }.drop(1)
        val meter = pages.firstNotNullOfOrNull { it.meter } ?: (4 to 4)
        val bpm = pages.firstNotNullOfOrNull { it.bpm } ?: defaultBpm
        val ticks = meter.first * 32 / meter.second
        val ends = mutableListOf<Int>()
        val rests = mutableSetOf<Int>()
        val events = mutableListOf<TablatureScoreEvent>()
        var offset = 0
        for (page in pages) {
            atPage(page.inputPage)
            if ((page.chords != null) != chordSheet) throw ScoreIssue(R.string.ai_issue_mixed)
            if (chordSheet) continue
            if (page.meter != null && page.meter != meter) throw ScoreIssue(R.string.ai_issue_meter_change)
            if (page.bpm != null && page.bpm != bpm) throw ScoreIssue(R.string.ai_issue_tempo_change, bpm, page.bpm)
            for (event in page.events) {
                if (event.startTick !in 0 until ticks) {
                    throw ScoreIssue(R.string.ai_issue_tick, event.measure, event.startTick, ticks - 1)
                }
                events += event.copy(measure = offset + event.measure)
            }
            page.ends.mapTo(ends) { offset + it }
            page.rests.mapTo(rests) { offset + it }
            offset += page.ends.last()
        }
        if (chordSheet) {
            val symbols = pages.flatMap { it.chords.orEmpty() }
            val chords = pages.flatMap { it.chordSpecs.orEmpty() }
            val progression = chords.takeIf { it.size == symbols.size }?.let { specs ->
                Progression(
                    id = "score_import_${UUID.randomUUID()}",
                    bars = specs.mapIndexed { index, chord -> ProgressionBar("score_import_bar_$index", chord) }
                )
            }
            return ConvertedScore.Chords(symbols, pageEnds, progression)
        }
        if (events.isEmpty()) throw ScoreIssue(R.string.ai_issue_no_notes)
        val score = TablatureScore(bpm, meter.first, meter.second, ticks / 8f, 8, ticks, offset, emptyList(), ends)
        return ConvertedScore.Tab(TablatureImportPreview(score.withEditedEvents(events).getOrThrow(), 0, rests, pageEnds))
    }
}

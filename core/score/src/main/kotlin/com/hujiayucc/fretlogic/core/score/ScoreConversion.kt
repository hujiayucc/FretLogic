package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.score.R
import com.hujiayucc.fretlogic.core.theory.codec.TablatureImportPreview
import com.hujiayucc.fretlogic.core.theory.codec.NumberedNotationScoreMark
import com.hujiayucc.fretlogic.core.theory.codec.ScoreInstrument
import com.hujiayucc.fretlogic.core.theory.codec.TablatureChordMark
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScoreEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechniqueSpan
import com.hujiayucc.fretlogic.core.theory.codec.ImportedScoreDocument
import com.hujiayucc.fretlogic.core.theory.codec.ScoreDocumentCodec
import com.hujiayucc.fretlogic.core.theory.codec.JsonProgressionCodec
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

private fun TranscribedPage.withMissingMeasuresFilledFrom(recovered: TranscribedPage): TranscribedPage {
    if (unknownMeasures.isEmpty() || recovered.chords != null || chords != null) return this
    val measureCount = scoreTemplate?.measureCount ?: ends.lastOrNull() ?: return this
    val recoveredMeasureCount = recovered.scoreTemplate?.measureCount ?: recovered.ends.lastOrNull() ?: return this
    if (measureCount != recoveredMeasureCount) return this
    if (bpm != null && recovered.bpm != null && bpm != recovered.bpm) return this
    if (meter != null && recovered.meter != null && meter != recovered.meter) return this
    if (scoreTemplate != null && recovered.scoreTemplate != null &&
        scoreTemplate.ticksPerBeat != recovered.scoreTemplate.ticksPerBeat) return this

    // A partially readable bar can already contain trusted notes. Never overwrite them.
    val occupied = events.flatMap { event ->
        event.notes.map { Triple(event.measure, event.startTick, it.stringNumber) }
    }.toMutableSet()
    val additions = recovered.events.filter { it.measure in unknownMeasures }.mapNotNull { event ->
        val notes = event.notes.filter { occupied.add(Triple(event.measure, event.startTick, it.stringNumber)) }
        if (notes.isEmpty()) null else event.copy(notes = notes)
    }
    val sounding = occupied.mapTo(mutableSetOf()) { it.first }
    val silent = (recovered.rests intersect unknownMeasures) - sounding
    return copy(
        events = events + additions,
        rests = (rests + silent) - sounding,
        unknownMeasures = unknownMeasures - (sounding - recovered.unknownMeasures) - silent
    )
}

private fun TranscribedPage.needsPartialReadback(): Boolean {
    val measureCount = scoreTemplate?.measureCount ?: ends.lastOrNull() ?: return false
    val missing = unknownMeasures.size
    return missing >= 3 && missing.toDouble() / measureCount.coerceAtLeast(1) >= 0.25
}

internal fun formatMeasureRanges(measures: Set<Int>): String {
    val sorted = measures.sorted()
    if (sorted.isEmpty()) return ""
    val ranges = mutableListOf<Pair<Int, Int>>()
    var start = sorted.first()
    var end = start
    for (measure in sorted.drop(1)) {
        if (measure == end + 1) end = measure else {
            ranges += start to end
            start = measure
            end = measure
        }
    }
    ranges += start to end
    return ranges.joinToString(", ") { (first, last) -> if (first == last) "$first" else "$first–$last" }
}

private fun partialReadbackSnapshot(original: JsonObject, recovered: JsonObject): String = buildJsonObject {
    put("_fretlogicCheckpoint", "partial_readback_v1")
    put("original", original.toString())
    put("recovered", recovered.toString())
}.toString()

private fun readCheckpointPage(
    serialized: String,
    inputPage: Int,
    qualities: List<ChordQualitySpec>,
    defaultBpm: Int
): TranscribedPage {
    val value = Json.parseToJsonElement(serialized).jsonObject
    if ((value["_fretlogicCheckpoint"] as? JsonPrimitive)?.contentOrNull == "partial_readback_v1") {
        val original = value["original"]?.jsonPrimitive?.content?.let { Json.parseToJsonElement(it).jsonObject }
            ?: badField("checkpoint.original")
        val recovered = value["recovered"]?.jsonPrimitive?.content?.let { Json.parseToJsonElement(it).jsonObject }
            ?: badField("checkpoint.recovered")
        val first = readScorePage(original, inputPage, qualities, defaultBpm)
        val second = readScorePage(recovered, inputPage, qualities, defaultBpm)
        return first.withMissingMeasuresFilledFrom(second)
    }
    return readScorePage(value, inputPage, qualities, defaultBpm)
}

sealed interface ScoreSource {
    class Text(val text: String) : ScoreSource
    class Images private constructor(
        val count: Int,
        private val readPage: (Int) -> PreparedScoreImage,
        @Suppress("UNUSED_PARAMETER") preparedMarker: Unit
    ) : ScoreSource {
        constructor(count: Int, readJpeg: (Int) -> ByteArray) : this(count,
            { index -> PreparedScoreImage(readJpeg(index)) }, Unit)
        fun prepared(index: Int): PreparedScoreImage = readPage(index)
        companion object {
            fun prepared(count: Int, readPage: (Int) -> PreparedScoreImage) = Images(count, readPage, Unit)
        }
    }
}

data class PreparedScoreImage(
    val jpeg: ByteArray,
    val originalWidth: Int? = null,
    val originalHeight: Int? = null,
    val sentWidth: Int? = null,
    val sentHeight: Int? = null
)

data class ScoreImageInfo(
    val originalWidth: Int?, val originalHeight: Int?, val sentWidth: Int?, val sentHeight: Int?,
    val encodedBytes: Int, val mimeType: String = "image/jpeg", val detail: String = "high"
)

sealed interface ConvertedScore {
    class Chords(
        val symbols: List<String>,
        val pageEnds: List<Int> = emptyList(),
        val progression: Progression? = null,
        val instrument: ScoreInstrument = ScoreInstrument(),
        val bpm: Int? = null
    ) : ConvertedScore
    class Tab(val preview: TablatureImportPreview, val instrument: ScoreInstrument = ScoreInstrument()) : ConvertedScore
}

class MissingScoreApiConfig : Exception()
class ScoreHttpException(val status: Int) : IOException()
class ScoreCheckpointConfigurationChanged : Exception()
class ScoreCheckpointInputUnavailable : Exception()

class ScoreConverter(
    private val configuration: () -> ScoreApiConfig?,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val request: suspend (ScoreApiConfig, String, (ScoreStreamDelta) -> Unit) -> String = { config, body, emit ->
        postScoreRequest(config, body, emit)
    },
    private val checkpointStore: ScoreCheckpointStore? = null,
    private val resumableRequest: suspend (
        ScoreApiConfig, String, ScoreRequestOptions,
        (ScoreStreamDelta) -> Unit, (ScoreStreamDelta) -> Unit
    ) -> String = { config, body, options, emit, checkpoint ->
        postScoreRequest(config, body, emit, options, onCheckpoint = checkpoint)
    }
) {
    /** Preserves the original three-argument request test seam and caller API. */
    constructor(
        configuration: () -> ScoreApiConfig?,
        pause: suspend (Long) -> Unit = { delay(it) },
        request: suspend (ScoreApiConfig, String, (ScoreStreamDelta) -> Unit) -> String
    ) : this(
        configuration,
        pause,
        request,
        null,
        { config, body, options, emit, checkpoint ->
            postScoreRequest(config, body, emit, options, onCheckpoint = checkpoint)
        }
    )

    private suspend fun performRequest(
        config: ScoreApiConfig,
        body: String,
        options: ScoreRequestOptions,
        emit: (ScoreStreamDelta) -> Unit,
        onCheckpoint: (ScoreStreamDelta) -> Unit
    ): String = if (options.resumeAfter != null || config.usesBackgroundMode()) {
        resumableRequest(config, body, options, emit, onCheckpoint)
    } else request(config, body, emit)

    fun pendingCheckpoints(): List<ScoreCheckpoint> = checkpointStore?.list().orEmpty()

    fun canResume(checkpoint: ScoreCheckpoint): Boolean = runCatching {
        val config = configuration() ?: return false
        scoreCheckpointMatchesConfig(checkpoint, config)
    }.getOrDefault(false)

    fun discardCheckpoint(id: String) {
        checkpointStore?.delete(id)
    }

    suspend fun resumeConversion(
        checkpointId: String,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    ): ConvertedScore {
        val (checkpoint, config) = loadCheckpoint(checkpointId, ScoreCheckpointOperation.TRANSCRIBE)
        val parameters = ScoreCheckpointJson.json.decodeFromString(
            ScoreCheckpointTaskParameters.serializer(), checkpoint.operationPayloadJson
        )
        val source = if (checkpoint.imageAssetCount > 0) {
            val images = checkpointStore?.loadImageAssets(checkpoint.id, checkpoint.imageAssetCount)
                ?: throw ScoreCheckpointInputUnavailable()
            ScoreSource.Images.prepared(images.size) { index ->
                val metadata = parameters.imageMetadata.getOrNull(index)
                PreparedScoreImage(
                    images[index], metadata?.originalWidth, metadata?.originalHeight,
                    metadata?.sentWidth, metadata?.sentHeight
                )
            }
        } else {
            ScoreSource.Text(checkpoint.inputText ?: throw ScoreCheckpointInputUnavailable())
        }
        return convert(
            source, parameters.defaultBpm, parameters.key, parameters.qualities,
            onStage, onOutput, onRetry, checkpoint
        )
    }

    suspend fun resumeCreation(
        checkpointId: String,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    ): ConvertedScore.Tab {
        val (checkpoint, _) = loadCheckpoint(checkpointId, ScoreCheckpointOperation.CREATE)
        val parameters = ScoreCheckpointJson.json.decodeFromString(
            ScoreCheckpointTaskParameters.serializer(), checkpoint.operationPayloadJson
        )
        val prompt = checkpoint.inputText?.takeIf(String::isNotBlank) ?: throw ScoreCheckpointInputUnavailable()
        return createTablature(
            prompt, parameters.defaultBpm, parameters.key, parameters.qualities,
            onStage, onOutput, onRetry, checkpoint
        )
    }

    suspend fun resumeRepair(
        checkpointId: String,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    ): RepairedScore {
        val (checkpoint, _) = loadCheckpoint(checkpointId, ScoreCheckpointOperation.REPAIR)
        val parameters = ScoreCheckpointJson.json.decodeFromString(
            ScoreCheckpointTaskParameters.serializer(), checkpoint.operationPayloadJson
        )
        val draft = decodeRepairDraft(checkpoint, parameters)
        return repair(draft, parameters.qualities, onStage, onOutput, onRetry, checkpoint)
    }

    private fun loadCheckpoint(
        id: String,
        expectedOperation: ScoreCheckpointOperation
    ): Pair<ScoreCheckpoint, ScoreApiConfig> {
        val checkpoint = checkpointStore?.load(id) ?: throw ScoreCheckpointInputUnavailable()
        if (checkpoint.operation != expectedOperation) throw ScoreCheckpointInputUnavailable()
        val config = configuration() ?: throw MissingScoreApiConfig()
        config.endpoint()
        if (!scoreCheckpointMatchesConfig(checkpoint, config)) throw ScoreCheckpointConfigurationChanged()
        return checkpoint to config
    }

    suspend fun createTablature(
        prompt: String,
        defaultBpm: Int,
        key: String,
        qualities: List<ChordQualitySpec>,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> },
        checkpointOverride: ScoreCheckpoint? = null
    ): ConvertedScore.Tab = withContext(Dispatchers.IO) {
        require(prompt.isNotBlank())
        onStage(1, 1, ScoreStage.PREPARE)
        val config = configuration() ?: throw MissingScoreApiConfig()
        config.endpoint()
        val parameters = ScoreCheckpointTaskParameters(defaultBpm, key, qualities)
        val checkpoint = if (checkpointOverride != null) {
            restoreScoreCheckpointSession(checkpointStore, checkpointOverride, config)
        } else {
            newScoreCheckpoint(
                checkpointStore,
                config,
                ScoreCheckpointOperation.CREATE,
                ScoreCheckpointJson.json.encodeToString(ScoreCheckpointTaskParameters.serializer(), parameters),
                inputText = prompt.trim()
            )
        }
        val progress = ScoreProgress(1, onStage, onOutput, onRetry)
        val conversation = ScoreConversation(config, compositionInstructions(key, defaultBpm), JsonPrimitive(prompt.trim()))
        val result = withRetries(1, progress, canRetry = { !config.subscription || transientFailure(it) }) {
            val savedPage = checkpoint?.committedPage(1)
            val root = savedPage?.let { Json.parseToJsonElement(it).jsonObject } ?: requestScoreJson(
                conversation, emptyList(), 1, progress,
                checkpoint = checkpoint,
                requestKey = "create:1"
            )
            val converted = try {
                val page = readScorePage(root, 1, qualities, defaultBpm)
                if (page.chords != null) badField("kind=tab")
                merge(listOf(page), defaultBpm) { } as? ConvertedScore.Tab
                    ?: throw ScoreIssue(R.string.ai_issue_no_notes)
            } catch (failure: Exception) {
                checkpoint?.clearCurrentResponse()
                throw failure
            }
            checkpoint?.commitPage(1, root.toString())
            converted
        }
        checkpoint?.complete()
        result
    }

    suspend fun convert(
        source: ScoreSource,
        defaultBpm: Int,
        key: String,
        qualities: List<ChordQualitySpec>,
        onStage: (page: Int, count: Int, stage: ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (page: Int, count: Int, delta: ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (page: Int, count: Int, attempt: Int, waitSeconds: Int) -> Unit = { _, _, _, _ -> },
        checkpointOverride: ScoreCheckpoint? = null
    ): ConvertedScore =
        withContext(Dispatchers.IO) {
            val count = if (source is ScoreSource.Images) source.count else 1
            onStage(1, count, ScoreStage.PREPARE)
            require(count > 0)
            val config = configuration() ?: throw MissingScoreApiConfig()
            config.endpoint()
            val batch = count > 1
            val preparedImages = if (source is ScoreSource.Images) List(count) { index ->
                currentCoroutineContext().ensureActive()
                onStage(index + 1, count, ScoreStage.PREPARE)
                source.prepared(index)
            } else emptyList()
            val parameters = ScoreCheckpointTaskParameters(
                defaultBpm = defaultBpm,
                key = key,
                qualities = qualities,
                imageMetadata = preparedImages.map {
                    ScoreCheckpointImageMetadata(it.originalWidth, it.originalHeight, it.sentWidth, it.sentHeight)
                }
            )
            val checkpoint = if (checkpointOverride != null) {
                restoreScoreCheckpointSession(checkpointStore, checkpointOverride, config)
            } else {
                newScoreCheckpoint(
                    checkpointStore,
                    config,
                    ScoreCheckpointOperation.TRANSCRIBE,
                    ScoreCheckpointJson.json.encodeToString(ScoreCheckpointTaskParameters.serializer(), parameters),
                    inputText = (source as? ScoreSource.Text)?.text,
                    images = preparedImages,
                    pageCount = count
                )
            }
            fun transcription(page: Int, segment: JsonObject? = null, partial: TranscribedPage? = null): ScoreConversation {
                val images = if (page == 0 || preparedImages.isEmpty()) preparedImages else listOf(preparedImages[page - 1])
                val input = when (source) {
                    is ScoreSource.Text -> JsonPrimitive(source.text.also { require(it.isNotBlank()) })
                    is ScoreSource.Images -> JsonArray(images.map { image ->
                        scoreImagePart(config.protocol(), "data:image/jpeg;base64,${Base64.getEncoder().encodeToString(image.jpeg)}")
                    })
                }
                return ScoreConversation(config, transcriptionInstructions(key, images.size.coerceAtLeast(1), partial, segment), input)
            }
            val progress = ScoreProgress(count, onStage, onOutput, onRetry)
            fun imageInfo(page: Int): ScoreImageInfo? = preparedImages.getOrNull(page - 1)?.let {
                ScoreImageInfo(it.originalWidth, it.originalHeight, it.sentWidth, it.sentHeight, it.jpeg.size)
            }
            suspend fun receive(
                page: Int,
                requestKey: String,
                partial: TranscribedPage? = null,
                readback: Boolean = false
            ): JsonObject {
                val saved = checkpoint?.snapshot()?.takeIf { it.activeRequestKey == requestKey }
                var completed = saved?.segmentPages.orEmpty()
                var base = saved?.segmentPage
                var fragment = ""
                var segmented = base != null || completed.isNotEmpty()
                var rounds = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val target = if (page == 0 && segmented) completed.size + 1 else page
                    val stage = when {
                        segmented -> ScoreStage.CONTINUE
                        readback -> ScoreStage.PARTIAL_READBACK
                        else -> ScoreStage.RECEIVE
                    }
                    if (++rounds > 64 + count) throw ScoreOutputLimit("")
                    try {
                        val conversation = transcription(target, base, partial)
                        val root = try {
                            withRetries(target, progress, canRetry = { (!readback || segmented) && transientFailure(it) }) {
                                requestScoreJson(
                                    conversation, emptyList(), target, progress, stage,
                                    checkpoint, requestKey, fragment, splitAtLimit = partial == null
                                )
                            }
                        } catch (cut: ScoreSegmentBoundary) {
                            completed = completed + cut.pages
                            base = cut.current?.let { mergeScoreSegment(base, it, finished = false) }
                            fragment = cut.fragment
                            segmented = true
                            null
                        }
                        if (root != null) {
                            if (!segmented) return root
                            val merged = base?.let { mergeScoreSegment(it, root, finished = true) } ?: root
                            progress.output(target, count, ScoreStreamDelta(
                                ScoreStreamKind.SCORE, merged.toString(), replacePage = true
                            ))
                            if (page != 0) return merged
                            completed = completed + merged
                            base = null
                            fragment = ""
                        }
                    } catch (failure: Exception) {
                        if (target > 0) failure.attachPageContext(target, count, imageInfo(target), config.apiKey)
                        if (segmented && failure is ScoreIssue && !transientFailure(failure) &&
                            failure.reason !in setOf(R.string.ai_issue_plan_unconfirmed, R.string.ai_issue_plan_limit)) {
                            checkpoint?.clearCurrentResponse()
                        }
                        throw failure
                    }
                    if (page == 0 && completed.size == count && base == null && fragment.isBlank()) {
                        return JsonObject(mapOf("pages" to JsonArray(completed)))
                    }
                    if (completed.size >= count) badField("pages")
                    val nextPage = if (page == 0) completed.size + 1 else page
                    checkpoint?.advanceSegment(nextPage, completed, base, fragment)
                }
            }
            if (!batch) {
                val result = run {
                    val savedPage = checkpoint?.committedPage(1)
                    val root = savedPage?.let { Json.parseToJsonElement(it).jsonObject }
                        ?: receive(1, requestKey = "transcribe:page:1")
                    val page = try { readScorePage(root, 1, qualities, defaultBpm) }
                    catch (failure: Exception) {
                        if (failure !is IOException && failure !is CancellationException) checkpoint?.clearCurrentResponse()
                        failure.attachPageContext(1, 1, imageInfo(1), config.apiKey, root)
                        throw failure
                    }
                    val merged = try { merge(listOf(page), defaultBpm) { } }
                    catch (failure: Exception) {
                        checkpoint?.clearCurrentResponse()
                        failure.attachPageContext(1, 1, imageInfo(1), config.apiKey)
                        throw failure
                    }
                    checkpoint?.commitPage(1, root.toString())
                    merged
                }
                checkpoint?.complete()
                return@withContext result
            }

            // Each fallback uses an isolated single-image conversation and the single-image prompt.
            val savedState = checkpoint?.snapshot()
            val savedBatch = savedState?.batchResponseJson
            val hasCommittedPages = savedState?.completedPageJson.orEmpty().any(String::isNotBlank)
            val shouldRequestBatch = savedBatch != null || savedState?.activeRequestKey == "transcribe:batch" ||
                (!hasCommittedPages && savedState?.activeRequestKey.isNullOrEmpty())
            // Page zero denotes the entire batch in the progress UI. Only a transport
            // interruption may retry it. Validation and persistence run outside that loop.
            val initial = if (!shouldRequestBatch) null else {
                val root = savedBatch?.let { Json.parseToJsonElement(it).jsonObject }
                    ?: receive(0, requestKey = "transcribe:batch")
                val pages = root["pages"] as? JsonArray
                if (pages == null || pages.size != count) {
                    checkpoint?.clearCurrentResponse()
                    if (pages == null) badField("pages")
                    throw ScoreIssue(R.plurals.ai_issue_page_count, count, pages.size)
                }
                if (savedBatch == null) checkpoint?.saveBatchResponse(root.toString())
                pages
            }
            suspend fun recover(page: Int, partial: TranscribedPage? = null): Pair<TranscribedPage, JsonObject> {
                val requestKey = if (partial != null) "transcribe:readback:$page" else "transcribe:page:$page"
                val root = receive(page, requestKey, partial, readback = initial != null)
                return try {
                    readScorePage(root, page, qualities, defaultBpm) to root
                } catch (failure: Exception) {
                    if (failure !is IOException && failure !is CancellationException) checkpoint?.clearCurrentResponse()
                    failure.attachPageContext(page, count, imageInfo(page), config.apiKey, root)
                    throw failure
                }
            }
            suspend fun readPage(page: Int): TranscribedPage {
                checkpoint?.committedPage(page)?.let { saved ->
                    progress.stage(page, count, ScoreStage.VALIDATE)
                    return readCheckpointPage(saved, page, qualities, defaultBpm)
                }
                val resumePage = savedState?.activeRequestKey == "transcribe:page:$page"
                val root = if (resumePage) null else initial?.let {
                    progress.stage(page, count, ScoreStage.VALIDATE)
                    it[page - 1] as? JsonObject ?: run {
                        checkpoint?.startRequest("transcribe:page:$page", page)
                        badField("pages[$page]")
                    }
                }
                val parsed = root?.let {
                    try {
                        readScorePage(it, page, qualities, defaultBpm)
                    } catch (failure: ScoreIssue) {
                        // Only an explicitly unreadable page warrants an isolated read.
                        if (failure.reason != R.string.ai_issue_unreadable) {
                            // Only an explicit resume may replace a rejected batch entry.
                            checkpoint?.startRequest("transcribe:page:$page", page)
                            failure.attachPageContext(page, count, imageInfo(page), config.apiKey, it)
                            throw failure
                        }
                        null
                    }
                }
                if (parsed == null) {
                    // Resume old per-page checkpoints, or supplement a missing batch page once.
                    val (result, response) = recover(page)
                    checkpoint?.commitPage(page, response.toString())
                    return result
                }
                if (parsed.needsPartialReadback()) {
                    val recovered = try {
                        recover(page, parsed)
                    } catch (failure: ScoreIssue) {
                        if (failure.reason in setOf(R.string.ai_issue_disconnect, R.string.ai_issue_plan_unconfirmed, R.string.ai_issue_plan_limit)) throw failure
                        // An invalid supplemental reply must not discard the original notes.
                        checkpoint?.clearCurrentResponse()
                        null
                    }
                    if (recovered != null) {
                        val merged = parsed.withMissingMeasuresFilledFrom(recovered.first)
                        checkpoint?.commitPage(page, partialReadbackSnapshot(root, recovered.second))
                        return merged
                    }
                }
                checkpoint?.commitPage(page, root.toString())
                return parsed
            }
            val pages = (1..count).map { page ->
                try {
                    readPage(page)
                } catch (failure: ScoreIssue) {
                    if (failure.diagnosticPage == null) {
                        failure.attachPageContext(page, count, imageInfo(page), config.apiKey)
                    }
                    throw failure
                }
            }
            val pageNumbers = pages.mapNotNull { it.pageNumber }
            val measures = pages.mapNotNull { it.firstMeasure }
            val ordered = if (pageNumbers.size == count && pageNumbers.distinct().size == count &&
                pageNumbers.maxOrNull()!! - pageNumbers.minOrNull()!! + 1 == count)
                pages.sortedBy { it.pageNumber } else if (measures.size == count && measures.distinct().size == count &&
                measures.maxOrNull()!! - measures.minOrNull()!! + 1 == count)
                pages.sortedBy { it.firstMeasure } else pages
            var merging = 1
            val merged = try {
                merge(ordered, defaultBpm) { page ->
                    merging = page
                    progress.stage(page, count, ScoreStage.MERGE)
                }
            } catch (failure: ScoreIssue) {
                val target = merging.coerceIn(1, count)
                failure.attachPageContext(target, count, imageInfo(target), config.apiKey)
                throw failure
            }
            checkpoint?.complete()
            merged
        }

    private fun compositionInstructions(key: String, bpm: Int) = """
        Compose an original, playable six-string guitar TAB from the user's description.
        Use the key $key and tempo $bpm BPM unless the description asks for a clear variation.
        If the requested length is unspecified, create 8 measures with a clear opening, development, and ending.
        Return only one current fretlogic-score JSON object with format="fretlogic-score", schemaVersion=1, kind="tablature",
        bpm=$bpm, timeSignatureNumerator, beatUnit, beatsPerBar, ticksPerBeat, measureTicks, measureCount, systemEndMeasures,
        measureInstruments, chordMarks, numberedNotationMarks, techniqueSpans and events.
        Each event has measure, startTick, durationTicks, art and notes. Each note has stringNumber, fret, art, velocity and chordReference.
        Add note durationTicks and harmonicNodeFret only when appropriate. Add capo, tuningId and openMidiNotes only when explicitly requested.
        Use 8 ticks per quarter note, starting at zero in every measure. String 1 is the highest string. Frets must be 0–24.
        Allowed techniques: ${scoreTechniques.joinToString()}. Use techniqueSpans for staff-wide markings or connected notes.
        Keep the result playable. Preserve rests as events with art="REST" and an empty notes array.
        Return only TAB JSON. Do not return chord-sheet JSON, prose, Markdown, or material outside the JSON object.
    """.trimIndent()

    private suspend fun <T> withRetries(
        page: Int,
        progress: ScoreProgress,
        canRetry: (Exception) -> Boolean = { true },
        run: suspend () -> T
    ): T {
        var retries = 0
        while (true) {
            try { return run() } catch (failure: Exception) {
                if (!canRetry(failure)) throw failure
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

    // Only transport failures justify repeating an identical transcription request.
    private fun transientFailure(failure: Exception) = when (failure) {
        is ScoreHttpException -> retryable(failure)
        is IOException -> true
        is ScoreIssue -> failure.reason == R.string.ai_issue_disconnect
        else -> false
    }

    private fun retryable(failure: Exception) = when (failure) {
        is CancellationException, is MissingScoreApiConfig, is SecurityException -> false
        is ScoreHttpException -> failure.status in setOf(408, 409, 425, 429) || failure.status in 500..599
        is ScoreIssue -> failure.reason !in setOf(R.string.ai_issue_refusal, R.string.ai_issue_unreadable, R.string.ai_issue_size)
        else -> true
    }

    private fun decodeRepairDraft(
        checkpoint: ScoreCheckpoint,
        parameters: ScoreCheckpointTaskParameters
    ): ConvertedScore {
        val raw = checkpoint.inputText ?: throw ScoreCheckpointInputUnavailable()
        val root = Json.parseToJsonElement(raw).jsonObject
        val instrument = ScoreInstrument(parameters.tuningId, parameters.openMidiNotes, parameters.capo)
        return when ((root["kind"] as? JsonPrimitive)?.contentOrNull) {
            "chords" -> {
                val symbols = readChordSymbols(root["chords"] as? JsonArray ?: badField("chords"), parameters.qualities)
                val progression = parameters.progressionJson?.let {
                    JsonProgressionCodec.decode(it).getOrElse { throw ScoreCheckpointInputUnavailable() }
                }
                ConvertedScore.Chords(symbols, parameters.pageEnds, progression, instrument, parameters.defaultBpm)
            }
            "tablature" -> {
                val documentJson = parameters.scoreDocumentJson ?: throw ScoreCheckpointInputUnavailable()
                val document = ScoreDocumentCodec.decode(documentJson, parameters.qualities).getOrElse {
                    throw ScoreCheckpointInputUnavailable()
                } as? ImportedScoreDocument.Tablature ?: throw ScoreCheckpointInputUnavailable()
                ConvertedScore.Tab(
                    document.preview.copy(
                        confirmedRestMeasures = parameters.confirmedRestMeasures.toSet(),
                        pageEndMeasures = parameters.pageEnds
                    ),
                    instrument
                )
            }
            else -> throw ScoreCheckpointInputUnavailable()
        }
    }

    suspend fun repair(
        draft: ConvertedScore,
        qualities: List<ChordQualitySpec>,
        onStage: (Int, Int, ScoreStage) -> Unit = { _, _, _ -> },
        onOutput: (Int, Int, ScoreStreamDelta) -> Unit = { _, _, _ -> },
        onRetry: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> },
        checkpointOverride: ScoreCheckpoint? = null,
        referenceImages: ScoreSource.Images? = null
    ): RepairedScore = withContext(Dispatchers.IO) {
        onStage(1, 1, ScoreStage.PREPARE)
        val config = configuration() ?: throw MissingScoreApiConfig()
        config.endpoint()
        val draftEnds = when (draft) {
            is ConvertedScore.Chords -> draft.pageEnds.ifEmpty { listOf(draft.symbols.size) }
            is ConvertedScore.Tab -> draft.preview.pageEndMeasures.ifEmpty { listOf(draft.preview.score.measureCount) }
        }
        val images = when {
            checkpointOverride != null && checkpointOverride.imageAssetCount > 0 ->
                checkpointStore?.loadImageAssets(checkpointOverride.id, checkpointOverride.imageAssetCount)
                    ?.map { PreparedScoreImage(it) } ?: throw ScoreCheckpointInputUnavailable()
            checkpointOverride == null && referenceImages != null -> List(referenceImages.count) { index ->
                currentCoroutineContext().ensureActive()
                referenceImages.prepared(index)
            }
            else -> emptyList()
        }
        // When local recognition did not preserve image boundaries, compare all images once.
        val ends = if (images.isNotEmpty() && images.size != draftEnds.size) listOf(draftEnds.last()) else draftEnds
        val taskParameters = when (draft) {
            is ConvertedScore.Chords -> ScoreCheckpointTaskParameters(
                defaultBpm = draft.bpm ?: 96,
                qualities = qualities,
                pageEnds = draftEnds,
                progressionJson = draft.progression?.let(JsonProgressionCodec::encode),
                tuningId = draft.instrument.tuningId,
                openMidiNotes = draft.instrument.openMidiNotes,
                capo = draft.instrument.capo
            )
            is ConvertedScore.Tab -> {
                val score = draft.preview.score
                val instrument = draft.instrument
                val document = ScoreDocumentCodec.encodeTablature(
                    score,
                    instrument.tuningId ?: "standard",
                    instrument.openMidiNotes ?: listOf(40, 45, 50, 55, 59, 64),
                    instrument.capo ?: 0,
                    score.bpm
                )
                ScoreCheckpointTaskParameters(
                    defaultBpm = score.bpm,
                    qualities = qualities,
                    pageEnds = draftEnds,
                    tuningId = instrument.tuningId,
                    openMidiNotes = instrument.openMidiNotes,
                    capo = instrument.capo,
                    scoreDocumentJson = document,
                    confirmedRestMeasures = draft.preview.confirmedRestMeasures.sorted()
                )
            }
        }
        val serializedParameters = ScoreCheckpointJson.json.encodeToString(
            ScoreCheckpointTaskParameters.serializer(), taskParameters
        )
        val payload = repairPayload(draft).toString()
        val checkpoint = if (checkpointOverride != null) {
            restoreScoreCheckpointSession(checkpointStore, checkpointOverride, config)
        } else {
            newScoreCheckpoint(
                checkpointStore,
                config,
                ScoreCheckpointOperation.REPAIR,
                serializedParameters,
                inputText = payload,
                images = images,
                pageCount = ends.size
            )
        }
        val progress = ScoreProgress(ends.size, onStage, onOutput, onRetry)
        val instructions = repairInstructions(draft, images.isNotEmpty()) + if (ends.size > 1)
            " For each requested page, return repairs only for its inclusive range. Keep the original one-based indices." else ""

        val history = mutableListOf<JsonObject>()
        val patches = mutableListOf<JsonElement>()
        var start = 1
        var result = RepairedScore(draft, emptyList(), draft)
        for ((i, end) in ends.withIndex()) {
            val page = i + 1
            val prompt = if (ends.size > 1) {
                scoreMessage("user", "Repair page $page, original positions $start through $end.")
            } else null
            val saved = checkpoint?.committedPage(page)
            val response = if (saved != null) Json.parseToJsonElement(saved).jsonObject else {
                val references = if (images.size == ends.size) listOf(images[i]) else images
                val input = repairInput(config.protocol(), payload, references)
                val conversation = ScoreConversation(config, instructions, input)
                withRetries(page, progress, canRetry = ::transientFailure) {
                    requestScoreJson(
                        conversation, if (prompt == null) history else history + prompt, page, progress,
                        checkpoint = checkpoint, requestKey = "repair:page:$page"
                    )
                }
            }
            try {
                val changes = response["repairs"] as? JsonArray ?: badField("repairs")
                changes.forEachIndexed { n, edit ->
                    val index = ((edit as? JsonObject)?.get("index") as? JsonPrimitive)?.intOrNull
                    if (index == null || index !in start..end) badField("repairs[$n].index")
                }
                patches.addAll(changes)
                val combined = JsonObject(mapOf("repairs" to JsonArray(patches)))
                result = applyScoreRepairs(draft, combined, qualities, images.isNotEmpty())
            } catch (failure: ScoreIssue) {
                if (saved == null) checkpoint?.clearCurrentResponse()
                failure.attachPageContext(page, ends.size, null, config.apiKey, response)
                throw failure
            }
            if (saved == null) checkpoint?.commitPage(page, response.toString())
            if (prompt != null) history += prompt
            history += scoreMessage("assistant", response.toString())
            start = end + 1
        }
        checkpoint?.complete()
        result
    }

    private suspend fun requestScoreJson(
        conversation: ScoreConversation,
        turns: List<JsonObject>,
        page: Int,
        progress: ScoreProgress,
        receiveStage: ScoreStage = ScoreStage.RECEIVE,
        checkpoint: ScoreCheckpointSession? = null,
        requestKey: String = "score:$page",
        initialFragment: String = "",
        splitAtLimit: Boolean = false
    ): JsonObject {
        val checkpointPage = page.coerceIn(1, progress.count)
        checkpoint?.startRequest(requestKey, checkpointPage)
        val prefix = StringBuilder(checkpoint?.snapshot()?.partialResponse ?: initialFragment)
        fun showSavedText() {
            if (checkpoint != null) {
                progress.output(page, progress.count, ScoreStreamDelta(
                    ScoreStreamKind.SCORE, checkpoint.snapshot().partialResponse, replacePage = true
                ))
            }
        }
        showSavedText()
        fun continuationTurns() = if (prefix.isEmpty()) turns else turns +
            scoreMessage("assistant", prefix.toString()) + scoreMessage("user",
                "Continue the truncated JSON exactly from its last character. Return only the missing suffix.")
        var activeTurns = turns
        var resumeCursor = checkpoint?.resumeCursor(conversation.config, requestKey)
        if (prefix.isNotEmpty()) {
            ScoreAiJsonExtractor.checkpointObject(prefix.toString())?.let { return it }
            checkpoint?.beginContinuation()
            progress.stage(page, progress.count, ScoreStage.CONTINUE)
            if (resumeCursor == null) activeTurns = continuationTurns()
        }
        val job = currentCoroutineContext()
        if (prefix.isEmpty()) progress.stage(page, progress.count, receiveStage)
        for (attempt in 0..2) {
            job.ensureActive()
            try {
                var received = prefix.length
                val options = ScoreRequestOptions(resumeAfter = resumeCursor)
                val body = conversation.body(activeTurns).toString()
                val unsaved = if (checkpoint == null) StringBuilder() else null
                val rest = try {
                    performRequest(
                        conversation.config,
                        body,
                        options,
                        emit = { delta ->
                            job.ensureActive()
                            received += delta.text.length
                            if (received > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
                            if (delta.kind == ScoreStreamKind.SCORE) unsaved?.append(delta.text)
                            checkpoint?.accept(delta, conversation.config.usesBackgroundMode())
                            progress.output(page, progress.count, delta)
                        },
                        onCheckpoint = { delta -> checkpoint?.accept(delta, conversation.config.usesBackgroundMode()) }
                    )
                } catch (failure: Exception) {
                    job.ensureActive()
                    // Some gateways close the socket after the JSON but before the SSE terminator.
                    // Never turn refusal, authentication or explicit service errors into success.
                    if (conversation.config.subscription && failure is ScoreIssue &&
                        failure.reason in setOf(R.string.ai_issue_refusal, R.string.ai_issue_service, R.string.ai_issue_plan_limit)
                    ) {
                        // A provider rejection must never become a successful cached result on resume.
                        if (ScoreAiJsonExtractor.checkpointObject(checkpoint?.snapshot()?.partialResponse.orEmpty()) != null)
                            checkpoint?.clearCurrentResponse()
                        throw failure
                    }
                    if (failure is ScoreHttpException || !transientFailure(failure)) throw failure
                    val text = checkpoint?.snapshot()?.partialResponse ?: (prefix.toString() + requireNotNull(unsaved))
                    val complete = ScoreAiJsonExtractor.checkpointObject(text) ?: throw failure
                    // Subscription streams require response.completed. A user may still recover
                    // the locally saved draft explicitly, without starting a second paid request.
                    if (conversation.config.subscription) throw ScoreIssue(R.string.ai_issue_plan_unconfirmed)
                    progress.stage(page, progress.count, ScoreStage.PARSE)
                    progress.stage(page, progress.count, ScoreStage.VALIDATE)
                    return complete
                } finally {
                    checkpoint?.flush()
                }
                if (prefix.length + rest.length > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
                progress.stage(page, progress.count, ScoreStage.PARSE)
                val result = if (prefix.isEmpty()) {
                    try {
                        parseScoreObject(rest)
                    } catch (failure: ScoreIssue) {
                        checkpoint?.clearCurrentResponse()
                        throw failure
                    }
                } else {
                    val combined = prefix.toString() + rest
                    val parsed = ScoreAiJsonExtractor.checkpointObject(combined)
                    if (parsed != null) parsed else {
                        // Only an exact echo may be stripped. Never deduplicate musical events.
                        val corrected = removeContinuationEcho(prefix.toString(), rest)
                        val recovered = corrected?.let(ScoreAiJsonExtractor::checkpointObject)
                        if (recovered == null) {
                            checkpoint?.clearCurrentResponse()
                            showSavedText()
                            throw ScoreIssue(R.string.ai_issue_json)
                        }
                        checkpoint?.replaceResponse(corrected)
                        showSavedText()
                        recovered
                    }
                }
                progress.stage(page, progress.count, ScoreStage.VALIDATE)
                return result
            } catch (limit: ScoreOutputLimit) {
                if (limit.partial.isBlank() || (prefix.isNotEmpty() && limit.partial == prefix.toString())) throw limit
                if (prefix.length + limit.partial.length > maxScoreReplyChars) throw ScoreIssue(R.string.ai_issue_size)
                prefix.append(limit.partial)
                val complete = ScoreAiJsonExtractor.checkpointObject(prefix.toString())
                if (complete != null) {
                    progress.stage(page, progress.count, ScoreStage.PARSE)
                    progress.stage(page, progress.count, ScoreStage.VALIDATE)
                    return complete
                }
                if (splitAtLimit) {
                    splitScoreLimit(prefix.toString(), batch = page == 0)?.let { throw it }
                }
                if (attempt == 2) throw limit
                checkpoint?.beginContinuation()
                progress.stage(page, progress.count, ScoreStage.CONTINUE)
                activeTurns = continuationTurns()
                resumeCursor = null
                checkpoint?.useLocalContinuation()
            } catch (failure: ScoreHttpException) {
                if (resumeCursor == null || failure.status !in setOf(400, 404, 410) || attempt == 2) throw failure
                resumeCursor = null
                checkpoint?.useLocalContinuation()
                activeTurns = continuationTurns()
                progress.stage(page, progress.count, ScoreStage.CONTINUE)
            }
        }
        error("Unreachable")
    }

    private fun removeContinuationEcho(prefix: String, suffix: String): String? {
        if (suffix.startsWith(prefix)) return suffix
        // Bounded exact overlap for providers replaying the last fragment.
        for (length in minOf(1024, prefix.length, suffix.length) downTo 16) {
            if (prefix.regionMatches(prefix.length - length, suffix, 0, length)) {
                return prefix + suffix.substring(length)
            }
        }
        return null
    }

    private fun merge(pages: List<TranscribedPage>, defaultBpm: Int, atPage: (Int) -> Unit): ConvertedScore {
        val chordSheet = pages.first().chords != null
        val pageEnds = pages.runningFold(0) { total, p -> total + (p.chords?.size ?: p.ends.last()) }.drop(1)
        val meter = pages.firstNotNullOfOrNull { it.meter } ?: (4 to 4)
        val bpm = pages.firstNotNullOfOrNull { it.bpm } ?: defaultBpm
        val ticksPerBeat = pages.firstNotNullOfOrNull { it.scoreTemplate?.ticksPerBeat } ?: 8
        val ticksNumerator = meter.first * 4 * ticksPerBeat
        if (ticksNumerator % meter.second != 0) throw ScoreIssue(R.string.ai_issue_meter)
        val ticks = ticksNumerator / meter.second
        val ends = mutableListOf<Int>()
        val rests = mutableSetOf<Int>()
        val events = mutableListOf<TablatureScoreEvent>()
        val chordMarks = mutableListOf<TablatureChordMark>()
        val numberedMarks = mutableListOf<NumberedNotationScoreMark>()
        val techniqueSpans = mutableListOf<TablatureTechniqueSpan>()
        val measureInstruments = mutableListOf<com.hujiayucc.fretlogic.core.theory.codec.MeasureInstruments>()
        var offset = 0
        var selectedInstrument: ScoreInstrument? = null
        for (page in pages) {
            atPage(page.inputPage)
            if ((page.chords != null) != chordSheet) throw ScoreIssue(R.string.ai_issue_mixed)
            if (page.instrument != ScoreInstrument()) {
                if (selectedInstrument != null && selectedInstrument != page.instrument) {
                    throw ScoreIssue(R.string.ai_issue_instrument_change)
                }
                selectedInstrument = page.instrument
            }
            if (page.bpm != null && page.bpm != bpm) throw ScoreIssue(R.string.ai_issue_tempo_change, bpm, page.bpm)
            if (chordSheet) continue
            if (page.scoreTemplate != null && page.scoreTemplate.ticksPerBeat != ticksPerBeat) {
                throw ScoreIssue(R.string.ai_issue_resolution_change)
            }
            if (page.meter != null && page.meter != meter) throw ScoreIssue(R.string.ai_issue_meter_change)
            val pageScore = page.scoreTemplate
            for (event in page.events) {
                if (event.startTick !in 0 until ticks) {
                    throw ScoreIssue(R.string.ai_issue_tick, event.measure, event.startTick, ticks - 1)
                }
                events += event.copy(measure = offset + event.measure)
            }
            pageScore?.chordMarks.orEmpty().mapTo(chordMarks) { it.copy(measure = offset + it.measure) }
            pageScore?.numberedNotationMarks.orEmpty().mapTo(numberedMarks) { it.copy(measure = offset + it.measure) }
            pageScore?.techniqueSpans.orEmpty().mapTo(techniqueSpans) { span ->
                span.copy(
                    start = span.start.copy(measure = offset + span.start.measure),
                    end = span.end.copy(measure = offset + span.end.measure)
                )
            }
            pageScore?.measureInstruments.orEmpty().mapTo(measureInstruments) {
                it.copy(measure = offset + it.measure)
            }
            page.ends.mapTo(ends) { offset + it }
            page.rests.mapTo(rests) { offset + it }
            offset += page.ends.lastOrNull() ?: pageScore?.measureCount ?: 0
        }
        if (chordSheet) {
            val symbols = pages.flatMap { it.chords.orEmpty() }
            val chords = pages.flatMap { it.chordSpecs.orEmpty() }
            val fullProgressions = pages.map { it.progression }
            val importedProgression = if (fullProgressions.all { it != null }) {
                fullProgressions.filterNotNull().flatMap { it.bars }
            } else null
            val progressionBars = importedProgression ?: chords.takeIf { it.size == symbols.size }
                ?.mapIndexed { index, chord -> ProgressionBar("score_import_bar_$index", chord) }
            val progression = progressionBars?.let { bars ->
                Progression(
                    id = "score_import_${UUID.randomUUID()}",
                    bars = bars.mapIndexed { index, bar -> bar.copy(id = "score_import_bar_$index") }
                )
            }
            return ConvertedScore.Chords(symbols, pageEnds, progression, selectedInstrument ?: ScoreInstrument(), bpm)
        }
        if (events.none { it.notes.isNotEmpty() }) throw ScoreIssue(R.string.ai_issue_no_notes)
        val score = TablatureScore(
            bpm = bpm,
            timeSignatureNumerator = meter.first,
            beatUnit = meter.second,
            beatsPerBar = meter.first * 4f / meter.second,
            ticksPerBeat = ticksPerBeat,
            measureTicks = ticks,
            measureCount = offset,
            events = emptyList(),
            systemEndMeasures = ends,
            chordMarks = chordMarks,
            numberedNotationMarks = numberedMarks,
            techniqueSpans = techniqueSpans,
            measureInstruments = measureInstruments
        ).withEditedEvents(events).getOrThrow()
        return ConvertedScore.Tab(
            TablatureImportPreview(score, 0, rests, pageEnds),
            selectedInstrument ?: ScoreInstrument()
        )
    }
}

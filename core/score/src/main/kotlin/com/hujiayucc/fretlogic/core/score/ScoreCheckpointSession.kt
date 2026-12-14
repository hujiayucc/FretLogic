package com.hujiayucc.fretlogic.core.score

import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Serializable
internal data class ScoreCheckpointTaskParameters(
    val defaultBpm: Int = 96,
    val key: String = "C",
    val qualities: List<ChordQualitySpec> = emptyList(),
    val pageEnds: List<Int> = emptyList(),
    val imageMetadata: List<ScoreCheckpointImageMetadata> = emptyList(),
    val progressionJson: String? = null,
    val tuningId: String? = null,
    val openMidiNotes: List<Int>? = null,
    val capo: Int? = null,
    val scoreDocumentJson: String? = null,
    val confirmedRestMeasures: List<Int> = emptyList()
)

@Serializable
internal data class ScoreCheckpointImageMetadata(
    val originalWidth: Int? = null,
    val originalHeight: Int? = null,
    val sentWidth: Int? = null,
    val sentHeight: Int? = null
)

internal object ScoreCheckpointJson {
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
}

/** Mutable in-memory view of one encrypted checkpoint. State and response cursor save atomically. */
internal class ScoreCheckpointSession(
    private val store: ScoreCheckpointStore,
    initial: ScoreCheckpoint,
    private val clock: () -> Long = System::currentTimeMillis
) {
    @Volatile private var state = initial
    // Accumulate small stream deltas without copying the entire reply for every token.
    private val pending = StringBuilder()
    private var lastPersistAt = 0L
    private var lastPersistLength = initial.partialResponse.length

    @Synchronized
    fun snapshot(): ScoreCheckpoint = if (pending.isEmpty()) state else
        state.copy(partialResponse = state.partialResponse + pending)

    @Synchronized
    fun startRequest(requestKey: String, page: Int) {
        require(requestKey.length <= 160)
        require(page in 1..state.pageCount)
        if (state.activeRequestKey == requestKey && state.activePage == page) return
        pending.setLength(0)
        state = state.copy(
            segmentPages = emptyList(),
            segmentPage = null,
            activeRequestKey = requestKey,
            activePage = page,
            partialResponse = "",
            continuationStart = 0,
            responseId = null,
            lastSequenceNumber = null,
            updatedAtEpochMs = now()
        )
        persist(force = true)
    }

    /** Switch requests and drop the exhausted server cursor in the same encrypted write. */
    @Synchronized
    fun advanceSegment(page: Int, pages: List<JsonObject>, current: JsonObject?, fragment: String) {
        pending.setLength(0)
        state = state.copy(
            activePage = page,
            segmentPages = pages,
            segmentPage = current,
            partialResponse = fragment,
            continuationStart = 0,
            responseId = null,
            lastSequenceNumber = null
        )
        persist(force = true)
    }

    @Synchronized
    fun resumeCursor(config: ScoreApiConfig, requestKey: String): ScoreResponseCursor? {
        if (!config.usesBackgroundMode() || state.activeRequestKey != requestKey) return null
        val responseId = state.responseId ?: return null
        val sequence = state.lastSequenceNumber ?: return null
        return ScoreResponseCursor(responseId, sequence)
    }

    /** Adds displayed score text for local continuation, or visible event text with its committed cursor. */
    @Synchronized
    fun accept(delta: ScoreStreamDelta, backgroundMode: Boolean) {
        if (backgroundMode) {
            if (delta.kind != ScoreStreamKind.METADATA) return
            val responseId = delta.responseId ?: state.responseId
            val sequence = delta.sequenceNumber ?: state.lastSequenceNumber
            val raw = delta.rawScoreText.orEmpty()
            if (responseId == state.responseId && sequence == state.lastSequenceNumber && raw.isEmpty()) return
            pending.append(raw)
            state = state.copy(
                responseId = responseId,
                lastSequenceNumber = sequence,
                updatedAtEpochMs = now()
            )
            // Persist whole event text and sequence together. If the process stops before this
            // write, recovery requests events after the previous committed sequence.
            persist(force = false)
            return
        }
        if (delta.kind != ScoreStreamKind.SCORE || delta.text.isEmpty()) return
        pending.append(delta.text)
        persist(force = false)
    }

    @Synchronized
    fun useLocalContinuation() {
        state = state.copy(responseId = null, lastSequenceNumber = null, updatedAtEpochMs = now())
        persist(force = true)
    }

    @Synchronized
    fun beginContinuation() {
        if (state.partialResponse.isNotEmpty() && state.continuationStart == 0) {
            state = state.copy(continuationStart = state.partialResponse.length)
            persist(force = true)
        }
    }

    @Synchronized
    fun replaceResponse(text: String) {
        require(text.length >= state.continuationStart)
        pending.setLength(0)
        state = state.copy(partialResponse = text, responseId = null, lastSequenceNumber = null)
        persist(force = true)
    }

    @Synchronized
    fun clearCurrentResponse() {
        // A rejected suffix must never destroy the prefix that prompted it.
        if (state.continuationStart > 0) {
            replaceResponse(state.partialResponse.take(state.continuationStart))
            return
        }
        pending.setLength(0)
        state = state.copy(
            activeRequestKey = if (state.segmentPages.isEmpty() && state.segmentPage == null) "" else state.activeRequestKey,
            partialResponse = "",
            continuationStart = 0,
            responseId = null,
            lastSequenceNumber = null,
            updatedAtEpochMs = now()
        )
        persist(force = true)
    }

    @Synchronized
    fun flush() = persist(force = true)

    @Synchronized
    fun saveBatchResponse(responseJson: String) {
        pending.setLength(0)
        state = state.copy(
            batchResponseJson = responseJson,
            segmentPages = emptyList(),
            segmentPage = null,
            activeRequestKey = "",
            partialResponse = "",
            continuationStart = 0,
            responseId = null,
            lastSequenceNumber = null,
            updatedAtEpochMs = now()
        )
        persist(force = true)
    }

    @Synchronized
    fun committedPage(page: Int): String? = state.completedPageJson.getOrNull(page - 1)
        ?.takeIf(String::isNotBlank)

    @Synchronized
    fun commitPage(page: Int, responseJson: String) {
        require(page in 1..state.pageCount)
        val pages = state.completedPageJson.toMutableList()
        while (pages.size < state.pageCount) pages += ""
        pages[page - 1] = responseJson
        val allCommitted = pages.all(String::isNotBlank)
        pending.setLength(0)
        state = state.copy(
            completedPageJson = pages,
            batchResponseJson = if (allCommitted) null else state.batchResponseJson,
            activePage = page,
            segmentPages = emptyList(),
            segmentPage = null,
            activeRequestKey = "",
            partialResponse = "",
            continuationStart = 0,
            responseId = null,
            lastSequenceNumber = null,
            updatedAtEpochMs = now()
        )
        persist(force = true)
    }

    @Synchronized
    fun resetPage(page: Int) {
        require(page in 1..state.pageCount)
        val pages = state.completedPageJson.toMutableList()
        while (pages.size < state.pageCount) pages += ""
        pages[page - 1] = ""
        pending.setLength(0)
        state = state.copy(
            completedPageJson = pages,
            batchResponseJson = null,
            activePage = page,
            segmentPages = emptyList(),
            segmentPage = null,
            activeRequestKey = "",
            partialResponse = "",
            continuationStart = 0,
            responseId = null,
            lastSequenceNumber = null,
            updatedAtEpochMs = now()
        )
        persist(force = true)
    }

    @Synchronized
    fun complete() = store.delete(state.id)

    private fun now() = maxOf(clock(), state.createdAtEpochMs, state.updatedAtEpochMs)

    private fun persist(force: Boolean) {
        val time = now()
        val newTextLength = state.partialResponse.length + pending.length
        if (!force && time - lastPersistAt < MIN_PERSIST_INTERVAL_MILLIS &&
            newTextLength - lastPersistLength < MIN_PERSIST_TEXT_DELTA
        ) return
        state = snapshot().copy(updatedAtEpochMs = time)
        pending.setLength(0)
        store.save(state)
        lastPersistAt = time
        lastPersistLength = newTextLength
    }

    companion object {
        private const val MIN_PERSIST_INTERVAL_MILLIS = 400L
        private const val MIN_PERSIST_TEXT_DELTA = 4096
    }
}

internal fun newScoreCheckpoint(
    store: ScoreCheckpointStore?,
    config: ScoreApiConfig,
    operation: ScoreCheckpointOperation,
    operationPayloadJson: String,
    inputText: String? = null,
    images: List<PreparedScoreImage> = emptyList(),
    pageCount: Int = 1
): ScoreCheckpointSession? {
    if (store == null) return null
    require(pageCount > 0)
    val id = UUID.randomUUID().toString()
    if (images.isNotEmpty()) store.saveImageAssets(id, images.map(PreparedScoreImage::jpeg))
    val now = System.currentTimeMillis()
    val checkpoint = ScoreCheckpoint(
        id = id,
        operation = operation,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
        configFingerprint = scoreCheckpointConfigFingerprint(
            config.recoveryEndpoint(), config.model, config.protocol(), config.effort, config.usesBackgroundMode()
        ),
        operationPayloadJson = operationPayloadJson,
        inputText = inputText,
        imageAssetCount = images.size,
        pageCount = pageCount,
        activePage = 1,
        completedPageJson = List(pageCount) { "" }
    )
    store.save(checkpoint)
    return ScoreCheckpointSession(store, checkpoint)
}

internal fun restoreScoreCheckpointSession(
    store: ScoreCheckpointStore?,
    checkpoint: ScoreCheckpoint,
    config: ScoreApiConfig
): ScoreCheckpointSession? {
    if (!scoreCheckpointMatchesConfig(checkpoint, config)) throw ScoreCheckpointConfigurationChanged()
    return store?.let { ScoreCheckpointSession(it, checkpoint) }
}

internal fun scoreCheckpointMatchesConfig(checkpoint: ScoreCheckpoint, config: ScoreApiConfig): Boolean =
    checkpoint.configFingerprint == scoreCheckpointConfigFingerprint(
        config.recoveryEndpoint(), config.model, config.protocol(), config.effort, config.usesBackgroundMode()
    )

// Bind subscription checkpoints to the authorization, never to a rotating access token.
private fun ScoreApiConfig.recoveryEndpoint(): String =
    endpoint().toString() + when {
        chatGptClientId != null -> "#chatgpt:$chatGptClientId"
        plan != null -> "#${plan.name}:$apiKey" // Only the SHA-256 fingerprint is persisted.
        else -> ""
    }

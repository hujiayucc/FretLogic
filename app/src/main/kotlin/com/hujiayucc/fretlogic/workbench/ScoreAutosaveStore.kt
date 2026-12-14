package com.hujiayucc.fretlogic.workbench

import android.content.Context
import androidx.core.net.toUri
import android.util.AtomicFile
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.cache.TranscriptionEditHistoryStore
import com.hujiayucc.fretlogic.data.WorkbenchPreferences
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val projectJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal suspend fun canReadSource(context: Context, raw: RawTranscription) = withContext(Dispatchers.IO) {
    val uri = raw.sourceUri.toUri()
    runCatching {
        when (uri.scheme) {
            "content" -> context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
            "file" -> File(requireNotNull(uri.path)).let { it.isFile && it.canRead() }
            else -> false
        }
    }.getOrDefault(false)
}

@Serializable
internal data class DraftSettings(
    val config: TranscriptionConfig,
    val reviewed: Set<Int> = emptySet(),
    val originalStart: Double = 0.0
)

internal fun AudioDraft.settings() = DraftSettings(config, reviewed, originalStart)

@Serializable
internal data class ScoreSnapshot(
    val version: Int = 1,
    val tab: TablatureScore?,
    val chords: Progression?,
    val tuning: Tuning?,
    val capo: Int?,
    val tempo: Int?,
    val bar: Int?,
    val selected: Int,
    val rawId: String?,
    val settings: DraftSettings?,
    val history: TranscriptionEditHistory?,
    val customChordQualities: List<ChordQualitySpec> = emptyList()
) {
    fun restore(raw: RawTranscription?): ScoreDocument {
        require(version == 1 && ((tab == null) != (chords == null)))
        val content = tab?.let { ScoreContent.Tab(it) } ?: ScoreContent.Chords(requireNotNull(chords))
        val draft = if (raw != null && settings != null && rawId == raw.cacheId)
            AudioDraft(raw, settings.config, history, settings.reviewed, settings.originalStart) else null
        return ScoreDocument(content, tuning, capo, tempo, draft, bar, selected, customChordQualities = customChordQualities)
    }
}

internal fun ScoreDocument.snapshot() = ScoreSnapshot(tab = tab, chords = chords, tuning = tuning, capo = capo,
    tempo = tempo, bar = startBar, selected = selectedMeasure, rawId = draft?.raw?.cacheId,
    settings = draft?.settings(), history = draft?.history, customChordQualities = customChordQualities)

internal enum class SaveStatus { LOADING, RESTORE, DAMAGED, EMPTY, PENDING, SAVED, FAILED }

private fun AtomicFile.save(text: String) {
    val stream = startWrite()
    try {
        val bytes = text.toByteArray()
        stream.write(bytes)
        finishWrite(stream)
        check(baseFile.length() == bytes.size.toLong())
    } catch (e: Exception) {
        failWrite(stream)
        throw e
    }
}

/** One process owner. Old writes finish before the next snapshot can commit. */
internal class ScoreAutosaveStore(
    private val context: Context, private val store: ScoreEditorStore,
    private val scope: CoroutineScope,
    private val dir: File = File(context.noBackupFilesDir, "score-work"),
    private val prefs: () -> WorkbenchPreferences
) {
    private val file = AtomicFile(File(dir, "current.json"))
    private val lock = Mutex()
    private var generation = 0L
    private var timer: Job? = null
    private var loaded: ScoreDocument? = null
    private var missing = false
    private var lastRaw: RawTranscription? = null
    private var previousClip: File? = null
    private val statusFlow = MutableStateFlow(SaveStatus.LOADING)
    val status = statusFlow.asStateFlow()

    private fun rawFile(id: String): AtomicFile {
        require(TranscriptionEditHistoryStore.isCacheId(id))
        return AtomicFile(File(dir, "raw-$id.json"))
    }

    init {
        scope.launch {
            val initial = withContext(Dispatchers.IO) {
                try {
                    if (!file.baseFile.exists() && !File(dir, "current.json.bak").exists()) return@withContext SaveStatus.EMPTY
                    val snapshot = projectJson.decodeFromString<ScoreSnapshot>(file.readFully().decodeToString())
                    val raw = snapshot.rawId?.let { id ->
                        runCatching { projectJson.decodeFromString<RawTranscription>(rawFile(id).readFully().decodeToString()) }
                            .getOrNull()?.takeIf { it.cacheId == id }
                    }
                    missing = snapshot.rawId != null && raw == null
                    loaded = snapshot.restore(raw)
                    previousClip = snapshot.rawId?.let { id ->
                        if (TranscriptionEditHistoryStore.isCacheId(id)) File(dir, "clip-$id.wav") else null
                    }
                    SaveStatus.RESTORE
                } catch (_: Exception) { SaveStatus.DAMAGED }
            }
            statusFlow.value = initial
            // The playback head advances startBar without an edit. Never schedule a disk write for it.
            store.state.map { it.document.copy(selection = null, startBar = null) }.distinctUntilChanged().collect { doc ->
                if (statusFlow.value !in setOf(SaveStatus.RESTORE, SaveStatus.DAMAGED) &&
                    (doc.content != ScoreContent.Blank || statusFlow.value in
                    setOf(SaveStatus.PENDING, SaveStatus.SAVED, SaveStatus.FAILED))) schedule(doc.content == ScoreContent.Blank)
            }
        }
    }

    fun restore() {
        val doc = loaded ?: return
        loaded = null
        statusFlow.value = SaveStatus.SAVED
        store.replace(doc)
        if (missing) store.update { it.copy(missingRaw = true) }
    }

    fun discard() {
        loaded = null
        store.replace()
        schedule(true)
    }

    fun flush() {
        if (status.value == SaveStatus.PENDING || status.value == SaveStatus.FAILED) schedule(true)
    }

    private fun schedule(immediate: Boolean) {
        val id = ++generation
        timer?.cancel()
        val doc = store.value.document
        val preferences = prefs()
        val frozen = doc.copy(startBar = doc.selectedMeasure.takeIf { it > 0 }?.minus(1) ?: doc.startBar,
            tuning = doc.tuning ?: TuningCatalog.findById(preferences.tuningId),
            capo = doc.capo ?: preferences.capo, tempo = doc.bpm(preferences.bpm))
        statusFlow.value = SaveStatus.PENDING
        timer = scope.launch {
            if (!immediate) delay(800)
            val result = try {
                withContext(Dispatchers.IO) {
                    lock.withLock {
                        val raw = frozen.draft?.raw
                        if (frozen.content == ScoreContent.Blank) {
                            file.delete()
                            check(!file.baseFile.exists())
                        } else {
                            if (raw != null && raw !== lastRaw) rawFile(raw.cacheId).save(projectJson.encodeToString(raw))
                            file.save(projectJson.encodeToString(frozen.snapshot()))
                        }
                        val clip = raw?.let { File(dir, "clip-${it.cacheId}.wav") }
                        previousClip?.takeUnless { it == clip }?.delete()
                        previousClip = clip
                        lastRaw = raw
                        dir.listFiles()?.filter { it.name.startsWith("raw-") && it.name != "raw-${raw?.cacheId}.json" }
                            ?.forEach { it.delete() }
                        if (frozen.content == ScoreContent.Blank) SaveStatus.EMPTY else SaveStatus.SAVED
                    }
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { SaveStatus.FAILED }
            if (id == generation) statusFlow.value = result
        }
    }
}

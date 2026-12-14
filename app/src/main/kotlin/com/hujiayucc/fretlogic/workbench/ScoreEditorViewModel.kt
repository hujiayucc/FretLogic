package com.hujiayucc.fretlogic.workbench

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hujiayucc.fretlogic.application.AppContainer
import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.model.*
import com.hujiayucc.fretlogic.core.theory.registry.TuningCatalog
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.mapping.ScoreRebaseResult
import com.hujiayucc.fretlogic.core.transcribe.mapping.TranscriptionScoreRebaser
import com.hujiayucc.fretlogic.transcribe.RecomputeRequestGeneration
import com.hujiayucc.fretlogic.transcribe.TranscribePipelineFactory
import kotlinx.coroutines.*

@Composable
internal fun scoreEditor(container: AppContainer): ScoreEditorViewModel {
    val owner = LocalActivity.current as ViewModelStoreOwner
    return remember(owner, container) {
        val factory = viewModelFactory {
            initializer {
                ScoreEditorViewModel(container.session.scores,
                    TranscribePipelineFactory.createLightRecomputePipeline(container.application)::recomputeFromRaw)
            }
        }
        ViewModelProvider(owner, factory)[ScoreEditorViewModel::class.java]
    }
}

internal class ScoreEditorViewModel(
    private val store: ScoreEditorStore,
    private val generate: (RawTranscription, TranscriptionConfig) -> DraftTranscriptionResult,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::nanoTime
) : ViewModel() {
    val state = store.state
    val doc get() = store.value.document
    private val generation = RecomputeRequestGeneration()
    private var job: Job? = null
    private var requestedTuning: Tuning? = null
    // Bound only while the score page owns an active player.
    var stopPractice: (() -> Unit)? = null
    var onStopSync: (() -> Unit)? = null
    private var lastRecompute = 0L
    private var lastGroup: String? = null

    private fun invalidate() {
        generation.invalidate()
        job?.cancel()
        requestedTuning = null
        lastGroup = null
        store.update { it.copy(requested = null, pending = null) }
    }

    fun replace(document: ScoreDocument = ScoreDocument()) {
        invalidate()
        store.replace(document)
    }

    fun selectBar(index: Int?) = store.selectBar(index)
    fun focus(measure: Int) = store.update { it.copy(document = doc.select(measure)) }
    fun select(measures: Set<Int>?) = store.update { it.copy(document = doc.copy(selection = measures)) }
    fun clipboard(value: TablatureMeasureClipboard?) = store.update { it.copy(clipboard = value) }
    fun sourceChecked(raw: RawTranscription, available: Boolean) {
        if (doc.draft?.raw !== raw) return
        store.update { it.copy(sourceCheck = SourceCheck(raw, available)) }
    }

    fun retrySource() = store.update { it.copy(sourceCheck = null) }

    fun relink(uri: String) {
        val draft = doc.draft ?: return
        invalidate()
        val start = draft.originalStart
        val raw = draft.raw.copy(sourceUri = uri, clipStartSec = start, clipEndSec = start + draft.raw.durationSec)
        store.commit(doc.copy(draft = draft.copy(raw = raw)))
        retrySource()
    }

    fun reviewed(ids: Set<Int>, checked: Boolean) {
        if (store.value.requested != null || store.value.pending != null) return
        val draft = doc.draft ?: return
        store.update { it.copy(document = doc.copy(draft = draft.copy(
            reviewed = if (checked) draft.reviewed + ids else draft.reviewed - ids))) }
    }

    fun clearError() = store.update { it.copy(error = false) }

    fun resetControls() {
        invalidate()
        store.update { it.copy(document = doc.copy(selection = null), clipboard = null, undo = emptyList(), redo = emptyList()) }
    }

    fun edit(score: TablatureScore, measure: Int, structure: Int? = null) {
        invalidate()
        val draft = doc.draft
        val history = draft?.history
        val changed = if (history != null && structure != null && history.structureChangedAt == null) {
            draft.copy(history = history.copy(structureChangedAt = structure, beforeStructure = doc.tab))
        } else if (history != null && structure != null) {
            draft.copy(history = history.copy(structureChangedAt = minOf(structure, history.structureChangedAt ?: structure)))
        } else draft
        store.commit(doc.withTab(score).copy(draft = changed).select(measure.coerceIn(1, score.measureCount)))
    }

    fun editChords(chords: Progression, index: Int?) {
        invalidate()
        store.commit(doc.copy(content = ScoreContent.Chords(chords), startBar = index?.coerceIn(chords.bars.indices)))
    }

    fun setTempo(bpm: Int) {
        if (doc.draft != null) {
            recompute { it.copy(manualBpm = bpm.toFloat()) }
            return
        }
        invalidate()
        val score = doc.tab
        store.commit(if (score != null) doc.withTab(score.copy(bpm = bpm)) else doc.copy(tempo = bpm))
    }

    fun instrument(tuning: Tuning? = null, capo: Int? = null) {
        if (doc.draft != null) {
            if (tuning != null) {
                if (tuning.stringCount != 6) {
                    store.update { it.copy(error = true) }
                    return
                }
                if (store.value.requested == null && tuning.openMidiNotes == doc.draft?.config?.tuningMidi) {
                    store.commit(doc.copy(tuning = tuning))
                    return
                }
                requestedTuning = tuning
            }
            recompute { it.copy(tuningMidi = tuning?.openMidiNotes ?: it.tuningMidi, capoFret = capo ?: it.capoFret) }
        } else {
            invalidate()
            store.commit(doc.copy(tuning = tuning ?: doc.tuning, capo = capo ?: doc.capo))
        }
    }

    fun undo() {
        invalidate()
        store.undo()
    }

    fun redo() {
        invalidate()
        store.redo()
    }

    /** One document snapshot per operation, including non-contiguous selections and blank scores. */
    fun setMeasureInstruments(measures: Set<Int>, ids: Collection<InstrumentId>, blank: TablatureScore? = null) {
        val original = doc
        val chords = original.chords
        val tab = original.tab ?: blank
        val count = chords?.bars?.size ?: tab?.measureCount ?: return
        if (measures.isEmpty() || measures.any { it !in 1..count }) return
        val selection = ids.orderedInstruments()
        val updated = if (chords != null) {
            val bars = chords.bars.mapIndexed { index, bar ->
                if (index + 1 in measures) bar.copy(instruments = selection) else bar
            }
            original.copy(content = ScoreContent.Chords(chords.copy(bars = bars)))
        } else {
            if (tab == null || (original.tab == null && selection.isEmpty())) return
            original.withTab(tab.withMeasureInstruments(measures, selection))
        }
        if (updated.content == original.content) return
        invalidate()
        store.commit(updated.copy(selection = null))
    }

    fun resolve(accept: Boolean) {
        val proposal = store.value.pending ?: return
        invalidate()
        if (accept) store.commit(proposal.proposed)
    }

    fun recompute(change: (TranscriptionConfig) -> TranscriptionConfig) {
        val original = doc
        val draft = original.draft ?: return
        val tab = original.tab ?: return
        if (store.value.pending != null) return
        val config = change(store.value.requested ?: draft.config)
        if (config == store.value.requested) return
        if (config == draft.config) {
            invalidate()
            return
        }
        val request = generation.begin()
        val revision = store.value.revision
        fun current() = generation.isCurrent(request) && store.value.revision == revision && doc.draft === draft
        job?.cancel()
        store.update { it.copy(requested = config, error = false) }
        job = viewModelScope.launch {
            try {
                delay(16)
                val result = withContext(worker) {
                    val fresh = generate(draft.raw, config)
                    ensureActive()
                    val history = TranscriptionEditHistory(config = config, score = fresh.score, origins = fresh.origins)
                    TranscriptionScoreRebaser.merge(draft.history, tab, history)
                }
                if (!current()) return@launch
                val next = doc.withTab(result.score).copy(
                    draft = draft.copy(config = config, history = result.history),
                    tuning = requestedTuning ?: doc.tuning, capo = config.capoFret
                )
                requestedTuning = null
                if (result is ScoreRebaseResult.Conflicts) {
                    store.update { it.copy(requested = null, pending = PendingScoreRecompute(result, next)) }
                } else {
                    val group = when {
                        config.copy(gridOffsetSec = draft.config.gridOffsetSec) == draft.config -> "offset"
                        config.copy(manualBpm = draft.config.manualBpm) == draft.config -> "tempo"
                        config.copy(cleanerMinConfidence = draft.config.cleanerMinConfidence) == draft.config -> "confidence"
                        else -> null
                    }
                    val time = clock()
                    store.commit(next, group != null && group == lastGroup && time - lastRecompute < 500_000_000L)
                    lastRecompute = time
                    lastGroup = group
                }
            } catch (cancelled: CancellationException) {
                if (current()) store.update { it.copy(requested = null) }
                throw cancelled
            } catch (_: Exception) {
                if (current()) {
                    requestedTuning = null
                    store.update { it.copy(requested = null, error = true) }
                }
            }
        }
    }

    fun importDocument(document: ImportedScoreDocument, container: AppContainer) {
        val instrument = document.instrument
        val tuning = instrument.tuningId?.let(TuningCatalog::findById)
        val selected = instrument.openMidiNotes?.let { notes ->
            tuning?.takeIf { it.openMidiNotes == notes } ?: TuningCatalog.all().firstOrNull { it.openMidiNotes == notes }
                ?: Tuning(instrument.tuningId ?: "imported", openMidiNotes = notes)
        } ?: tuning
        val content = when (document) {
            is ImportedScoreDocument.Tablature -> ScoreContent.Tab(document.score)
            is ImportedScoreDocument.ChordSheet -> ScoreContent.Chords(document.progression)
        }
        replace(ScoreDocument(content, selected, instrument.capo, document.bpm))
        val meta = (document as? ImportedScoreDocument.Tablature)?.draftMetadata ?: return
        if (meta.isAiDraft) linkDraft(container, meta, null)
    }

    fun linkDraft(container: AppContainer, meta: TablatureDraftMetadata, config: TranscriptionConfig?) {
        val cacheId = meta.transcribeCacheId ?: run {
            store.update { it.copy(missingRaw = true) }
            return
        }
        val score = doc.tab ?: return
        val revision = store.value.revision
        val app = container.application
        job = viewModelScope.launch {
            val source = TranscribePipelineFactory.createRawCache(app).load(cacheId)
            if (source == null) {
                if (revision == store.value.revision) store.update { it.copy(missingRaw = true) }
                return@launch
            }
            val raw = source
            val history = meta.transcribeEditHistoryId?.let { TranscribePipelineFactory.createEditHistoryStore(app).load(raw, it) }
                ?.takeIf {
                    (it.exportedScore ?: it.score) == score &&
                        (doc.tuning == null || it.config.tuningMidi == doc.tuning?.openMidiNotes) &&
                        (doc.capo == null || it.config.capoFret == doc.capo)
                }
            if (revision != store.value.revision) return@launch
            val tuning = doc.tuning ?: TuningCatalog.findById(container.preferences.tuningId)
            val settings = config ?: history?.config ?: TranscriptionConfig(
                tuningMidi = tuning?.openMidiNotes ?: TranscriptionConfig().tuningMidi,
                capoFret = doc.capo ?: container.preferences.capo,
                manualBpm = score.bpm.toFloat(), gridOffsetSec = raw.suggestedOffsetSec,
                timeSignatureNum = score.timeSignatureNumerator, timeSignatureDen = score.beatUnit,
                detectChords = score.chordMarks.isNotEmpty()
            )
            if (settings.tuningMidi.size != 6) return@launch
            store.update { it.copy(document = doc.copy(draft = AudioDraft(raw, settings, history?.copy(exportedScore = null)),
                tuning = tuning?.takeIf { it.openMidiNotes == settings.tuningMidi }
                    ?: Tuning("draft", openMidiNotes = settings.tuningMidi), capo = settings.capoFret)) }
        }
    }

    override fun onCleared() {
        onStopSync = null
        invalidate()
    }
}

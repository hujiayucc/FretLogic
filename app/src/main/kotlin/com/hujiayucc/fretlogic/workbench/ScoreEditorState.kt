package com.hujiayucc.fretlogic.workbench

import com.hujiayucc.fretlogic.core.theory.codec.TablatureMeasureClipboard
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import com.hujiayucc.fretlogic.core.theory.engine.VoicingGenerator
import com.hujiayucc.fretlogic.core.theory.model.ChordQualitySpec
import com.hujiayucc.fretlogic.core.theory.model.ChordVoicing
import com.hujiayucc.fretlogic.core.theory.model.Progression
import com.hujiayucc.fretlogic.core.theory.model.Tuning
import com.hujiayucc.fretlogic.core.transcribe.api.*
import com.hujiayucc.fretlogic.core.transcribe.mapping.ScoreRebaseResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface ScoreContent {
    data object Blank : ScoreContent
    data class Tab(val score: TablatureScore) : ScoreContent
    data class Chords(val progression: Progression) : ScoreContent
}

internal data class AudioDraft(
    val raw: RawTranscription, val config: TranscriptionConfig,
    val history: TranscriptionEditHistory?,
    val reviewed: Set<Int> = emptySet(),
    val originalStart: Double = raw.clipStartSec
)

internal data class ScoreDocument(
    val content: ScoreContent = ScoreContent.Blank,
    val tuning: Tuning? = null,
    val capo: Int? = null,
    val tempo: Int? = null,
    val draft: AudioDraft? = null,
    val startBar: Int? = null,
    val selectedMeasure: Int = 0,
    val selection: Set<Int>? = null,
    val customChordQualities: List<ChordQualitySpec> = emptyList()
) {
    fun qualities(library: List<ChordQualitySpec>) =
        if (customChordQualities.isEmpty()) library else (customChordQualities + library).distinctBy { it.id }

    fun playable(score: TablatureScore, library: List<ChordQualitySpec>) =
        score.copy(playbackQualities = qualities(library))

    val tab get() = (content as? ScoreContent.Tab)?.score
    val chords get() = (content as? ScoreContent.Chords)?.progression
    fun bpm(default: Int) = tab?.bpm ?: tempo ?: default
    fun voicings(defaultTuning: Tuning, defaultCapo: Int): List<ChordVoicing> {
        val bars = chords?.bars ?: return emptyList()
        val shapes = bars.map { it.chord }.distinct().associateWith {
            VoicingGenerator.generateShapeOnCapo(it, tuning ?: defaultTuning, capo ?: defaultCapo, 1).firstOrNull()
        }
        return bars.map { shapes[it.chord] ?: return emptyList() }
    }

    fun select(measure: Int) = copy(startBar = measure - 1, selectedMeasure = measure)
    fun withTab(score: TablatureScore) = copy(
        content = ScoreContent.Tab(score),
        selectedMeasure = selectedMeasure.coerceIn(0, score.measureCount),
        startBar = startBar?.coerceIn(0, score.measureCount - 1),
        selection = selection?.filterTo(mutableSetOf()) { it in 1..score.measureCount }
    )
}

internal data class PendingScoreRecompute(
    val result: ScoreRebaseResult.Conflicts, val proposed: ScoreDocument
)

internal enum class AudioAvailability { UNLINKED, CHECKING, AVAILABLE, UNAVAILABLE }

internal data class SourceCheck(val raw: RawTranscription, val available: Boolean)

internal data class ScoreEditorState(
    val document: ScoreDocument = ScoreDocument(),
    val clipboard: TablatureMeasureClipboard? = null,
    val undo: List<ScoreDocument> = emptyList(),
    val redo: List<ScoreDocument> = emptyList(),
    val requested: TranscriptionConfig? = null,
    val pending: PendingScoreRecompute? = null,
    val error: Boolean = false,
    val missingRaw: Boolean = false,
    val revision: Long = 0,
    val sourceCheck: SourceCheck? = null
) {
    val audioAvailability: AudioAvailability get() {
        val raw = document.draft?.raw
        return when {
            raw == null || raw.sourceUri.isBlank() -> AudioAvailability.UNLINKED
            sourceCheck?.raw !== raw -> AudioAvailability.CHECKING
            sourceCheck.available -> AudioAvailability.AVAILABLE
            else -> AudioAvailability.UNAVAILABLE
        }
    }
}

/** Process lifetime for the working document. Activity jobs and playback never live in this store. */
internal class ScoreEditorStore {
    private val current = MutableStateFlow(ScoreEditorState())
    val state = current.asStateFlow()
    val value get() = current.value

    fun replace(doc: ScoreDocument = ScoreDocument()) {
        current.value = ScoreEditorState(doc, value.clipboard, revision = value.revision + 1)
    }

    fun update(transform: (ScoreEditorState) -> ScoreEditorState) {
        current.value = transform(value)
    }

    fun selectBar(index: Int?) = update { it.copy(document = it.document.copy(startBar = index)) }

    fun commit(doc: ScoreDocument, group: Boolean = false) = update {
        if (doc == it.document) return@update it.copy(requested = null, pending = null, error = false)
        it.copy(document = doc, redo = emptyList(), requested = null, pending = null, error = false, revision = it.revision + 1,
            undo = if (group) it.undo else (it.undo + it.document).takeLast(30))
    }

    fun undo() = update {
        val previous = it.undo.lastOrNull() ?: return@update it
        it.copy(document = previous, undo = it.undo.dropLast(1), redo = (it.redo + it.document).takeLast(30),
            pending = null, requested = null, error = false, revision = it.revision + 1)
    }

    fun redo() = update {
        val next = it.redo.lastOrNull() ?: return@update it
        it.copy(document = next, redo = it.redo.dropLast(1), undo = (it.undo + it.document).takeLast(30),
            pending = null, requested = null, error = false, revision = it.revision + 1)
    }
}

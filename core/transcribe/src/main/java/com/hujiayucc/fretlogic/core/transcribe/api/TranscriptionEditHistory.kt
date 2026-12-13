package com.hujiayucc.fretlogic.core.transcribe.api

import com.hujiayucc.fretlogic.core.theory.codec.TablatureNoteEvent
import com.hujiayucc.fretlogic.core.theory.codec.TablatureScore
import kotlinx.serialization.Serializable

/** Last unedited model output, saved privately so a later edit can be distinguished from inference. */
@Serializable
data class TranscriptionEditHistory(
    val schemaVersion: Int = 1,
    val config: TranscriptionConfig,
    val score: TablatureScore,
    val origins: List<NoteOrigin> = emptyList(),
    val removedSources: Set<Int> = emptySet(),
    val structureChangedAt: Int? = null,
    val beforeStructure: TablatureScore? = null,
    val exportedScore: TablatureScore? = null,
    val manualNotes: List<ManualNote> = emptyList(),
    val markTimes: List<MarkTime> = emptyList(),
    val deletedChords: Set<Double> = emptySet()
)

@Serializable
data class NoteOrigin(val measure: Int, val tick: Int, val stringNumber: Int, val ids: List<Int>)

/** Keep the unrounded audio coordinates when moving repeatedly between coarse and fine grids. */
@Serializable
data class ManualNote(
    val measure: Int, val tick: Int, val note: TablatureNoteEvent, val time: Double, val duration: Double?
)

@Serializable
data class MarkTime(val measure: Int, val tick: Int, val kind: String, val time: Double)

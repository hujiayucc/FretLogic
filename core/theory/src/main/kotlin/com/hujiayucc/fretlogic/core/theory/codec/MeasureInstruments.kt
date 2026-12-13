package com.hujiayucc.fretlogic.core.theory.codec

import com.hujiayucc.fretlogic.core.theory.model.InstrumentId
import com.hujiayucc.fretlogic.core.theory.model.InstrumentListSerializer
import com.hujiayucc.fretlogic.core.theory.model.orderedInstruments
import kotlinx.serialization.Serializable

/** Sparse, one-based assignments. Unlike chord marks these never carry into another measure. */
@Serializable
data class MeasureInstruments(
    val measure: Int,
    @Serializable(with = InstrumentListSerializer::class)
    val instruments: List<InstrumentId> = emptyList()
)

internal fun List<MeasureInstruments>.validatedAssignments(count: Int): List<MeasureInstruments> {
    val seen = mutableSetOf<Int>()
    for (entry in this) {
        require(entry.measure in 1..count) { "Invalid instrument measure" }
        require(seen.add(entry.measure)) { "Duplicate instrument measure" }
    }
    return filter { it.instruments.isNotEmpty() }.sortedBy { it.measure }
}

fun TablatureScore.instrumentsAt(measure: Int): List<InstrumentId> =
    measureInstruments.firstOrNull { it.measure == measure }?.instruments.orEmpty()

fun TablatureScore.withMeasureInstruments(
    measures: Set<Int>, instruments: Collection<InstrumentId>
): TablatureScore {
    require(measures.isNotEmpty() && measures.all { it in 1..measureCount })
    val selection = instruments.orderedInstruments()
    val remaining = measureInstruments.filterNot { it.measure in measures }
    val added = if (selection.isEmpty()) emptyList() else measures.map { MeasureInstruments(it, selection) }
    return copy(measureInstruments = (remaining + added).sortedBy { it.measure })
}

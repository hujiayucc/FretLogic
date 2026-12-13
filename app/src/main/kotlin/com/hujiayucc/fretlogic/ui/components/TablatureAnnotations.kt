package com.hujiayucc.fretlogic.ui.components

import com.hujiayucc.fretlogic.core.theory.codec.*
import com.hujiayucc.fretlogic.core.theory.codec.TablatureTechnique.*

internal enum class TabSymbol { ARC, SLIDE, LEGATO, IN, OUT, POINT, BEND, WAVE, RANGE }

/** Tick coordinates are absolute and inclusive. Only the layout pass knows about line breaks. */
internal data class TabAnnotation(
    val symbol: TabSymbol, val technique: TablatureTechnique, val first: Int, val last: Int,
    val string: Int, val label: String = "", val rising: Boolean = true
)

internal class TabAnnotations(val all: List<TabAnnotation>, measureTicks: Int) {
    val starting = all.groupBy { it.first }
    val ending = all.groupBy { it.last }
    private val byBar = buildMap<Int, MutableList<TabAnnotation>> {
        for (mark in all) for (bar in mark.first / measureTicks..mark.last / measureTicks) {
            getOrPut(bar + 1) { mutableListOf() }.add(mark)
        }
    }

    fun inRow(firstBar: Int, lastBar: Int): List<TabAnnotation> =
        (firstBar..lastBar).flatMap { byBar[it].orEmpty() }.distinct()
}

internal fun tabAnnotations(score: TablatureScore): TabAnnotations {
    val ticks = score.measureTicks
    val notes = buildMap {
        for (event in score.events) for (note in event.notes) {
            put(TablaturePosition(event.measure, event.startTick, note.stringNumber), note)
        }
    }
    val marks = mutableListOf<TabAnnotation>()
    val ranges = mutableListOf<TabAnnotation>()
    val connected = mutableSetOf<TablaturePosition>()
    for (span in score.noteConnections()) {
        val from = notes[span.start] ?: continue
        val to = notes[span.end] ?: continue
        val technique = TablatureTechnique.fromWireId(span.art) ?: continue
        val symbol = when (technique) {
            HAMMER, PULL, TIE -> TabSymbol.ARC
            LEGATO_SLIDE -> TabSymbol.LEGATO
            else -> TabSymbol.SLIDE
        }
        val label = when (technique) {
            HAMMER -> "H"
            PULL -> "P"
            else -> ""
        }
        marks += TabAnnotation(symbol, technique, span.start.absoluteTick(ticks), span.end.absoluteTick(ticks),
            to.stringNumber, label, rising = to.fret > from.fret)
        connected += span.end
    }
    val staffStarts = mutableSetOf<Pair<Int, String>>()
    for (span in score.techniqueSpans) {
        val art = TablatureTechnique.fromWireId(span.art) ?: continue
        if (!art.isRange) continue
        staffStarts += span.start.absoluteTick(ticks) to span.art
        ranges += TabAnnotation(TabSymbol.RANGE, art, span.start.absoluteTick(ticks),
            span.end.absoluteTick(ticks), 0, if (art == PALM_MUTE) "P.M." else "let ring")
    }
    for ((position, note) in notes) {
        if (position in connected) continue
        val art = note.technique
        val tick = position.absoluteTick(ticks)
        val string = note.stringNumber
        fun point(label: String) {
            marks += TabAnnotation(TabSymbol.POINT, art, tick, tick, string, label)
        }
        fun short(symbol: TabSymbol, rising: Boolean) {
            marks += TabAnnotation(symbol, art, tick, tick, string, rising = rising)
        }
        fun bend(step: String) {
            marks += TabAnnotation(TabSymbol.BEND, art, tick, tick, string, step)
        }
        fun harmonic(type: String) {
            point(note.harmonicNodeFret?.let { "$type $it" } ?: type)
        }
        when (art) {
            // Preserve an isolated old marker, without inventing another endpoint.
            HAMMER -> point("H")
            PULL -> point("P")
            TIE -> Unit
            SLIDE, SLIDE_UP, SLIDE_IN, LEGATO_SLIDE -> short(TabSymbol.IN, true)
            SLIDE_DOWN -> short(TabSymbol.IN, false)
            SLIDE_OUT -> short(TabSymbol.OUT, false)
            HARMONIC -> point("N.H.")
            ARTIFICIAL_HARM -> harmonic("A.H.")
            PINCH_HARM -> harmonic("P.H.")
            TAPPED_HARM -> harmonic("T.H.")
            SLAP_HARMONIC -> harmonic("S.H.")
            TAP -> point("T")
            TRILL -> point("tr")
            TREMOLO -> point("≋")
            GRACE_NOTE -> point("♪")
            PERC_SLAP -> point("Slap")
            PERC_TAP -> point("Tap")
            SLAP_STRUM -> point("S↑")
            STACCATO -> point("•")
            ACCENT -> point(">")
            BEND_QUARTER -> bend("1/4")
            BEND_HALF_UP -> bend("1/2")
            BEND_UP, BEND_UP_REL, PREBEND, PREBEND_REL, BEND_HOLD_UP, VIB_BEND_TAIL -> bend("Full")
            VIBRATO, VIBRATO_WIDE, PICK, STRUM_UP, STRUM_DOWN, ARP_DOWN, ARP_ROLL, PALM_MUTE, LET_RING,
            DEAD_NOTE, GHOST_NOTE -> Unit
        }
    }
    for (event in score.events) for (note in event.notes) {
        val art = note.technique
        val first = (event.measure - 1) * ticks + event.startTick
        val last = first + (note.durationTicks ?: event.durationTicks).coerceIn(1, ticks - event.startTick) - 1
        if (art.isRange && (first to note.art) !in staffStarts) {
            ranges += TabAnnotation(TabSymbol.RANGE, art, first, last, 0, if (art == PALM_MUTE) "P.M." else "let ring")
        } else if (art == VIBRATO || art == VIBRATO_WIDE || art == VIB_BEND_TAIL) {
            marks += TabAnnotation(TabSymbol.WAVE, art, first, last, note.stringNumber)
        }
    }
    // Adjacent legacy per-note indications form a single dashed region, including across barlines.
    for (group in ranges.groupBy { it.technique }.values) {
        var run: TabAnnotation? = null
        for (next in group.sortedBy { it.first }) {
            val prior = run
            if (prior != null && prior.last + 1 >= next.first) run = prior.copy(last = maxOf(prior.last, next.last))
            else {
                if (prior != null) marks += prior
                run = next
            }
        }
        run?.let(marks::add)
    }
    return TabAnnotations(marks, ticks)
}
